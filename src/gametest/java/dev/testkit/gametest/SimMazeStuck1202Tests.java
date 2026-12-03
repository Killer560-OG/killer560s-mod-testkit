package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.Set;

/**
 * mazestuck-1202: {@code 93-solve-mazepad-1202} (the way-out pad ignores the first two steps onto it, as on Hypixel when it
 * needs a step off and back on: the auto must keep stepping until it is sent out, not give up after 5 s) and
 * {@code 93-solve-mazetakeover-1202} (his own forward key held mid-walk ends the auto's walk: no maze teleport follows).
 */
public final class SimMazeStuck1202Tests {

    private static final String SIM = "com.killer560.hub.roomsim.puzzles.SimTeleportMazePuzzle";
    private static final String UTIL = "com.killer560.hub.autopuzzles.AutoPuzzleUtil";
    private static final String SEQ = "com.killer560.hub.puzzlesolvers.TeleportMazeSolverFeature";

    private SimMazeStuck1202Tests() {
    }

    private static SimPuzzleSolveTests.Spec maze(String slug, SimPuzzleSolveTests.Approach approach) {
        return new SimPuzzleSolveTests.Spec(slug, "Teleport Maze", "setAutoTeleportMazeEnabled",
                "isAutoTeleportMazeEnabled", "TeleportMazeSolverConfig", "SimTeleportMazePuzzle",
                SimPuzzleSolveTests.AOTV_SLOT, false, 90, approach,
                "TeleportMazeSolverFeature.getVisited", "TeleportMazeSolverFeature.getTeleportSeq");
    }

    private static void setIgnore(int n) {
        try {
            Class.forName(SIM).getField("endPadIgnore").setInt(null, n);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no SimTeleportMazePuzzle.endPadIgnore", e);
        }
    }

    public static final class Pad extends SimPuzzleSolveTests.Base {
        public Pad() {
            super(maze("mazepad-1202", SimPuzzleSolveTests.Approach.WALK_ONTO_START_PAD));
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                boolean sentOut;
                int solvedTick = -1;

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    setIgnore(2);
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (solvedAt < 0 || sentOut) {
                        return;
                    }
                    solvedTick = solvedTick < 0 ? t : solvedTick;
                    net.minecraft.core.BlockPos back = (net.minecraft.core.BlockPos) ModUnderTest.staticCall(SIM, "returnSpot");
                    sentOut = back != null && ctx.computeOnClient(mc -> mc.player != null
                            && mc.player.position().distanceToSqr(back.getX() + 0.5, back.getY(), back.getZ() + 0.5) < 9.0);
                }

                @Override
                boolean endsWhenSatisfied() {
                    return true;
                }

                @Override
                boolean satisfied() {
                    return sentOut;
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    setIgnore(0);
                    return sentOut ? null : "the way-out pad ignored two steps and the auto never got himself sent out";
                }

                @Override
                String summary() {
                    return "sent out=" + sentOut;
                }
            };
        }
    }

    public static final class TakeOver extends SimPuzzleSolveTests.Base {
        public TakeOver() {
            super(maze("mazetakeover-1202", SimPuzzleSolveTests.Approach.NONE));
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                double[] start;
                boolean moved;
                int heldTicks = -1;
                int seqAtHold;
                int seqNow;

                @Override
                boolean endsWhenSatisfied() {
                    return true;
                }

                @Override
                boolean satisfied() {
                    return heldTicks >= 80;
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    double[] p = ctx.computeOnClient(mc -> mc.player == null ? null
                            : new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
                    if (p == null) {
                        return;
                    }
                    if (start == null) {
                        start = p;
                    }
                    int seq = (Integer) ModUnderTest.staticCall(SEQ, "getTeleportSeq");
                    if (heldTicks >= 0) {
                        heldTicks++;
                        seqNow = seq;
                        return;
                    }
                    if (Math.abs(p[0] - start[0]) + Math.abs(p[2] - start[2]) > 1.0) {
                        moved = true;
                        seqAtHold = seq;
                        seqNow = seq;
                        heldTicks = 0;
                        hold(Set.of("key.forward"));
                    }
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    hold(null);
                    if (!moved) {
                        return "the auto never started walking, so the take-over was not tested";
                    }
                    return seqNow != seqAtHold ? "the auto kept walking onto a pad after he pressed forward" : null;
                }

                @Override
                String summary() {
                    return "held " + heldTicks + " ticks, teleports since " + (seqNow - seqAtHold);
                }
            };
        }

        private static void hold(Set<String> keys) {
            try {
                Class.forName(UTIL).getField("heldForTest").set(null, keys);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("no AutoPuzzleUtil.heldForTest", e);
            }
        }
    }
}
