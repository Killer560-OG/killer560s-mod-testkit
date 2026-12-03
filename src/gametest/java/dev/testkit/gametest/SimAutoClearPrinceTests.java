package dev.testkit.gametest;

import dev.testkit.compat.McCompat;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * 1202-sim-ac-prince: Auto Clear kills a prince in the room it is clearing (prince-step-1202; killer560 2026-12-02: princes
 * missed in his floors, 11 found and 3 fell, no step went for one). Chambers is loaded on its own with a Hyperion, the AOTV
 * and a Superboom, one starred zombie is put on its floor and {@code clearRoom("Chambers")} runs. The room's prince tomb
 * stands in it (the premise, read with the mod's own CryptScanner). Asserted: Auto Clear Superbooms the tomb
 * ("[AutoClear] Prince: Superboom 1 on the tomb"), the sim opens it, the prince falls ("A Prince falls"), no prince block
 * stands afterward, and clearRoom ends onDone. Before the step the room cleared at the zombie's death and the tomb stood.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAutoClearPrinceTests implements FabricClientGameTest {

    private static final String NAME = "1202-sim-ac-prince";
    private static final String ROOM = "Chambers";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) { // Auto Clear is cheat build only
            Scenario.skipped(NAME, "Auto Clear is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "legit jar: no Auto Clear");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        // A room counts cleared the moment he walks in unless this is off (131's rule); this case clears it by its mob.
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{false}));
        List<String> failures = new ArrayList<>();
        try {
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                    new Object[]{true}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", false));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave"));
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, ROOM})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        int landed = -1;
        for (int t = 0; t < 1800; t++) {
            boolean ok = ctx.computeOnClient(mc -> mc.player != null && mc.player.onGround()
                    && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir());
            if (ok) {
                landed = t;
                break;
            }
            ctx.waitTicks(1);
        }
        if (landed < 0) {
            failures.add("the client never stood in " + ROOM);
            return;
        }
        ctx.waitTicks(60);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{ROOM}));

        // ---- loadout: AOTV for the map's etherwarps, Hyperion, Superboom ----
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp == null) {
                    given.set(false);
                    return;
                }
                var inv = sp.getInventory();
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
                String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION", "SUPERBOOM_TNT"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (ItemStack) ModUnderTest.staticCall(SIM_ITEMS, "build", new Class<?>[]{String.class},
                            new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));

        // ---- the premise: a prince tomb stands in the client's world, one starred zombie, an uncleared mob room ----
        int tombBefore = princeBlocks(ctx);
        println("premise: he stands at " + ctx.computeOnClient(mc -> mc.player.position()) + "; " + tombBefore
                + " prince block(s) standing");
        if (tombBefore < 1) {
            failures.add("no prince tomb stands in " + ROOM + " before the run - nothing to test");
            return;
        }
        BlockPos spot = ctx.computeOnClient(mc -> {
            BlockPos f = mc.player.blockPosition();
            for (int r = 3; r <= 8; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                            continue;
                        }
                        BlockPos p = f.offset(dx, 0, dz);
                        if (mc.level.getBlockState(p.below()).isSolidRender() && mc.level.getBlockState(p).isAir()
                                && mc.level.getBlockState(p.above()).isAir()) {
                            return p;
                        }
                    }
                }
            }
            return null;
        });
        if (spot == null) {
            failures.add("no open floor spot to put the zombie on");
            return;
        }
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class, k.getClass()},
                    new Object[]{mc, spot, k});
        });
        ctx.waitTicks(10);
        int starredBefore = starred(ctx);
        SimAutoClearTests.Room roomBefore = room(ctx);
        println("premise: " + starredBefore + " starred mob(s) visible, room " + roomBefore);
        if (starredBefore != 1 || roomBefore == null || !roomBefore.mob() || roomBefore.cleared()) {
            failures.add("premise broken: starred " + starredBefore + ", room " + roomBefore);
            return;
        }

        // ---- Auto Clear: clearRoom("Chambers") ----
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        long mark = LogTap.mark();
        SimAutoClearTests.Result r = SimAutoClearTests.runCase(ctx, "prince", () -> ModUnderTest.staticCall(AUTO, "clearRoom",
                new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{ROOM, (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}));
        ctx.waitTicks(10);
        List<String> log = LogTap.since(mark);
        int boomAt = -1;
        int openedAt = -1;
        int fellAt = -1;
        for (int i = 0; i < log.size(); i++) {
            String l = log.get(i);
            if (l.contains("[AutoClear]") && l.contains("Prince") || l.contains("A Prince falls")) {
                println("  " + l.replaceAll("^.*?(\\[AutoClear\\]|A Prince)", "$1"));
            }
            if (boomAt < 0 && l.contains("[AutoClear] Prince: Superboom 1 on the tomb")) {
                boomAt = i;
            }
            if (openedAt < 0 && l.contains("[AutoClear] Prince: tomb at") && l.contains("opened")) {
                openedAt = i;
            }
            if (fellAt < 0 && l.contains("A Prince falls")) {
                fellAt = i;
            }
        }
        int tombAfter = princeBlocks(ctx);
        SimAutoClearTests.Room roomAfter = room(ctx);
        println("prince: " + r + "; onDone=" + done.get() + " onGiveUp=" + gaveUp.get() + "; log lines: boom " + boomAt
                + ", opened " + openedAt + ", fell " + fellAt + "; prince blocks " + tombBefore + " -> " + tombAfter
                + "; room after " + roomAfter);
        if (boomAt < 0) {
            failures.add("Auto Clear never superboomed the prince's tomb");
        }
        if (openedAt < 0 || tombAfter > 0) {
            failures.add("the prince's tomb was not opened (opened line " + openedAt + ", " + tombAfter + " block(s) standing)");
        }
        if (fellAt < 0) {
            failures.add("the prince never fell");
        } else if (boomAt >= 0 && fellAt < boomAt) {
            failures.add("the prince fell (line " + fellAt + ") before the boom (" + boomAt + ")");
        }
        if (done.get() == null || gaveUp.get() != null) {
            failures.add("clearRoom ended onDone=" + done.get() + " onGiveUp=" + gaveUp.get());
        }
    }

    private static SimAutoClearTests.Room room(ClientGameTestContext ctx) {
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (ROOM.equals(r.name())) {
                return r;
            }
        }
        return null;
    }

    private static int starred(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ((List<?>) ModUnderTest.staticCall("com.killer560.hub.mobesp.MobEspFeature",
                "starredMobs", new Class<?>[]{Minecraft.class}, new Object[]{mc})).size());
    }

    /** Blocks of every prince tomb the mod's own CryptScanner reads within 40 blocks of him. */
    private static int princeBlocks(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            int x = mc.player.getBlockX();
            int z = mc.player.getBlockZ();
            List<?> found = (List<?>) ModUnderTest.staticCall("com.killer560.hub.secretwaypoints.CryptScanner", "scan",
                    new Class<?>[]{net.minecraft.world.level.Level.class, int[].class},
                    new Object[]{mc.level, new int[]{x - 40, z - 40, x + 40, z + 40}});
            int n = 0;
            for (Object f : found) {
                if ("PRINCE".equals(String.valueOf(ModUnderTest.call(f, "type", new Class<?>[]{}, new Object[]{})))) {
                    n += ((List<?>) ModUnderTest.call(f, "blocks", new Class<?>[]{}, new Object[]{})).size();
                }
            }
            return n;
        });
    }

    static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
