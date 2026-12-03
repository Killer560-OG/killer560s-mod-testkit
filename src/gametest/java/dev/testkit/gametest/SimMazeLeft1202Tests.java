package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * mazeleft-1202 (mod branch mazeleft-1202): {@code 93-solve-mazeresume-1202} (his key ends the entrance walk, and once it rests
 * the auto walks on to the start pad), {@code 93-solve-mazechest-stop-1202} (the walk to the center chest stops at the first spot
 * the click reaches), {@code 93-solve-mazedone-1202} (a finished maze is never walked into again), {@code 93-solve-boulderline-1202}
 * (the run into and out of Boulder is one exact line; ticks printed), and {@code 93-solve-takeover-boulder-1202} /
 * {@code -weirdos-} / {@code -tictactoe-} (his movement key ends those autos' walks).
 */
public final class SimMazeLeft1202Tests {

    private static final String SIM = "com.killer560.hub.roomsim.puzzles.SimTeleportMazePuzzle";
    private static final String UTIL = "com.killer560.hub.autopuzzles.AutoPuzzleUtil";
    private static final String SEQ = "com.killer560.hub.puzzlesolvers.TeleportMazeSolverFeature";

    private SimMazeLeft1202Tests() {
    }

    static void hold(Set<String> keys) {
        try {
            Class.forName(UTIL).getField("heldForTest").set(null, keys);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no AutoPuzzleUtil.heldForTest", e);
        }
    }

    private static double[] pos(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc.player == null ? null
                : new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
    }

    private static int seq() {
        return (Integer) ModUnderTest.staticCall(SEQ, "getTeleportSeq");
    }

    // ------------------------------------------------------------------ the maze

    /** His forward key ends the entrance walk; released, the auto walks on and the start pad teleports him. */
    public static final class Resume extends SimPuzzleSolveTests.Base {
        public Resume() {
            super(SimMazeStuck1202Tests.maze("mazeresume-1202", SimPuzzleSolveTests.Approach.NONE));
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                double[] start;
                double[] atHold;
                double[] endHold;
                int heldTicks = -1;
                int seqAtHold;
                boolean resumed;
                boolean retriedAlone;
                int restartAt = -1;

                @Override
                boolean endsWhenSatisfied() {
                    return true;
                }

                @Override
                boolean satisfied() {
                    return resumed;
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    double[] p = pos(ctx);
                    if (p == null) {
                        return;
                    }
                    if (start == null) {
                        start = p;
                    }
                    if (heldTicks < 0) {
                        if (Math.abs(p[0] - start[0]) + Math.abs(p[2] - start[2]) > 1.0) {
                            atHold = p;
                            seqAtHold = seq();
                            heldTicks = 0;
                            hold(Set.of("key.forward"));
                        }
                        return;
                    }
                    heldTicks++;
                    if (heldTicks == 15) {
                        endHold = p;
                        hold(null); // he lets go, still in the entrance
                    }
                    // mazestuck-1202 (shipped): after his keys stopped the walk it is NOT retried this visit on its own.
                    // His 12-02 words (restarting autopilot in the entrance): a restart walks him out. Both hold.
                    if (heldTicks > 15 && restartAt < 0 && seq() != seqAtHold) {
                        retriedAlone = true;
                    }
                    if (heldTicks == 50) {
                        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                                "setAutoTeleportMazeEnabled", false));
                    }
                    if (heldTicks == 53) {
                        restartAt = heldTicks;
                        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                                "setAutoTeleportMazeEnabled", true));
                    }
                    if (restartAt >= 0 && seq() != seqAtHold) {
                        resumed = true;
                    }
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    hold(null);
                    if (atHold == null) {
                        return "the auto never started walking - nothing was tested";
                    }
                    if (endHold != null && Math.hypot(endHold[0] - atHold[0], endHold[2] - atHold[2]) > 2.5) {
                        return "the auto kept walking while his forward key was down";
                    }
                    if (retriedAlone) {
                        return "the auto walked on by itself after his keys stopped it (mazestuck-1202: not retried this visit)";
                    }
                    return resumed ? null : "his key ended the walk and a restart of the auto in the entrance never walked on to the start pad";
                }

                @Override
                String summary() {
                    return "held 15 ticks, retried alone=" + retriedAlone + ", resumed after a restart=" + resumed;
                }
            };
        }
    }

    /** The reward chest's first two clicks are refused (a slow server): the walk must not go on to the chest's middle meanwhile. */
    public static final class ChestStop extends SimPuzzleSolveTests.Base {
        public ChestStop() {
            super(SimMazeStuck1202Tests.maze("mazechest-stop-1202", SimPuzzleSolveTests.Approach.WALK_ONTO_START_PAD));
        }

        private static int refuse() {
            try {
                return Class.forName(SIM).getField("chestRefuse").getInt(null);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("no SimTeleportMazePuzzle.chestRefuse", e);
            }
        }

        private static void setRefuse(int n) {
            try {
                Class.forName(SIM).getField("chestRefuse").setInt(null, n);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("no SimTeleportMazePuzzle.chestRefuse", e);
            }
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                double[] first;
                double[] last;
                boolean done;

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    setRefuse(2); // the auto sends at most 4 clicks: two refused, the third answered
                }

                @Override
                boolean endsWhenSatisfied() {
                    return true;
                }

                @Override
                boolean satisfied() {
                    return done;
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    int left = refuse();
                    if (left < 2 && first == null) {
                        first = pos(ctx); // the first refused chest click: he is in reach
                    }
                    if (left == 0 && first != null && !done) {
                        last = pos(ctx);
                        done = true;
                    }
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    setRefuse(0);
                    if (first == null || last == null) {
                        return "the auto never clicked the chest - nothing was tested";
                    }
                    double moved = Math.hypot(last[0] - first[0], last[2] - first[2]);
                    return moved > 0.8 ? "he walked " + String.format(Locale.ROOT, "%.2f", moved)
                            + " blocks on toward the chest's middle after the first click was in reach" : null;
                }

                @Override
                String summary() {
                    return first == null || last == null ? "no click" : String.format(Locale.ROOT, "moved %.2f after the first click",
                            Math.hypot(last[0] - first[0], last[2] - first[2]));
                }
            };
        }
    }

    /** After the maze is done and he is put back in its entrance, the auto leaves him standing. */
    public static final class Done extends SimPuzzleSolveTests.Base {
        public Done() {
            super(SimMazeStuck1202Tests.maze("mazedone-1202", SimPuzzleSolveTests.Approach.WALK_ONTO_START_PAD));
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                double[] entrance;
                int back = -1;
                int seqBack;
                boolean doneSeen;
                boolean ended;
                boolean moved;

                @Override
                boolean endsWhenSatisfied() {
                    return true;
                }

                @Override
                boolean satisfied() {
                    return ended;
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (entrance == null) {
                        entrance = pos(ctx);
                    }
                    if (back < 0) {
                        doneSeen |= LogTap.since(mark).stream().anyMatch(l -> l.contains("out after the last cell - done") || l.contains("Teleport Maze: done"));
                        if (doneSeen) {
                            back = 0;
                            double[] e = entrance;
                            ctx.runOnClient(mc -> {
                                var server = mc.getSingleplayerServer();
                                var uuid = mc.player.getUUID();
                                server.execute(() -> {
                                    var sp = server.getPlayerList().getPlayer(uuid);
                                    if (sp != null) {
                                        sp.teleportTo(e[0], e[1], e[2]);
                                    }
                                });
                            });
                        }
                        return;
                    }
                    back++;
                    double[] p = pos(ctx);
                    if (back == 30) {
                        entrance = p; // settled after the teleport
                        seqBack = seq();
                    } else if (back > 30) {
                        moved |= Math.hypot(p[0] - entrance[0], p[2] - entrance[2]) > 1.0 || seq() != seqBack;
                        ended = back >= 130;
                    }
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    List<String> log = LogTap.since(mark);
                    if (!doneSeen) {
                        return "the maze never finished - nothing was tested";
                    }
                    if (moved) {
                        return "the maze was already done and the auto walked him onto its start pad again";
                    }
                    return null;
                }

                @Override
                String summary() {
                    return "done seen=" + doneSeen + " moved after=" + moved;
                }
            };
        }
    }

    // ------------------------------------------------------------------ Boulder's line

    /**
     * Boulder, Secret Aura on, speed 600, each run at the next quarter turn, landing with the yaw 172 degrees off the run (as his
     * 12-02 log did). The run in and the run out are each measured against the straight line between their two ends; the ticks from
     * the start to the first step, to the stop at the bars, to the chest taken, to the first step out and to finished are printed.
     */
    public static final class BoulderLine extends SimPuzzleSpeedTests.BoulderSpeedBase {
        public BoulderLine() {
            super("boulderline-1202");
        }

        @Override
        boolean secretAura() {
            return true;
        }

        @Override
        SolveExtra extra() {
            return new SimPuzzleSpeedTests.Timed() {
                final List<double[]> track = new ArrayList<>();
                int startTick = -1;
                int barsTick = -1;
                int chestTick = -1;
                int exitTick = -1;
                int firstMove = -1;
                int outMove = -1;
                double[] last;

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    ctx.runOnClient(mc -> mc.player.setYRot(mc.player.getYRot() + 172f));
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    super.tick(ctx, t, solvedAt, container);
                    double[] p = pos(ctx);
                    if (p != null && startTick >= 0 && endTick < 0) {
                        track.add(new double[]{t, p[0], p[2]});
                        if (last != null && Math.hypot(p[0] - last[0], p[2] - last[2]) > 0.05) {
                            if (firstMove < 0) {
                                firstMove = t;
                            }
                            if (exitTick >= 0 && outMove < 0) {
                                outMove = t;
                            }
                        }
                        last = p;
                    }
                }

                @Override
                void line(int t, String l) {
                    if (!l.contains("[AutoPuzzles] Boulder:")) {
                        return;
                    }
                    if (startTick < 0 && l.contains("Boulder: started")) {
                        startTick = t;
                    }
                    if (barsTick < 0 && l.contains("RUN_TO_BARS -> AWAIT_AURA")) {
                        barsTick = t;
                    }
                    if (chestTick < 0 && l.contains("Boulder: chest ") && l.contains(" taken ")) {
                        chestTick = t;
                    }
                    if (exitTick < 0 && l.contains("-> EXIT")) {
                        exitTick = t;
                    }
                    if (endTick < 0 && l.contains("Boulder: finished")) {
                        endTick = t;
                    }
                }

                /** Largest distance of the samples in [from, to] from the line between the first and last of them. */
                private double deviation(int from, int to) {
                    List<double[]> seg = new ArrayList<>();
                    for (double[] s : track) {
                        if (s[0] >= from && s[0] <= to) {
                            seg.add(s);
                        }
                    }
                    if (seg.size() < 3) {
                        return -1;
                    }
                    double[] a = seg.get(0);
                    double[] b = seg.get(seg.size() - 1);
                    double dx = b[1] - a[1];
                    double dz = b[2] - a[2];
                    double len = Math.hypot(dx, dz);
                    if (len < 2.0) {
                        return -1;
                    }
                    double max = 0;
                    for (double[] s : seg) {
                        max = Math.max(max, Math.abs((s[1] - a[1]) * dz - (s[2] - a[2]) * dx) / len);
                    }
                    return max;
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    if (startTick < 0 || barsTick < 0 || exitTick < 0 || endTick < 0) {
                        return "Boulder did not run its start, bars, exit and finish (" + startTick + "/" + barsTick + "/"
                                + exitTick + "/" + endTick + ") - nothing was measured";
                    }
                    double in = deviation(firstMove, barsTick);
                    double out = deviation(outMove < 0 ? exitTick : outMove, endTick);
                    System.out.println(String.format(Locale.ROOT, "[%s] BOULDERLINE start->first step %d ticks, first step->bars %d, "
                                    + "bars->chest taken %d, chest->first step out %d, out->finished %d; line deviation in %.3f out %.3f",
                            name, firstMove - startTick, barsTick - firstMove, chestTick - barsTick,
                            outMove - chestTick, endTick - outMove, in, out));
                    StringBuilder sb = new StringBuilder();
                    for (double[] s : track) {
                        if (s[0] >= (outMove < 0 ? exitTick : outMove) && s[0] <= endTick) {
                            sb.append(String.format(Locale.ROOT, " %d:%.3f,%.3f", (int) s[0], s[1], s[2]));
                        }
                    }
                    System.out.println("[" + name + "] BOULDERLINE out track (tick:x,z)" + sb);
                    if (in < 0) {
                        return "the run in was too short to measure";
                    }
                    if (in > 0.12) {
                        return String.format(Locale.ROOT, "the run in bends %.2f blocks off the straight line", in);
                    }
                    if (out > 0.12) {
                        return String.format(Locale.ROOT, "the run out bends %.2f blocks off the straight line", out);
                    }
                    return null;
                }

                @Override
                String summary() {
                    return String.format(Locale.ROOT, "ticks: first step %d, bars %d, chest %d, finished %d", firstMove - startTick,
                            barsTick - startTick, chestTick - startTick, endTick - startTick);
                }

                @Override
                boolean satisfied() {
                    return endTick >= 0;
                }
            };
        }
    }

    // ------------------------------------------------------------------ his key ends the other autos' walks

    /** After {@code walkLine} shows in the log and he has moved, forward is held (his key): nothing may carry him on. */
    static class TakeOverExtra extends SolveExtra {
        private final String walkLine;
        private final String gaveWay;
        double[] atHold;
        double[] afterSettle;
        double[] end;
        int held = -1;
        boolean sawWalk;
        double[] start;

        private final boolean inRoom;

        TakeOverExtra(String walkLine, String gaveWay) {
            this(walkLine, gaveWay, false);
        }

        /** {@code inRoom}: he is put 8 blocks into the room first, on a floor the walk can plan from, and Etherwarp Reposition and the Interactive Map are off. */
        TakeOverExtra(String walkLine, String gaveWay, boolean inRoom) {
            this.walkLine = walkLine;
            this.gaveWay = gaveWay;
            this.inRoom = inRoom;
        }

        @Override
        void configure(Object auto, Object cheat) {
            if (inRoom) {
                ModUnderTest.set(auto, "setEtherwarpReposition", false);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"), "setInteractiveMapEnabled", false);
            }
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            if (inRoom) {
                double[] p = pos(ctx);
                double[] spot = ctx.computeOnClient(mc -> {
                    for (int d = 8; d >= 4; d -= 2) {
                        for (int[] dir : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                            double[] s = SimPuzzleSolveTests.floorNear(mc,
                                    net.minecraft.core.BlockPos.containing(p[0] + dir[0] * d, p[1], p[2] + dir[1] * d));
                            if (s != null && Math.abs(s[1] - p[1]) <= 1.5) {
                                return s;
                            }
                        }
                    }
                    return null;
                });
                SimPuzzleSolveTests.teleport(ctx, "takeover", spot, "8 blocks into the room");
            }
        }

        @Override
        boolean endsWhenSatisfied() {
            return true;
        }

        @Override
        boolean satisfied() {
            return held >= 40;
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            double[] p = pos(ctx);
            if (p == null) {
                return;
            }
            if (start == null) {
                start = p;
            }
            if (held >= 0) {
                held++;
                if (held == 5) {
                    afterSettle = p;
                }
                end = p;
                return;
            }
            sawWalk |= LogTap.since(mark).stream().anyMatch(l -> l.contains(walkLine));
            if (sawWalk && Math.hypot(p[0] - start[0], p[2] - start[2]) > 0.6) {
                atHold = p;
                held = 0;
                hold(Set.of("key.forward"));
            }
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            hold(null);
            if (atHold == null) {
                return "the auto never walked (" + walkLine + ") - nothing was tested";
            }
            if (afterSettle != null && end != null && Math.hypot(end[0] - afterSettle[0], end[2] - afterSettle[2]) > 0.4) {
                return "the auto walked him on for " + String.format(Locale.ROOT, "%.2f",
                        Math.hypot(end[0] - afterSettle[0], end[2] - afterSettle[2])) + " blocks after he pressed forward";
            }
            return LogTap.since(mark).stream().anyMatch(l -> l.contains(gaveWay)) ? null
                    : "it stopped but never logged '" + gaveWay + "'";
        }

        @Override
        String summary() {
            return "held " + held + " ticks";
        }
    }

    public static final class TakeOverBoulder extends SimPuzzleSpeedTests.BoulderSpeedBase {
        public TakeOverBoulder() {
            super("takeover-boulder-1202");
        }

        @Override
        boolean secretAura() {
            return true;
        }

        @Override
        int simSpeed() {
            return 0;
        }

        @Override
        SolveExtra extra() {
            return new TakeOverExtra("Boulder: started", "you pressed a movement key");
        }
    }

    public static final class TakeOverWeirdos extends SimPuzzleSolveTests.Base {
        public TakeOverWeirdos() {
            super(new SimPuzzleSolveTests.Spec("takeover-weirdos-1202", "Three Weirdos", "setAutoWeirdosEnabled",
                    "isAutoWeirdosEnabled", "WeirdosSolverConfig", "SimQuizPuzzle", SimPuzzleSolveTests.AOTV_SLOT, false,
                    60, SimPuzzleSolveTests.Approach.NONE, "WeirdosSolverFeature.getCorrectChestPos",
                    "WeirdosSolverFeature.getWrongChestCount"));
        }

        @Override
        SolveExtra extra() {
            return new TakeOverExtra(" - walking to ", "he pressed a movement key", true);
        }
    }

    public static final class TakeOverTicTacToe extends SimPuzzleSolveTests.Base {
        public TakeOverTicTacToe() {
            super(new SimPuzzleSolveTests.Spec("takeover-tictactoe-1202", "Tic Tac Toe", "setAutoTicTacToeEnabled",
                    "isAutoTicTacToeEnabled", "TicTacToeSolverConfig", "SimTicTacToePuzzle", SimPuzzleSolveTests.AOTV_SLOT, false,
                    60, SimPuzzleSolveTests.Approach.NONE, "TicTacToeSolverFeature.getBestMove"));
        }

        @Override
        SolveExtra extra() {
            return new TakeOverExtra("is out of reach - walking to ", "he pressed a movement key", true);
        }
    }
}
