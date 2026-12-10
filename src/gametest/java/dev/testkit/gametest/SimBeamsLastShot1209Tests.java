package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * cbeams-1209. His 12-09 report: "creeper beams solver the tick i hit the last shot should no longer show the solver stuff but it
 * still did." The sim room has more lit pairs than the four that solve it, so the other lit pairs stayed drawn until the tab list
 * said Creeper Beams was done. A recorder on END_CLIENT_TICK (registered after the mod's) reads, every tick, whether the client
 * sees the fourth pair as prismarine and how many pairs the solver draws then.
 *
 * <p>{@code 1209-sim-beams-last-shot}: at the first tick the client holds the fourth joined pair as prismarine the solver draws
 * nothing (every pair lit before it was drawn, so it is not vacuous). {@code 1209-sim-beams-hide-others}: with Hide Other Highlights
 * While Solving on, a forced highlight drawn every frame (EspDepthTestHook) is dropped while the room is unsolved (drop counter
 * rises), not dropped with the option off, and not dropped from the same tick the fourth pair is joined.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimBeamsLastShot1209Tests implements FabricClientGameTest {

    static final String LAST = "1209-sim-beams-last-shot";
    static final String OTHERS = "1209-sim-beams-hide-others";
    private static final String CREEPER = "roomsim.puzzles.SimCreeperPuzzle";
    private static final String BEAMS = "puzzlesolvers.BeamsSolverFeature";
    private static final String CFG = "puzzlesolvers.BeamsSolverConfig";
    private static final String HS = "util.HighlightSuppression";
    private static final String HOOK = "util.EspDepthTestHook";
    private static final String ROOM = "Creeper Beams";

    /** One row per client tick: {complete, client sees pair 4 prismarine, drawn pair count, solving, drops}. */
    private static final List<long[]> ROWS = new ArrayList<>();
    private static volatile boolean recording;
    private static volatile BlockPos[] watch;
    private static boolean registered;
    /** While true the tab list's puzzle marks are wiped every tick, as when Hypixel's tab list lags the last beam. */
    private static volatile boolean tabLags;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        boolean last = !Scenario.skip(LAST);
        boolean others = !Scenario.skip(OTHERS);
        if (!last && !others) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            skip(last, others, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"));
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", false);
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "enter",
                    new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        List<String> lastFail = new ArrayList<>();
        List<String> othersFail = new ArrayList<>();
        try {
            SimPlannerGapsTests.buildFloor(ctx, LAST, SimBeamsExit1129Tests.floorCode());
            body(ctx, lastFail, othersFail);
        } catch (Throwable t) {
            lastFail.add("scenario threw: " + t);
            othersFail.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            recording = false;
            tabLags = false;
            ctx.runOnClient(mc -> {
                Mod.staticCall(HOOK, "setForced", (Object) null, (Object) null);
                Object cfg = Mod.cfg(CFG);
                try {
                    Mod.call(cfg, "setHideOtherHighlights", false);
                } catch (Throwable t) {
                    // an older jar has no such switch
                }
                Mod.call(cfg, "setEnabled", false);
                mc.options.renderDistance().set(renderBefore);
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "leave");
            });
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
        List<String> failed = new ArrayList<>();
        if (last) {
            report(LAST, lastFail, failed);
        }
        if (others) {
            report(OTHERS, othersFail, failed);
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    private static void skip(boolean last, boolean others, String why) {
        if (last) Scenario.skipped(LAST, why);
        if (others) Scenario.skipped(OTHERS, why);
    }

    private static void report(String name, List<String> fails, List<String> failed) {
        if (fails.isEmpty()) {
            System.out.println("[" + name + "] PASS");
        } else {
            System.out.println("[" + name + "] FAIL - " + String.join("; ", fails));
            failed.add(name + ": " + String.join("; ", fails));
        }
    }

    private static void body(ClientGameTestContext ctx, List<String> lastFail, List<String> othersFail) {
        BlockPos start = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
            int r = SimAcDomeLever1128Tests.roomNamed(layout, ROOM);
            if (r < 0) {
                return null;
            }
            int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r});
            return cr == null ? null : (BlockPos) ModUnderTest.staticCall(
                    "com.killer560.hub.puzzlesolvers.PuzzleCoords", "real",
                    new Class<?>[]{int.class, int.class, int.class, int[].class}, new Object[]{16, 74, 14, cr});
        });
        if (start == null) {
            lastFail.add(ROOM + " is not on the map");
            othersFail.add(ROOM + " is not on the map");
            return;
        }
        ctx.waitTicks(40);
        if (!SimPlannerGapsTests.place(ctx, Vec3.atBottomCenterOf(start.above()))) {
            lastFail.add("could not put him on the center platform at " + start.above());
            othersFail.add("could not put him on the center platform at " + start.above());
            return;
        }
        List<BlockPos[]> pairs = ctx.computeOnClient(mc -> {
            List<BlockPos[]> out = new ArrayList<>();
            for (Object p : (List<?>) Mod.field(CREEPER, "worldPairs")) {
                out.add(new BlockPos[]{(BlockPos) Mod.call(p, "a"), (BlockPos) Mod.call(p, "b")});
            }
            return out;
        });
        println("room " + ROOM + " has " + pairs.size() + " lit pairs; four solve it");
        if (pairs.size() < 5) {
            lastFail.add("only " + pairs.size() + " pairs in the room: the case needs a pair left lit after the fourth");
            othersFail.add("only " + pairs.size() + " pairs in the room");
            return;
        }
        ctx.runOnClient(mc -> {
            if (!registered) {
                registered = true;
                ClientTickEvents.START_CLIENT_TICK.register(c -> lagTab());
                ClientTickEvents.END_CLIENT_TICK.register(c -> {
                    lagTab();
                    record(c);
                });
            }
            Object cfg = Mod.cfg(CFG);
            Mod.call(cfg, "setEnabled", true);
            Mod.call(cfg, "setShowMode", Mod.enumValue(CFG + "$ShowMode", "ALL"));
            try {
                Mod.call(cfg, "setHideOtherHighlights", false);
            } catch (Throwable t) {
                // an older jar has no such switch
            }
        });
        ctx.waitTicks(10);
        long drawn0 = ctx.computeOnClient(mc -> drawn(mc));
        println("lit pairs drawn before any beam: " + drawn0);
        if (drawn0 < 5) {
            lastFail.add("the solver drew only " + drawn0 + " of " + pairs.size() + " lit pairs before the first beam");
            return;
        }

        // The option: off means nothing is dropped; on means the forced highlight is dropped while the room is unsolved.
        ctx.runOnClient(mc -> Mod.staticCall(HOOK, "setForced", "thru-outline",
                new AABB(start.getX() - 3, start.getY() + 3, start.getZ() - 3, start.getX() - 2, start.getY() + 4, start.getZ() - 2)));
        long off = dropsOver(ctx, 20);
        println("option OFF: drops over 20 ticks " + off);
        if (off != 0) {
            othersFail.add("highlights were dropped with the option OFF (" + off + ")");
        }
        try {
            ctx.runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setHideOtherHighlights", true));
        } catch (Throwable t) {
            othersFail.add("the Hide Other Highlights switch does not exist in this jar");
        }
        ctx.waitTicks(5);
        long on = dropsOver(ctx, 20);
        boolean solving = ctx.computeOnClient(mc -> solving());
        println("option ON, room unsolved: solving " + solving + ", drops over 20 ticks " + on);
        if (!solving || on <= 0) {
            othersFail.add("with the option ON and the room unsolved nothing was dropped (solving " + solving + ", drops " + on + ")");
        }

        // Join pairs; the fourth must hide the solver and give the highlights back the same tick.
        for (int i = 0; i < 3; i++) {
            join(ctx, pairs.get(i));
            int idx = i;
            ctx.waitFor(mc -> mc.level.getBlockState(pairs.get(idx)[0]).is(Blocks.PRISMARINE)
                    && mc.level.getBlockState(pairs.get(idx)[1]).is(Blocks.PRISMARINE));
        }
        ctx.waitTicks(3);
        long drawn3 = ctx.computeOnClient(mc -> drawn(mc));
        println("after three beams: " + drawn3 + " pairs drawn");
        if (drawn3 <= 0) {
            lastFail.add("the solver stopped drawing after only three beams");
        }
        BlockPos[] fourth = pairs.get(3);
        synchronized (ROWS) {
            ROWS.clear();
        }
        watch = fourth;
        tabLags = true;
        recording = true;
        join(ctx, fourth);
        ctx.waitFor(mc -> mc.level.getBlockState(fourth[0]).is(Blocks.PRISMARINE)
                && mc.level.getBlockState(fourth[1]).is(Blocks.PRISMARINE));
        ctx.waitTicks(30);
        recording = false;
        tabLags = false;
        long[] first = null;
        long[] before = null;
        synchronized (ROWS) {
            for (long[] r : ROWS) {
                if (r[1] == 1) {
                    first = r;
                    break;
                }
                before = r;
            }
        }
        boolean complete = ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(CREEPER, "isComplete"));
        println("fourth beam joined, puzzle complete " + complete + "; first tick with it on the client: "
                + (first == null ? "none" : "drawn " + first[2] + ", solving " + first[3]) + "; the tick before: "
                + (before == null ? "none" : "drawn " + before[2] + ", solving " + before[3]));
        if (!complete) {
            lastFail.add("the fourth beam did not complete the sim puzzle");
        }
        if (first == null) {
            lastFail.add("the fourth pair never showed as prismarine on a recorded tick");
            othersFail.add("the fourth pair never showed as prismarine on a recorded tick");
        } else {
            if (first[2] != 0) {
                lastFail.add("the solver still drew " + first[2] + " pair(s) on the tick the fourth beam showed");
            }
            if (first[3] != 0) {
                othersFail.add("the other highlights were still hidden on the tick the fourth beam showed");
            }
        }
        long after = dropsOver(ctx, 20);
        println("room solved: drops over 20 ticks " + after);
        if (after != 0) {
            othersFail.add("highlights were still dropped " + after + " times after the room was solved");
        }
    }

    private static void join(ClientGameTestContext ctx, BlockPos[] pair) {
        ctx.runOnClient(mc -> {
            Mod.staticCall(CREEPER, "tryConnectAt", pair[0]);
            Mod.staticCall(CREEPER, "tryConnectAt", pair[1]);
        });
    }

    private static void lagTab() {
        if (tabLags) {
            Mod.setField("scorecalc.ScoreCalculatorFeature", "puzzleStates", java.util.Map.of());
        }
    }

    private static boolean solving() {
        try {
            return (Boolean) Mod.staticCall(HS, "isSolving");
        } catch (Throwable t) {
            return false;
        }
    }

    private static long drops() {
        try {
            return (Long) Mod.staticCall(HS, "drops");
        } catch (Throwable t) {
            return 0;
        }
    }

    private static long dropsOver(ClientGameTestContext ctx, int ticks) {
        long a = ctx.computeOnClient(mc -> drops());
        ctx.waitTicks(ticks);
        long b = ctx.computeOnClient(mc -> drops());
        return b - a;
    }

    private static int drawn(net.minecraft.client.Minecraft mc) {
        return ((List<?>) Mod.staticCall(BEAMS, "drawnPairsForTest", mc.player.getEyePosition())).size();
    }

    private static void record(net.minecraft.client.Minecraft mc) {
        BlockPos[] w = watch;
        if (!recording || w == null || mc.level == null || mc.player == null) {
            return;
        }
        boolean seen = mc.level.getBlockState(w[0]).is(Blocks.PRISMARINE) && mc.level.getBlockState(w[1]).is(Blocks.PRISMARINE);
        long[] row = {0, seen ? 1 : 0, drawn(mc), solving() ? 1 : 0};
        synchronized (ROWS) {
            ROWS.add(row);
        }
    }

    private static void println(String s) {
        System.out.println("[" + LAST + "] " + s);
    }
}
