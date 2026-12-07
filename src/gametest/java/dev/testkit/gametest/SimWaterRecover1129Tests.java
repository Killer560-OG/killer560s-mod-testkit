package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.List;

/**
 * Water Board failed on Hypixel (killer560 2026-11-29, board 1, wool 014): a 1.85 s server stall fell between two timed
 * levers, the solver timed them on client ticks, so the last two went ~37 water ticks early and the board never finished.
 * Mod waterboard-fail-1129 times the levers on server ticks and puts a failed board back (levers clicked back, water
 * drained, solved again), up to two resets a visit for the auto. Played by {@link SimPuzzleSolveTests.Base} on the sim's
 * Water Board with wool 014 forced ({@code SimWaterPuzzle.forceBoardForTest}; the stall case also on board 1):
 * <ul>
 *   <li>93-solve-waterboard-stall1129: a 37-tick server stall ({@code PerTickServerClock.holdForTest}, the sim's water
 *       holds with it) right after the third counted click. Must solve with no reset, and the stall must have happened
 *       (the clock 30+ ticks behind the client 60 ticks later).</li>
 *   <li>93-solve-waterboard-recover1129: the first timed click of the first run is not counted (as an early one is not,
 *       {@code spoilRunsForTest(1)}): the solver must call the board failed, the auto reset it and the board solve.</li>
 *   <li>93-solve-waterboard-otherset1205: as recover on board 1, and the retry must use the other bundled set (live
 *       12-05: board 2 / 234 failed three runs on the same clicks); the sim follows the mod's set.</li>
 *   <li>93-solve-waterboard-giveup1129: every run spoiled ({@code spoilRunsForTest(3)}): after two resets the auto must
 *       give up (its "stopping for this room" line), click nothing more, and the room stays unsolved.</li>
 * </ul>
 */
public final class SimWaterRecover1129Tests {

    private SimWaterRecover1129Tests() {
    }

    private static final String SOLVER = "com.killer560.hub.puzzlesolvers.WaterSolverFeature";
    private static final String SIM = "com.killer560.hub.roomsim.puzzles.SimWaterPuzzle";
    private static final String CLOCK = "com.killer560.hub.util.PerTickServerClock";

    private static SimPuzzleSolveTests.Spec spec(String slug, int seconds) {
        return new SimPuzzleSolveTests.Spec(slug, "Water Board", "setAutoWaterEnabled", "isAutoWaterEnabled",
                "WaterSolverConfig", "SimWaterPuzzle", 0, false, seconds, SimPuzzleSolveTests.Approach.NONE,
                "WaterSolverFeature.nextClick", "WaterSolverFeature.getCountedClicks",
                "WaterSolverFeature.getOpenedWaterTick", "WaterSolverFeature.getTickCounter",
                "WaterSolverFeature.recoverySerial");
    }

    public static final class Stall extends SimPuzzleSolveTests.Base {
        public Stall() {
            super(spec("waterboard-stall1129", 70));
        }

        @Override
        SolveExtra extra() {
            return new Extra(1, 0) {
                long heldAt = -1;
                long clockAt;
                long lag = -1;

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (heldAt < 0 && counted(ctx) >= 3) {
                        heldAt = t;
                        clockAt = ctx.computeOnClient(mc -> {
                            ModUnderTest.staticCall(CLOCK, "holdForTest", new Class<?>[]{int.class}, new Object[]{37});
                            return (Long) ModUnderTest.staticCall(CLOCK, "now");
                        });
                        SimPuzzleRoundTests.say(name, "server stall of 37 ticks from t=" + t + " (clock " + clockAt + ")");
                    } else if (heldAt >= 0 && lag < 0 && t >= heldAt + 60) {
                        long now = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(CLOCK, "now"));
                        lag = (t - heldAt) - (now - clockAt);
                        SimPuzzleRoundTests.say(name, "60 ticks after the stall the server clock moved " + (now - clockAt)
                                + " (" + lag + " behind)");
                    }
                }

                @Override
                String check(ClientGameTestContext ctx, int solvedAt, int resets) {
                    if (heldAt < 0) return "the stall never started (3 clicks never counted)";
                    if (lag < 30) return "the stall did not hold the server clock (" + lag + " ticks behind, want 30+)";
                    if (resets != 0) return resets + " board reset(s): the stall should be absorbed by the timing alone";
                    if (solvedAt < 0) return "board 1 / 014 not solved through a 37-tick stall";
                    return null;
                }
            };
        }
    }

    public static final class Recover extends SimPuzzleSolveTests.Base {
        public Recover() {
            super(spec("waterboard-recover1129", 110));
        }

        @Override
        SolveExtra extra() {
            return new Extra(-1, 1) {
                @Override
                String check(ClientGameTestContext ctx, int solvedAt, int resets) {
                    if (resets < 1) return "the solver never called the spoiled board failed";
                    if (!logged("Water: board failed - clicking its levers back (reset 1 of 2)")) {
                        return "the auto never began a reset";
                    }
                    if (!logged("recovery: water drained")) return "the solver never loaded the board again after the reset";
                    if (solvedAt < 0) return "not solved after the reset";
                    return null;
                }
            };
        }
    }

    public static final class OtherSet extends SimPuzzleSolveTests.Base {
        public OtherSet() {
            super(spec("waterboard-otherset1205", 120));
        }

        @Override
        SolveExtra extra() {
            return new Extra(1, 1) {
                @Override
                String check(ClientGameTestContext ctx, int solvedAt, int resets) {
                    if (resets < 1) return "the solver never called the spoiled board failed";
                    if (!logged("failed with its times - trying the")) return "the failed board did not move to the other bundled set";
                    if (solvedAt < 0) return "not solved with the other set's clicks";
                    return null;
                }
            };
        }
    }

    public static final class GiveUp extends SimPuzzleSolveTests.Base {
        public GiveUp() {
            super(spec("waterboard-giveup1129", 120));
        }

        @Override
        boolean expectsHold() {
            return true;
        }

        @Override
        SolveExtra extra() {
            return new Extra(-1, 3) {
                int gaveUpAt = -1;
                int countedThen;
                boolean clickedAfter;

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (gaveUpAt < 0 && t % 10 == 0 && logged("board failed again after 2 resets - stopping for this room")) {
                        gaveUpAt = t;
                        countedThen = counted(ctx);
                        SimPuzzleRoundTests.say(name, "gave up at t=" + t + " with " + countedThen + " click(s) counted");
                    } else if (gaveUpAt >= 0 && t > gaveUpAt + 20 && counted(ctx) != countedThen) {
                        clickedAfter = true;
                    }
                }

                @Override
                String check(ClientGameTestContext ctx, int solvedAt, int resets) {
                    if (gaveUpAt < 0) return "the auto never gave up (" + resets + " failed board(s) seen)";
                    if (resets < 3) return "gave up after only " + resets + " failed board(s), want 3";
                    if (clickedAfter) return "the auto clicked a lever after giving up";
                    if (solvedAt >= 0) return "solved although every run was spoiled";
                    return null;
                }
            };
        }
    }

    /** Forces board 1 / 014 and spoils the first {@code spoil} runs; {@link #check} judges with the resets seen. */
    private abstract static class Extra extends SolveExtra {
        private final int board;
        private final int spoil;
        private int resetsBefore;
        private String summary = "not evaluated";

        /** {@code board} -1 keeps the room's own markers (board 0): forcing the markers can race the client's first read. */
        Extra(int board, int spoil) {
            this.board = board;
            this.spoil = spoil;
        }

        @Override
        void begin(String name, long mark) {
            super.begin(name, mark);
            ModUnderTest.staticCall(SIM, "forceBoardForTest", new Class<?>[]{int.class, String.class}, new Object[]{board, "014"});
            ModUnderTest.staticCall(SIM, "spoilRunsForTest", new Class<?>[]{int.class}, new Object[]{spoil});
            resetsBefore = (Integer) ModUnderTest.staticCall(SOLVER, "recoverySerial");
        }

        /**
         * The sim arms the forced board after the build, and the client solver can read the room in the tick between the
         * build and the arm's block updates (board 0 / 012, never read again): order-dependent, wbstall-1130. Cycle the
         * solver once the client has the arm, so it reads the board the room really shows.
         */
        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            Object cfg = ModUnderTest.config("com.killer560.hub.puzzlesolvers.WaterSolverConfig");
            ctx.runOnClient(mc -> {
                ModUnderTest.set(cfg, "setEnabled", false);
                ModUnderTest.staticCall(SOLVER, "forgetBoard"); // else the read board is "left unfinished" and put back
            });
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setEnabled", true));
            ctx.waitTicks(5);
        }

        int counted(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SOLVER, "getCountedClicks"));
        }

        boolean logged(String part) {
            for (String line : LogTap.since(mark)) {
                if (line.contains(part)) return true;
            }
            return false;
        }

        abstract String check(ClientGameTestContext ctx, int solvedAt, int resets);

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            int resets = (Integer) ModUnderTest.staticCall(SOLVER, "recoverySerial") - resetsBefore;
            ModUnderTest.staticCall(SIM, "clearForTest");
            List<String> lines = LogTap.since(mark);
            String want = "solution computed: board " + (board < 0 ? 0 : board) + " wool slots 014";
            boolean read = lines.stream().anyMatch(l -> l.contains(want));
            summary = want.substring(20) + (read ? " read" : " NOT read") + ", " + resets + " failed board(s) seen, solved "
                    + (solvedAt >= 0);
            if (!read) return "the solver never logged '" + want + "'";
            return check(ctx, solvedAt, resets);
        }

        @Override
        String summary() {
            return summary;
        }
    }
}
