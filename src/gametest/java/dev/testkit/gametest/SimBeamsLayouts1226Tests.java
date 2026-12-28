package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code 1226-beams-melee-layouts} (beams-order-1226): Auto Creeper Beams, Melee, over the lit pairs of his own Hypixel runs
 * ({@link #HIS}), each played twice in one client: with the mod's hit order and with the live one
 * ({@code AutoBeams.testLiveOrder}). He is teleported in at the door with the auto on; counted from the tick he is there to
 * the eighth hit. The order must be no slower than the live one on any layout and faster over all of them. Fails on a jar
 * with no order, and when a visit does not end in eight hits.
 *
 * <p>Environment: {@code KM_BEAMS_LAYOUTS=all} plays every four of the eleven pairs, {@code KM_BEAMS_LAYOUTS=0.1.4.5,...}
 * just those; {@code KM_BEAMS_ORDER_ONLY=1} leaves the live order out; {@code KM_BEAMS_PING} the round trip in ms (40),
 * {@code KM_BEAMS_ROTATION} the room's rotation (270).
 */
public final class SimBeamsLayouts1226Tests {

    private SimBeamsLayouts1226Tests() {
    }

    /** The solver's eleven pairs, room-relative, in its file's order. */
    private static final int[][][] PAIRS = {
            {{15, 74, 15}, {15, 84, 13}}, {{15, 78, 3}, {15, 76, 27}}, {{22, 80, 22}, {4, 72, 8}}, {{24, 77, 7}, {5, 76, 24}},
            {{27, 78, 14}, {2, 75, 16}}, {{26, 78, 12}, {3, 76, 18}}, {{25, 79, 21}, {4, 75, 9}}, {{25, 76, 23}, {6, 74, 5}},
            {{18, 82, 8}, {10, 69, 27}}, {{18, 81, 21}, {9, 69, 3}}, {{9, 81, 20}, {26, 70, 7}}};
    /** The pairs lit in his runs of 2026-12. */
    private static final int[][] HIS = {{0, 3, 5, 7, 10}, {0, 1, 4, 6, 8}, {0, 1, 4, 5, 10}, {0, 3, 4, 7, 8}, {0, 1, 3, 4, 6},
            {0, 1, 5, 7}, {0, 2, 5, 8, 9}, {0, 1, 6, 8, 10}, {0, 4, 6, 10}, {0, 3, 4, 8}, {0, 1, 3, 5, 7}, {0, 3, 5, 6, 8},
            {0, 4, 5, 7, 10}, {0, 4, 5, 6}, {0, 2, 4, 7, 8, 9}, {0, 2, 4, 6, 7, 9}};
    private static final boolean ORDER_ONLY = "1".equals(System.getenv("KM_BEAMS_ORDER_ONLY"));
    private static final int VISIT_MAX = 160;
    private static final String SOLVER = Mod.ROOT + "puzzlesolvers.BeamsSolverFeature";
    private static final String BEAMS = "autopuzzles.AutoBeams";
    private static final Pattern HIT = Pattern.compile("Beams \\(melee\\): hit (-?\\d+, -?\\d+, -?\\d+) ");

    public static final class Layouts extends SimBeamsMeleeTests.MeleeBase {
        public Layouts() {
            super("layouts");
        }

        @Override
        String scenarioName() {
            return "1226-beams-melee-layouts";
        }

        @Override
        int rotation() {
            return Integer.parseInt(env("KM_BEAMS_ROTATION", "270"));
        }

        @Override
        SolveExtra extra() {
            return new Watch();
        }
    }

    private static final class Watch extends SimBeamsMeleeTests.MeleeWatch {
        private final List<String> failures = new ArrayList<>();
        private int plannedSum;
        private int liveSum;

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            boolean hook = hasHook();
            int ping = Integer.parseInt(env("KM_BEAMS_PING", "40"));
            double[] in = ctx.computeOnClient(mc -> feet(SimPuzzleSolveTests.rel(mc, 15, 69, 5)));
            BlockPos outside = ctx.computeOnClient(mc -> SimPuzzleSolveTests.rel(mc, 15, 69, -6));
            ctx.runOnClient(mc -> Latency.install(ping));
            for (int[] layout : layouts()) {
                int[] took = {-1, -1};
                for (int live = hook ? 0 : 1; live < (ORDER_ONLY ? 1 : 2); live++) {
                    took[live] = visit(ctx, layout, live == 1, in, outside);
                }
                plannedSum += Math.max(0, took[0]);
                liveSum += Math.max(0, took[1]);
                if (!ORDER_ONLY && took[1] < 0 || hook && took[0] < 0) {
                    failures.add(name(layout) + " was not played to eight hits");
                } else if (!ORDER_ONLY && took[0] > took[1]) {
                    failures.add(name(layout) + " took " + took[0] + " ticks with the order, " + took[1] + " without");
                }
            }
            say("LAYOUTS sum with the order " + plannedSum + " ticks, without " + liveSum);
            if (!hook) {
                failures.add("this jar has no hit order (no AutoBeams.testLiveOrder)");
            } else if (!ORDER_ONLY && plannedSum >= liveSum) {
                failures.add("the order is not faster: " + plannedSum + " ticks against " + liveSum);
            }
            ctx.runOnClient(mc -> {
                Latency.remove();
                auto(false);
                liveOrder(false);
            });
            allLit(ctx, in, outside);
            teleport(ctx, in);
            ctx.waitTicks(20);
            super.beforeAutoOn(ctx);
            seen = LogTap.mark();
        }

        /** Every lantern lit again, from inside: only seeing that does the solver take the room as armed anew. */
        private void allLit(ClientGameTestContext ctx, double[] in, BlockPos outside) {
            teleport(ctx, feet(outside));
            ctx.waitFor(mc -> !"Creeper Beams".equals(SimPuzzleSolveTests.liveRoom(mc)));
            ctx.waitTicks(4);
            teleport(ctx, in);
            ctx.waitFor(mc -> "Creeper Beams".equals(SimPuzzleSolveTests.liveRoom(mc)));
            ctx.waitTicks(4);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(Mod.ROOT + "roomsim.puzzles.SimCreeperPuzzle", "reset"));
            solverLists(ctx, PAIRS.length);
        }

        private void solverLists(ClientGameTestContext ctx, int pairs) {
            ctx.waitFor(mc -> !(Boolean) ModUnderTest.staticCall(SOLVER, "roomSolved")
                    && ((List<?>) ModUnderTest.staticCall(SOLVER, "getActivePairs")).size() == pairs);
        }

        /** Ticks from his landing at the door to the eighth hit, or -1. */
        private int visit(ClientGameTestContext ctx, int[] layout, boolean live, double[] in, BlockPos outside) {
            int[][][] lit = new int[layout.length][][];
            for (int i = 0; i < layout.length; i++) {
                lit[i] = PAIRS[layout[i]];
            }
            BlockPos stand = outside.below();
            ctx.runOnClient(mc -> {
                auto(false);
                liveOrder(live);
                var server = mc.getSingleplayerServer();
                server.execute(() -> server.overworld().setBlockAndUpdate(stand, Blocks.STONE.defaultBlockState()));
            });
            allLit(ctx, in, outside);
            String done = SimBeamsMeleeTests.keepLit(ctx, lit, (level, sp) -> {
            });
            if (!done.startsWith("ok")) {
                throw new AssertionError(name(layout) + ": " + done);
            }
            solverLists(ctx, layout.length);
            teleport(ctx, feet(outside));
            ctx.waitFor(mc -> !"Creeper Beams".equals(SimPuzzleSolveTests.liveRoom(mc)));
            ctx.runOnClient(mc -> auto(true));
            ctx.waitTicks(6);
            long mark = LogTap.mark();
            teleport(ctx, in);
            int arrived = -1;
            List<Integer> hits = new ArrayList<>();
            int off = 0;
            for (int t = 0; t < VISIT_MAX && hits.size() < 8; t++) {
                ctx.waitTicks(1);
                if (arrived < 0 && ctx.computeOnClient(mc -> mc.player.distanceToSqr(in[0], in[1], in[2]) < 1.0)) {
                    arrived = t;
                }
                long now = LogTap.mark();
                for (String l : LogTap.since(mark)) {
                    Matcher m = HIT.matcher(l);
                    if (m.find()) {
                        hits.add(t - arrived);
                    } else if (l.contains("the order's way to ") || l.contains("no order for the lit pairs")) {
                        off++;
                        say("  off the order: " + l.replaceAll("^.*Beams \\(melee\\): ", ""));
                    }
                }
                mark = now;
            }
            say(String.format(Locale.ROOT, "LAYOUT %s %s: %s ticks, hits at %s%s", name(layout), live ? "live" : "order",
                    hits.size() < 8 ? "NOT DONE, " + hits.size() + " hits," : String.valueOf(hits.get(7)), hits,
                    off > 0 ? ", " + off + " step(s) off the order" : ""));
            ctx.waitTicks(6);
            return hits.size() < 8 ? -1 : hits.get(7);
        }

        private void say(String l) {
            SimBeamsMeleeTests.say(name, l);
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            String v = super.verdict(ctx, solvedAt);
            return v != null ? v : failures.isEmpty() ? null : String.join("; ", failures);
        }
    }

    private static String env(String key, String otherwise) {
        String v = System.getenv(key);
        return v == null || v.isBlank() ? otherwise : v.trim();
    }

    private static List<int[]> layouts() {
        String which = env("KM_BEAMS_LAYOUTS", "his");
        List<int[]> out = new ArrayList<>();
        if ("his".equals(which)) {
            return List.of(HIS);
        }
        if (!"all".equals(which)) {
            for (String l : which.split(",")) {
                out.add(java.util.Arrays.stream(l.split("\\.")).mapToInt(Integer::parseInt).toArray());
            }
            return out;
        }
        for (int m = 0; m < 1 << PAIRS.length; m++) {
            if (Integer.bitCount(m) == 4) {
                int mask = m;
                out.add(java.util.stream.IntStream.range(0, PAIRS.length).filter(i -> (mask >> i & 1) == 1).toArray());
            }
        }
        return out;
    }

    private static String name(int[] layout) {
        return java.util.Arrays.stream(layout).mapToObj(String::valueOf).collect(java.util.stream.Collectors.joining("."));
    }

    private static double[] feet(BlockPos p) {
        return new double[]{p.getX() + 0.5, p.getY(), p.getZ() + 0.5};
    }

    private static void teleport(ClientGameTestContext ctx, double[] at) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> server.getPlayerList().getPlayer(uuid).teleportTo(at[0], at[1], at[2]));
        });
    }

    private static void auto(boolean on) {
        Object cfg = ModUnderTest.config(Mod.ROOT + "autopuzzles.AutoPuzzlesConfig");
        ModUnderTest.set(cfg, "setAutoPuzzlesMasterEnabled", on);
        ModUnderTest.set(cfg, "setEtherwarpReposition", true);
        ModUnderTest.set(cfg, "setAutoBeamsEnabled", on);
    }

    /** The mod's hit order (false) or its live one; a jar without the switch has the live one only. */
    static void liveOrder(boolean live) {
        if (!hasHook()) {
            return;
        }
        ModUnderTest.staticCall(Mod.ROOT + BEAMS, "testLiveOrder", new Class<?>[]{boolean.class}, new Object[]{live});
    }

    private static boolean hasHook() {
        try {
            Mod.cls(BEAMS).getDeclaredMethod("testLiveOrder", boolean.class);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }
}
