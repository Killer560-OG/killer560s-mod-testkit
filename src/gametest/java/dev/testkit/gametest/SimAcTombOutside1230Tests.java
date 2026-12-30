package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static dev.testkit.gametest.SimKit.princeBlocks;

/**
 * 1230-sim-tomb-outside (Chambers): a tomb's boom stand can lie over the wall in the next room. He is moved out of the room
 * once Auto Clear's tomb step has read the prince, and the map says the room is cleared while he is out. The room is not
 * finished there; back in it, the prince is opened, killed, and only then is clearRoom done.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcTombOutside1230Tests implements FabricClientGameTest {

    private static final String NAME = "1230-sim-tomb-outside";
    private static final String ROOM = "Chambers";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "Auto Clear is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        List<String> failures = new ArrayList<>();
        String did = "";
        try {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                    new Object[]{"gametest"}));
            SimAutoClearTomb1223Tests.clearOnEntry(ctx, false);
            did = body(ctx, failures);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            failures.add("threw: " + t);
        } finally {
            LogTap.onModLine = null;
            SimAutoClearTomb1223Tests.clearOnEntry(ctx, true);
            SimMobFloorTests.leave(ctx);
        }
        boolean pass = failures.isEmpty();
        String detail = (pass ? "" : String.join("; ", failures) + " | ") + did;
        System.out.println("[" + NAME + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (!pass) {
            throw new AssertionError(NAME + ": " + detail);
        }
    }

    private static String body(ClientGameTestContext ctx, List<String> failures) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder",
                "buildSingleRoom", new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, ROOM})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> mc.player != null && mc.player.onGround(), 1800);
        ctx.waitTicks(60);
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var inv = server.getPlayerList().getPlayer(me).getInventory();
                String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION", "SUPERBOOM_TNT"};
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, i >= ids.length ? net.minecraft.world.item.ItemStack.EMPTY
                            : (net.minecraft.world.item.ItemStack) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems",
                            "build", new Class<?>[]{String.class}, new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        int tomb = princeBlocks(ctx);
        if (tomb < 1) {
            failures.add("premise: no prince tomb in " + ROOM);
            return "";
        }
        Vec3 home = ctx.computeOnClient(mc -> mc.player.position());
        Vec3 out = home.add(48, 0, 0);
        AtomicReference<Boolean> moved = new AtomicReference<>();
        LogTap.onModLine = line -> {
            if (moved.get() == null && line.contains("[AutoClear] Prince:") && line.contains("- opening it (")) {
                moved.set(true);
                move(Minecraft.getInstance(), out, true);
            }
        };
        AtomicReference<String> done = new AtomicReference<>();
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            Object cfg = ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig");
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
            ModUnderTest.staticCall(AUTO, "princeReset");
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "clearRoom",
                new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{ROOM, (Runnable) () -> done.set("done"), (Consumer<String>) why -> done.set("gave up: " + why)}));
        ctx.waitFor(mc -> moved.get() != null || done.get() != null, 200);
        if (moved.get() == null) {
            failures.add("premise: the tomb step never read the prince, clearRoom " + done.get());
            return "";
        }
        ctx.waitTicks(3);
        if (ctx.computeOnClient(mc -> mc.player.position().distanceTo(out) > 4)) {
            failures.add("premise: he is not outside the room");
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "clearRoom",
                new Class<?>[]{String.class}, new Object[]{ROOM}));
        ctx.waitTicks(10);
        String outside = done.get();
        if (outside != null) {
            failures.add("clearRoom ended (" + outside + ") while he stood out of the room with the tomb step unfinished");
        }
        ctx.runOnClient(mc -> move(mc, home, false));
        for (int t = 0; t < 600 && done.get() == null; t++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(10);
        List<String> log = LogTap.since(mark);
        for (String l : log) {
            if (l.contains("[AutoClear] Prince:") || l.contains("A Prince falls") || l.contains("room cleared")) {
                System.out.println("[" + NAME + "]   " + l);
            }
        }
        if (!"done".equals(done.get())) {
            failures.add("clearRoom ended " + done.get());
        }
        if (log.stream().noneMatch(l -> l.contains("A Prince falls"))) {
            failures.add("the prince never fell");
        }
        int after = princeBlocks(ctx);
        return "prince blocks " + tomb + " -> " + after + ", out of the room: clearRoom " + outside + ", at the end " + done.get();
    }

    /** Server-side: puts him at {@code to}, on a stone block of its own when that is out in the void. */
    private static void move(Minecraft mc, Vec3 to, boolean floor) {
        var server = mc.getSingleplayerServer();
        UUID me = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(me);
            if (floor) {
                sp.level().setBlockAndUpdate(net.minecraft.core.BlockPos.containing(to).below(), Blocks.STONE.defaultBlockState());
            }
            sp.teleportTo(to.x, to.y, to.z);
        });
    }
}
