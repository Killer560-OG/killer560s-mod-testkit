package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Mod puzzle-audit-1130 (killer560 2026-11-30: "take a look at every single puzzle and every single wasted tick").
 * <ul>
 *   <li>{@code 93-solve-waterboard-afterclick}: Hypixel dropped 83-87% of the warps Auto Water used the tick after a
 *   lever click (each resent 6-10 ticks later); two ticks after, every one landed. The sim drops a sneaking AOTV use one
 *   server tick or less after a block click ({@code SimAbilities.setTestDropWarpAfterClick}). The case proves levers
 *   were clicked and warps followed clicks, then asks that the model dropped none and no warp was resent. A mod before
 *   the fix has its warps dropped.</li>
 * </ul>
 */
public final class SimPuzzleAudit1130Tests {
    private SimPuzzleAudit1130Tests() {
    }

    private static final String SIM_ABILITIES = "com.killer560.hub.roomsim.SimAbilities";

    public static final class WaterAfterClick extends SimPuzzleSolveTests.Base {
        public WaterAfterClick() {
            super(new SimPuzzleSolveTests.Spec("waterboard-afterclick", "Water Board", "setAutoWaterEnabled",
                    "isAutoWaterEnabled", "WaterSolverConfig", "SimWaterPuzzle", 0, false, 60,
                    SimPuzzleSolveTests.Approach.NONE, "WaterSolverFeature.nextClick", "WaterSolverFeature.getCountedClicks"));
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                long seen;
                int clicks;
                int warpsAfterClick;
                int resends;
                boolean armed;

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ABILITIES, "setTestDropWarpAfterClick",
                            new Class<?>[]{boolean.class}, new Object[]{true}));
                    armed = true;
                    seen = LogTap.mark();
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    long now = LogTap.mark();
                    for (String l : LogTap.since(seen)) {
                        if (l.contains("Water: lever click sent between")) {
                            clicks++;
                        } else if (l.contains("Water: lever") && l.contains("warping onto")) {
                            warpsAfterClick++;
                        } else if (l.contains("Water:") && l.contains("sending the use again")) {
                            resends++;
                        }
                    }
                    seen = now;
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    int dropped = armed ? ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_ABILITIES,
                            "warpsDroppedAfterClick")) : -1;
                    ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ABILITIES, "setTestDropWarpAfterClick",
                            new Class<?>[]{boolean.class}, new Object[]{false}));
                    List<String> bad = new ArrayList<>();
                    if (clicks < 2 || warpsAfterClick < 1) {
                        bad.add("nothing tested: " + clicks + " sneaking lever click(s), " + warpsAfterClick
                                + " warp(s) after one");
                    }
                    if (dropped != 0) {
                        bad.add(dropped + " warp(s) used the tick after a lever click (dropped, as on Hypixel)");
                    }
                    if (solvedAt < 0) {
                        bad.add("the sim never called the puzzle complete");
                    }
                    String line = "clicks " + clicks + ", warps after a click " + warpsAfterClick + ", dropped " + dropped
                            + ", resent " + resends + ", solved at " + solvedAt;
                    SimPuzzleSpeedTests.say(name, line);
                    return bad.isEmpty() ? null : String.join("; ", bad) + " (" + line + ")";
                }
            };
        }
    }

    // ------------------------------------------------------------------ puzzle-audit-1130b

    private static final String ICE_FILL = "com.killer560.hub.roomsim.puzzles.SimIceFillPuzzle";
    private static boolean iceHooked;
    private static volatile int iceTicks;
    private static volatile int iceLast = -1;
    private static final List<int[]> ICE_LANDINGS = new ArrayList<>();

    /** Server tick of every sim Ice Fill landing, with how many landed in it. */
    private static void watchIceLandings() {
        synchronized (ICE_LANDINGS) {
            ICE_LANDINGS.clear();
        }
        iceTicks = 0;
        iceLast = -1;
        if (iceHooked) {
            return;
        }
        iceHooked = true;
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
            int now;
            try {
                now = (Integer) ModUnderTest.staticCall(ICE_FILL, "landings", new Class<?>[]{}, new Object[]{});
            } catch (AssertionError e) {
                return;
            }
            int t = ++iceTicks;
            int before = iceLast;
            iceLast = now;
            if (before >= 0 && now > before) {
                synchronized (ICE_LANDINGS) {
                    ICE_LANDINGS.add(new int[]{t, now - before});
                }
            }
        });
    }

    /**
     * {@code 93-solve-icefill-1130-adaptive} / {@code -adaptive-lag}: Auto Ice Fill with Adaptive ON (Delay 2). Adaptive
     * hopped only once the server had turned the tile packed ice, a round trip after the landing: 2.4-3.2 ticks a hop on
     * killer560's 11-30 runs. It now hops one tick after the landing while the server keeps time. Every gap between two
     * landings inside a section (gaps over 6 ticks are section starts) must average 2.2 server ticks or less, no server
     * tick may take two landings (Hypixel's "Don't move diagonally! Bad!") and no section may break. The -lag variant
     * stalls the server 200 ms on a hop six times: a stall must fall back to the packed-ice wait, never bunch.
     */
    public static class IceFillAdaptive extends SimPuzzleSolveTests.Base {
        private final boolean lag;

        public IceFillAdaptive() {
            this("icefill-1130-adaptive", false);
        }

        IceFillAdaptive(String name, boolean lag) {
            super(new SimPuzzleSolveTests.Spec(name, "Ice Fill", "setAutoIceFillEnabled", "isAutoIceFillEnabled",
                    "IceFillSolverConfig", "SimIceFillPuzzle", SimPuzzleSolveTests.AOTV_SLOT, false, 90,
                    SimPuzzleSolveTests.Approach.NONE, "IceFillSolverFeature.getCurrentPath"));
            this.lag = lag;
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                int breaks0 = -1;
                int spikes;
                int waitUntil = 10;
                boolean armed;

                @Override
                void configure(Object auto, Object cheat) {
                    ModUnderTest.set(auto, "setIceFillAdaptive", true);
                    ModUnderTest.set(auto, "setIceFillDelayTicks", 2);
                }

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    ctx.runOnClient(mc -> watchIceLandings());
                    breaks0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(ICE_FILL, "breaks",
                            new Class<?>[]{}, new Object[]{}));
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (!lag || solvedAt >= 0 || spikes >= 6) {
                        return;
                    }
                    if (armed) {
                        if (dev.testkit.harness.LagSpike.releasedAt() != 0L) {
                            armed = false;
                            spikes++;
                            waitUntil = t + 12;
                        }
                        return;
                    }
                    if (t >= waitUntil && iceLast > 0) {
                        dev.testkit.harness.LagSpike.armOnNextUse(200);
                        armed = true;
                    }
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    dev.testkit.harness.LagSpike.disarm();
                    List<int[]> l;
                    synchronized (ICE_LANDINGS) {
                        l = new ArrayList<>(ICE_LANDINGS);
                    }
                    int broke = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(ICE_FILL, "breaks",
                            new Class<?>[]{}, new Object[]{})) - breaks0;
                    int gaps = 0, sum = 0, bunched = 0;
                    for (int i = 0; i < l.size(); i++) {
                        if (l.get(i)[1] > 1) {
                            bunched++;
                        }
                        if (i > 0) {
                            int g = l.get(i)[0] - l.get(i - 1)[0];
                            if (g <= 6) {
                                gaps++;
                                sum += g;
                            }
                        }
                    }
                    double mean = gaps == 0 ? 0 : sum / (double) gaps;
                    String line = String.format(java.util.Locale.ROOT, "%d landings, %d in-section gaps averaging %.2f"
                            + " server ticks, %d bunched tick(s), %d break(s), %d stall(s), solved at %d", l.size(), gaps,
                            mean, bunched, broke, spikes, solvedAt);
                    SimPuzzleSpeedTests.say(name, line);
                    List<String> bad = new ArrayList<>();
                    if (gaps < 10) {
                        bad.add("only " + gaps + " in-section hop(s) - nothing measured");
                    }
                    if (lag && spikes < 3) {
                        bad.add("only " + spikes + " server stall(s) landed on a hop");
                    }
                    if (!lag && mean > 2.2) {
                        bad.add(String.format(java.util.Locale.ROOT, "adaptive hops average %.2f ticks (want 2.2 or less)",
                                mean));
                    }
                    if (bunched > 0) {
                        bad.add(bunched + " server tick(s) took two landings");
                    }
                    if (broke != 0) {
                        bad.add("the sim broke a section " + broke + " time(s)");
                    }
                    if (solvedAt < 0) {
                        bad.add("never solved");
                    }
                    return bad.isEmpty() ? null : String.join("; ", bad) + " (" + line + ")";
                }
            };
        }
    }

    public static final class IceFillAdaptiveLag extends IceFillAdaptive {
        public IceFillAdaptiveLag() {
            super("icefill-1130-adaptive-lag", true);
        }
    }

    /**
     * {@code 93-solve-tictactoe-1130-nochest}: Tic Tac Toe with its secret grabbed, but the secret's chest turned to stone
     * bricks before the auto starts. On killer560's 11-30 runs the auto clicked such a block three times, 12 ticks apart.
     * It must name the missing chest ("no chest at") and send no chest click, and still finish the board.
     */
    public static final class TicTacToeNoChest extends SimPuzzleSolveTests.Base {
        public TicTacToeNoChest() {
            super(new SimPuzzleSolveTests.Spec("tictactoe-1130-nochest", "Tic Tac Toe", "setAutoTicTacToeEnabled",
                    "isAutoTicTacToeEnabled", "TicTacToeSolverConfig", "SimTicTacToePuzzle", 0, false, 90,
                    SimPuzzleSolveTests.Approach.NONE, "TicTacToeSolverFeature.getBestMove"));
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                long seen;
                int replaced = -1;
                int chestClicks;
                boolean named;

                @Override
                void configure(Object auto, Object cheat) {
                    ModUnderTest.set(auto, "setTicTacToeAuraChestEnabled", true);
                    ModUnderTest.set(cheat, "setSecretAuraEnabled", true);
                    ModUnderTest.set(cheat, "setAuraChests", true);
                    ModUnderTest.call(cheat, "setAuraRange", new Class<?>[]{double.class}, new Object[]{4.5});
                }

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    replaced = ctx.computeOnClient(mc -> {
                        var server = mc.getSingleplayerServer();
                        net.minecraft.core.BlockPos c = mc.player.blockPosition();
                        java.util.concurrent.CompletableFuture<Integer> f = new java.util.concurrent.CompletableFuture<>();
                        server.execute(() -> {
                            var level = server.overworld();
                            int n = 0;
                            for (net.minecraft.core.BlockPos b : net.minecraft.core.BlockPos.betweenClosed(
                                    c.offset(-32, -12, -32), c.offset(32, 12, 32))) {
                                if (level.getBlockState(b).getBlock() instanceof net.minecraft.world.level.block.ChestBlock) {
                                    level.setBlockAndUpdate(b, net.minecraft.world.level.block.Blocks.STONE_BRICKS
                                            .defaultBlockState());
                                    n++;
                                }
                            }
                            f.complete(n);
                        });
                        try {
                            return f.get(5, java.util.concurrent.TimeUnit.SECONDS);
                        } catch (Exception e) {
                            return -1;
                        }
                    });
                    seen = LogTap.mark();
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    long now = LogTap.mark();
                    for (String l : LogTap.since(seen)) {
                        if (l.contains("TicTacToe: clicked the secret chest")) {
                            chestClicks++;
                        } else if (l.contains("TicTacToe: no chest at")) {
                            named = true;
                        }
                    }
                    seen = now;
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    String line = replaced + " chest(s) turned to stone bricks, " + chestClicks + " chest click(s), named "
                            + named + ", solved at " + solvedAt;
                    SimPuzzleSpeedTests.say(name, line);
                    List<String> bad = new ArrayList<>();
                    if (replaced < 1) {
                        bad.add("no chest found to take away - nothing tested");
                    }
                    if (chestClicks > 0) {
                        bad.add(chestClicks + " click(s) on a secret block with no chest");
                    }
                    if (!named) {
                        bad.add("the auto never said the chest is missing");
                    }
                    if (solvedAt < 0) {
                        bad.add("the board was never finished");
                    }
                    return bad.isEmpty() ? null : String.join("; ", bad) + " (" + line + ")";
                }
            };
        }
    }

    /**
     * {@code 93-solve-boulder-1130-quick}: Boulder with Secret Aura (as boulder-aura). The chest used to be left to Secret
     * Aura's own look and pace (7 ticks on killer560's 11-30 run) and the run out stood still while it turned (5 ticks).
     * From the tick the auto reports the chest in reach, it must be taken within 4 client ticks, and from the tick it is
     * taken he must be moving (horizontal speed over 0.05) within 3.
     */
    public static final class BoulderQuick extends SimPuzzleSolveTests.Base {
        public BoulderQuick() {
            super(new SimPuzzleSolveTests.Spec("boulder-1130-quick", "Boulder", "setAutoBoulderEnabled",
                    "isAutoBoulderEnabled", "BoulderSolverConfig", "SimBoulderPuzzle", SimPuzzleSolveTests.AOTV_SLOT, true,
                    60, SimPuzzleSolveTests.Approach.NONE, "BoulderSolverFeature.getNextClick",
                    "BoulderSolverFeature.getRemainingClicks"));
        }

        @Override
        boolean secretAura() {
            return true;
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                long seen;
                int inReachAt = -1;
                int takenAt = -1;
                int movingAt = -1;

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    seen = LogTap.mark();
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    long now = LogTap.mark();
                    for (String l : LogTap.since(seen)) {
                        if (inReachAt < 0 && l.contains("Boulder:") && l.contains("-> AWAIT_AURA")) {
                            inReachAt = t;
                        } else if (takenAt < 0 && l.contains("Boulder: chest") && l.contains("taken (")) {
                            takenAt = t;
                        }
                    }
                    seen = now;
                    if (takenAt >= 0 && movingAt < 0) {
                        double v = ctx.computeOnClient(mc -> mc.player.getDeltaMovement().horizontalDistance());
                        if (v > 0.05) {
                            movingAt = t;
                        }
                    }
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    String line = "in reach at " + inReachAt + ", taken at " + takenAt + ", moving at " + movingAt
                            + ", solved at " + solvedAt;
                    SimPuzzleSpeedTests.say(name, line);
                    List<String> bad = new ArrayList<>();
                    if (inReachAt < 0 || takenAt < 0) {
                        bad.add("the chest step never ran (in reach " + inReachAt + ", taken " + takenAt + ")");
                    } else if (takenAt - inReachAt > 4) {
                        bad.add("the chest took " + (takenAt - inReachAt) + " ticks from in reach (want 4 or less)");
                    }
                    if (takenAt >= 0 && (movingAt < 0 || movingAt - takenAt > 3)) {
                        bad.add("he stood " + (movingAt < 0 ? "to the end" : (movingAt - takenAt) + " ticks")
                                + " after the chest (want moving within 3)");
                    }
                    return bad.isEmpty() ? null : String.join("; ", bad) + " (" + line + ")";
                }
            };
        }
    }
}
