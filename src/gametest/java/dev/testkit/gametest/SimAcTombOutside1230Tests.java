package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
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
 * as Auto Clear Superbooms the prince's tomb (down a straight open way he can warp back along), the map already saying the
 * room is cleared. clearRoom is done only once the prince has fallen.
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
        // Out past the room's edge, away from the tomb, down a straight open way he can warp back along.
        double side = ctx.computeOnClient(mc -> {
            var at = (List<?>) ModUnderTest.staticCall("com.killer560.hub.secretwaypoints.CryptScanner", "scan",
                    new Class<?>[]{net.minecraft.world.level.Level.class, int[].class}, new Object[]{mc.level,
                            new int[]{(int) home.x - 40, (int) home.z - 40, (int) home.x + 40, (int) home.z + 40}});
            for (Object f : at) {
                if ("PRINCE".equals(String.valueOf(ModUnderTest.call(f, "type", new Class<?>[]{}, new Object[]{})))) {
                    return ((BlockPos) ModUnderTest.call(f, "anchor", new Class<?>[]{}, new Object[]{})).getX() > home.x ? -1.0 : 1.0;
                }
            }
            return 1.0;
        });
        int reach = ctx.computeOnClient(mc -> {
            int room = roomAt(home.x, home.z);
            int d = 1;
            while (d < 90 && roomAt(home.x + d * side, home.z) == room) {
                d++;
            }
            return d < 90 && room >= 0 ? d + 2 : -1;
        });
        if (reach < 0) {
            failures.add("premise: no edge of " + ROOM + " found from " + home);
            return "";
        }
        Vec3 out = home.add(reach * side, 0, 0);
        AtomicReference<Boolean> dug = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var level = server.getPlayerList().getPlayer(me).level();
                BlockPos from = BlockPos.containing(home);
                for (int d = 2; d <= reach + 1; d++) {
                    for (int w = -1; w <= 1; w++) {
                        BlockPos at = from.offset(d * (int) side, 0, w);
                        level.setBlockAndUpdate(at.below(), Blocks.STONE.defaultBlockState());
                        for (int y = 0; y < 4; y++) {
                            level.setBlockAndUpdate(at.above(y), Blocks.AIR.defaultBlockState());
                        }
                    }
                }
                dug.set(true);
            });
        });
        ctx.waitFor(mc -> dug.get() != null, 200);
        ctx.waitTicks(20);
        AtomicReference<Boolean> moved = new AtomicReference<>();
        LogTap.onModLine = line -> {
            // The map's checkmark while he is still in the room, then out of it with the tomb still shut.
            if (line.contains("[AutoClear] Prince:") && line.contains("- opening it (")) {
                Minecraft.getInstance().execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState",
                        "markCleared", new Class<?>[]{String.class}, new Object[]{ROOM}));
            }
            if (moved.get() == null && line.contains("[AutoClear] Prince: Superboom 1 on the tomb")) {
                moved.set(true);
                move(Minecraft.getInstance(), out);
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
            failures.add("premise: no Superboom at the tomb, clearRoom " + done.get());
            return "";
        }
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
            failures.add("clearRoom ended with the prince never fallen");
        }
        return "prince blocks " + tomb + " at the start, out " + reach + " blocks, clearRoom " + done.get();
    }

    private static int roomAt(double x, double z) {
        Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "current");
        return (Integer) ModUnderTest.call(layout, "roomAtWorld", new Class<?>[]{double.class, double.class}, new Object[]{x, z});
    }

    /** Server-side: puts him at {@code to}. */
    private static void move(Minecraft mc, Vec3 to) {
        var server = mc.getSingleplayerServer();
        UUID me = mc.player.getUUID();
        server.execute(() -> server.getPlayerList().getPlayer(me).teleportTo(to.x, to.y, to.z));
    }
}
