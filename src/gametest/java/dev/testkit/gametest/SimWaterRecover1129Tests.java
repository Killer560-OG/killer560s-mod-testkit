package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.List;

/**
 * Water Board failed on Hypixel (killer560 2026-11-29, board 0, wool 013): a 1.85 s server stall fell between two timed
 * levers, the solver timed them on client ticks, so the last two went ~37 water ticks early and the board never finished.
 * Mod waterboard-fail-1129 times the levers on server ticks and puts a failed board back (levers clicked back, water
 * drained, solved again), up to two resets a visit for the auto. Played by {@link SimPuzzleSolveTests.Base} on the sim's
 * Water Board with wool 013 forced ({@code SimWaterPuzzle.forceBoardForTest}; all on the room's own board 0):
 * <ul>
 *   <li>93-solve-waterboard-stall1129: a 37-tick server stall ({@code PerTickServerClock.holdForTest}, the sim's water
 *       holds with it) right after the third counted click. Must solve with no reset, and the stall must have happened
 *       (the clock 30+ ticks behind the client 60 ticks later).</li>
 *   <li>93-solve-waterboard-recover1129: the first timed click of the first run is not counted (as an early one is not,
 *       {@code spoilRunsForTest(1)}): the solver must call the board failed, the auto reset it and the board solve.</li>
 *   <li>93-solve-waterboard-otherset1205: as recover on board 0, and the retry must use the other bundled set (live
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
            return new Extra(-1, 0) {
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
                    if (solvedAt < 0) return "board 0 / 013 not solved through a 37-tick stall";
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
            return new Extra(-1, 1) {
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

    /**
     * 93-solve-waterboard-stray1208 (mod wbfail-1208): the case plays the player (auto off) on board 0 / 013. It clicks
     * the first planned lever (counted), clicks it again at once (an extra click: not counted, the plan must ask for that
     * lever back first), clicks it back (counted, plan goes on), opens the water and then clicks nothing: the soonest timed
     * click goes overdue, and the solver must call the board lost and start the reset instead of sitting on "CLICK ME".
     */
    public static final class Stray extends SimPuzzleSolveTests.Base {
        public Stray() {
            super(spec("waterboard-stray1208", 90));
        }

        @Override
        SolveExtra extra() {
            return new Extra(-1, 0) {
                private static final String AUTO = "com.killer560.hub.autopuzzles.AutoWater";
                int step;
                int at;
                int base;
                int serial0;
                Object lever;
                Object water;
                String bad;
                boolean done;

                @Override
                boolean autoOff() {
                    return true;
                }

                @Override
                boolean failExpected() {
                    return true;
                }

                @Override
                boolean endsWhenSatisfied() {
                    return true;
                }

                @Override
                boolean satisfied() {
                    return done;
                }

                private Object next(ClientGameTestContext ctx) {
                    return ctx.computeOnClient(mc -> ModUnderTest.staticCall(SOLVER, "nextClick"));
                }

                private void goTo(ClientGameTestContext ctx, Object click) {
                    Object pos = ModUnderTest.call(click, "pos", new Class<?>[0], new Object[0]);
                    var p = (net.minecraft.core.BlockPos) pos;
                    SimPuzzleRoundTests.serverTeleport(ctx, p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
                }

                /** One click as the player makes it; false while the click gate holds it. */
                private boolean click(ClientGameTestContext ctx, Object click) {
                    Object pos = ModUnderTest.call(click, "pos", new Class<?>[0], new Object[0]);
                    return ctx.computeOnClient(mc -> Boolean.TRUE.equals(ModUnderTest.staticCall(AUTO, "leverClickForTest",
                            new Class<?>[]{net.minecraft.core.BlockPos.class}, new Object[]{pos})));
                }

                private void fail(String why) {
                    if (bad == null) bad = why;
                    done = true;
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (done) return;
                    switch (step) {
                        case 0 -> {
                            Object first = t >= 40 ? next(ctx) : null;
                            if (first == null) return;
                            lever = first;
                            serial0 = (Integer) ctx.computeOnClient(mc -> ModUnderTest.staticCall(SOLVER, "recoverySerial"));
                            goTo(ctx, first);
                            step = 1;
                            at = t;
                        }
                        case 1 -> {
                            if (t < at + 15) return;
                            int before = counted(ctx);
                            if (!click(ctx, lever)) return;
                            base = before;
                            step = 2;
                            at = t;
                        }
                        case 2 -> {
                            if (t < at + 6) return;
                            if (counted(ctx) != base + 1) fail("the planned first click was not counted (" + counted(ctx) + ")");
                            else if (click(ctx, lever)) {
                                step = 3;
                                at = t;
                            }
                        }
                        case 3 -> {
                            if (t < at + 6) return;
                            Object n = next(ctx);
                            Object pos = ModUnderTest.call(lever, "pos", new Class<?>[0], new Object[0]);
                            if (counted(ctx) != base + 1) fail("the extra click was counted as a planned one");
                            else if (!logged("off the plan")) fail("the solver never named the extra click");
                            else if (n == null || !pos.equals(ModUnderTest.call(n, "pos", new Class<?>[0], new Object[0]))
                                    || !Double.valueOf(0.0).equals(ModUnderTest.call(n, "time", new Class<?>[0], new Object[0]))) {
                                fail("the next step is not the lever to click back (" + n + ")");
                            } else if (click(ctx, lever)) {
                                step = 4;
                                at = t;
                            }
                        }
                        case 4 -> {
                            if (t < at + 6) return;
                            if (counted(ctx) != base + 2) fail("the click back was not counted (" + counted(ctx) + ")");
                            else if (Boolean.TRUE.equals(ModUnderTest.call(lever, "water", new Class<?>[0], new Object[0]))) {
                                step = 6;
                                at = t;
                            } else {
                                water = ctx.computeOnClient(mc -> {
                                    for (Object c : (java.util.List<?>) ModUnderTest.staticCall(SOLVER, "upcomingClicks")) {
                                        if (Boolean.TRUE.equals(ModUnderTest.call(c, "water", new Class<?>[0], new Object[0]))) return c;
                                    }
                                    return null;
                                });
                                if (water == null) fail("no water lever left to open");
                                else {
                                    goTo(ctx, water);
                                    step = 5;
                                    at = t;
                                }
                            }
                        }
                        case 5 -> {
                            if (t < at + 15 || !click(ctx, water)) return;
                            step = 6;
                            at = t;
                        }
                        case 6 -> {
                            int serial = (Integer) ctx.computeOnClient(mc -> ModUnderTest.staticCall(SOLVER, "recoverySerial"));
                            if (serial > serial0) {
                                if (!logged("lever was") || !logged("late")) fail("the reset did not name the late click");
                                done = true;
                            } else if (t > at + 700) {
                                fail("no timed click was called late in 700 ticks: the board sat on its old plan");
                            }
                        }
                        default -> { }
                    }
                }

                @Override
                String check(ClientGameTestContext ctx, int solvedAt, int resets) {
                    return bad;
                }
            };
        }
    }

    /** Forces board 0 / 013 and spoils the first {@code spoil} runs; {@link #check} judges with the resets seen. */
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
            ModUnderTest.staticCall(SIM, "forceBoardForTest", new Class<?>[]{int.class, String.class}, new Object[]{board, "013"});
            ModUnderTest.staticCall(SIM, "spoilRunsForTest", new Class<?>[]{int.class}, new Object[]{spoil});
            resetsBefore = (Integer) ModUnderTest.staticCall(SOLVER, "recoverySerial");
            noReplan(true);
        }

        /** These cases test the reset itself: a mod with the live replan (waterreplan-1209) is told to reset as before. */
        static void noReplan(boolean on) {
            try {
                ModUnderTest.staticCall(SOLVER, "noReplanForTest", new Class<?>[]{boolean.class}, new Object[]{on});
            } catch (AssertionError e) {
                // a jar from before the replan resets anyway
            }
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
            noReplan(false);
            List<String> lines = LogTap.since(mark);
            String want = "solution computed: board " + (board < 0 ? 0 : board) + " wool slots 013";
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
    /**
     * Plays the player (auto off) on board 0 / 013 for the recovery cases of waterfix-1209. {@link #step} runs one lever at
     * a time: walk to it, wait 15 ticks, click, wait 6; subclasses say what to do with the board each time it is idle.
     */
    private abstract static class Play extends Extra {
        private static final String AUTO = "com.killer560.hub.autopuzzles.AutoWater";
        int at = -100;
        int stage;
        int serial0 = -1;
        String bad;
        boolean done;
        Object target;

        Play() {
            super(-1, 0);
        }

        @Override
        boolean autoOff() {
            return true;
        }

        @Override
        boolean failExpected() {
            return true;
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
        String check(ClientGameTestContext ctx, int solvedAt, int resets) {
            return bad;
        }

        void fail(String why) {
            if (bad == null) bad = why;
            done = true;
        }

        Object next(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> ModUnderTest.staticCall(SOLVER, "nextClick"));
        }

        int serial(ClientGameTestContext ctx) {
            return (Integer) ctx.computeOnClient(mc -> ModUnderTest.staticCall(SOLVER, "recoverySerial"));
        }

        /** The mod's centre-screen popup, if it is a Water Board one. */
        boolean centreWater(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> {
                String o = (String) ModUnderTest.staticCall("com.killer560.hub.notify.ModOverlayMessage", "current");
                return o != null && o.contains("[Water]");
            });
        }

        /** What stands over the named lever now; a jar from before labelForTest only has the time-only labelFor. */
        String lever(ClientGameTestContext ctx, String name) {
            return ctx.computeOnClient(mc -> {
                try {
                    Class<?> type = Class.forName("com.killer560.hub.puzzlesolvers.WaterBoards$LeverBlock");
                    Object lever = java.util.Arrays.stream(type.getEnumConstants()).filter(e -> ((Enum<?>) e).name().equals(name))
                            .findFirst().orElseThrow();
                    try {
                        return (String) ModUnderTest.staticCall(SOLVER, "labelForTest", new Class<?>[]{type}, new Object[]{lever});
                    } catch (AssertionError old) {
                        return (String) ModUnderTest.staticCall(SOLVER, "labelFor", new Class<?>[]{int.class}, new Object[]{0});
                    }
                } catch (ClassNotFoundException e) {
                    throw new AssertionError(e);
                }
            });
        }

        @SuppressWarnings("unchecked")
        List<net.minecraft.core.BlockPos> planned(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> {
                List<net.minecraft.core.BlockPos> out = new java.util.ArrayList<>();
                for (Object c : (List<?>) ModUnderTest.staticCall(SOLVER, "upcomingClicks")) {
                    out.add((net.minecraft.core.BlockPos) ModUnderTest.call(c, "pos", new Class<?>[0], new Object[0]));
                }
                return out;
            });
        }

        @SuppressWarnings("unchecked")
        List<net.minecraft.core.BlockPos> levers(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> (List<net.minecraft.core.BlockPos>) ModUnderTest.staticCall(SOLVER, "leverPositionsForTest"));
        }

        boolean resetting(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> Boolean.TRUE.equals(ModUnderTest.staticCall(SOLVER, "resetting")));
        }

        /** Walk to {@code pos}, wait, click it; true on the tick the click went out. */
        boolean step(ClientGameTestContext ctx, int t, net.minecraft.core.BlockPos pos) {
            if (stage == 0) {
                SimPuzzleRoundTests.serverTeleport(ctx, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
                at = t;
                stage = 1;
            } else if (stage == 1 && t >= at + 15) {
                boolean ok = ctx.computeOnClient(mc -> Boolean.TRUE.equals(ModUnderTest.staticCall(AUTO, "leverClickForTest",
                        new Class<?>[]{net.minecraft.core.BlockPos.class}, new Object[]{pos})));
                if (ok) {
                    at = t;
                    stage = 2;
                    return true;
                }
            } else if (stage == 2 && t >= at + 6) {
                stage = 0;
            }
            return false;
        }

        boolean idle() {
            return stage == 0 || stage == 2;
        }
    }

    /**
     * 93-solve-waterboard-recoverhelp1209 (mod waterfix-1209): the player opens the water and then sits on the next timed
     * lever until the board is called failed. What he is told must be right: the water lever first, the highlights numbered
     * in click order, a one-line status, no "highlighted levers" wording; a lever of his own clicked meanwhile joins the
     * list at once; the line says to wait once all are back, and the board solves again.
     */
    public static final class RecoverHelp extends SimPuzzleSolveTests.Base {
        public RecoverHelp() {
            super(spec("waterboard-recoverhelp1209", 160));
        }

        @Override
        SolveExtra extra() {
            return new Play() {
                int phase;
                int extraLeverClicks;
                int listBefore;
                boolean sawDrain;
                int waitSince;

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (done) return;
                    if (serial0 < 0) {
                        if (t >= 40 && next(ctx) != null) serial0 = serial(ctx);
                        return;
                    }
                    if (phase == 0) {
                        if (serial(ctx) > serial0) {
                            phase = 1;
                            return;
                        }
                        Object n = next(ctx);
                        if (!idle()) {
                            step(ctx, t, target());
                            return;
                        }
                        if (n != null && Double.valueOf(0.0).equals(ModUnderTest.call(n, "time", new Class<?>[0], new Object[0]))) {
                            target = n;
                            step(ctx, t, target());
                        } else if (t > at + 900) {
                            fail("the board was never called failed while the player sat on a timed lever");
                        }
                        return;
                    }
                    if (phase == 1) {
                        List<net.minecraft.core.BlockPos> list = planned(ctx);
                        Object n = next(ctx);
                        if (!resetting(ctx)) {
                            if (t > at + 900) fail("the solver did not start putting the board back");
                            return;
                        }
                        if (n == null || !Boolean.TRUE.equals(ModUnderTest.call(n, "water", new Class<?>[0], new Object[0]))) {
                            fail("the first lever to click back is not the water lever (" + n + "): the water keeps flowing meanwhile");
                        } else if (centreWater(ctx)) {
                            fail("the reset is written in the middle of the screen");
                        } else if (!logged("Board failed") || logged("highlighted levers")) {
                            fail("the failure line is missing its click list or still says 'highlighted levers'");
                        } else if (!String.valueOf(lever(ctx, "WATER")).contains("CLICK ME")) {
                            fail("the water lever is not marked to click first (" + lever(ctx, "WATER") + ")");
                        } else {
                            listBefore = list.size();
                            phase = 2;
                            stage = 0;
                            target = null;
                        }
                        return;
                    }
                    if (phase == 2) {
                        // a lever of his own that the reset does not list: it must join the list at once
                        if (!idle()) {
                            step(ctx, t, (net.minecraft.core.BlockPos) target);
                            return;
                        }
                        if (extraLeverClicks == 0) {
                            List<net.minecraft.core.BlockPos> list = planned(ctx);
                            for (net.minecraft.core.BlockPos p : levers(ctx)) {
                                if (!list.contains(p)) {
                                    target = p;
                                    break;
                                }
                            }
                            if (target == null) {
                                fail("every lever is already in the reset list, no lever left to click wrongly");
                                return;
                            }
                            extraLeverClicks = 1;
                            step(ctx, t, (net.minecraft.core.BlockPos) target);
                            return;
                        }
                        if (t < at + 8) return;
                        List<net.minecraft.core.BlockPos> list = planned(ctx);
                        if (!list.contains((net.minecraft.core.BlockPos) target)) {
                            fail("the lever he clicked by himself is not in the list");
                        } else {
                            phase = 3;
                            stage = 0;
                        }
                        return;
                    }
                    if (phase == 3) {
                        if (!idle()) {
                            step(ctx, t, (net.minecraft.core.BlockPos) target);
                            return;
                        }
                        Object n = next(ctx);
                        if (n != null) {
                            target = ModUnderTest.call(n, "pos", new Class<?>[0], new Object[0]);
                            step(ctx, t, (net.minecraft.core.BlockPos) target);
                            return;
                        }
                        if (logged("Levers are back - wait for the water to drain")) {
                            sawDrain = true;
                            phase = 4;
                            waitSince = t;
                        } else if (t > at + 200) {
                            fail("every lever is back but no chat line says to wait");
                        }
                        return;
                    }
                    if (phase == 4) {
                        if (logged("Board reset - ")) {
                            if (!logged("Levers are back - wait for the water to drain")) fail("no chat line told him to wait for the drain");
                            done = true;
                        } else if (t > waitSince + 700) {
                            fail("the board never solved again after the drain");
                        }
                    }
                }

                private String label(ClientGameTestContext ctx) {
                    return ctx.computeOnClient(mc -> {
                        Object w = ModUnderTest.enumValue("com.killer560.hub.puzzlesolvers.WaterBoards$LeverBlock", "WATER");
                        return (String) ModUnderTest.staticCall(SOLVER, "resetLabelForTest", new Class<?>[]{w.getClass()}, new Object[]{w});
                    });
                }

                private net.minecraft.core.BlockPos target() {
                    return (net.minecraft.core.BlockPos) ModUnderTest.call(target, "pos", new Class<?>[0], new Object[0]);
                }
            };
        }
    }

    /**
     * 93-solve-waterboard-unplanned1209 (mod waterfix-1209): before the water, the player clicks a lever this board never
     * uses. The solver must ask for that lever back first (status line, next click, nothing counted) and not start a reset.
     */
    public static final class Unplanned extends SimPuzzleSolveTests.Base {
        public Unplanned() {
            super(spec("waterboard-unplanned1209", 60));
        }

        @Override
        SolveExtra extra() {
            return new Play() {
                int phase;
                int base;
                net.minecraft.core.BlockPos lever;

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (done) return;
                    if (serial0 < 0) {
                        if (t >= 40 && next(ctx) != null) {
                            serial0 = serial(ctx);
                            List<net.minecraft.core.BlockPos> list = planned(ctx);
                            for (net.minecraft.core.BlockPos p : levers(ctx)) {
                                if (!list.contains(p)) {
                                    lever = p;
                                    break;
                                }
                            }
                            if (lever == null) fail("every lever is planned on this board, none to click wrongly");
                            base = counted(ctx);
                        }
                        return;
                    }
                    if (phase == 0) {
                        if (step(ctx, t, lever)) phase = 1;
                        return;
                    }
                    if (phase == 1) {
                        if (!idle()) {
                            step(ctx, t, lever);
                            return;
                        }
                        if (t < at + 8) return;
                        Object n = next(ctx);
                        if (counted(ctx) != base) fail("the click on an unused lever was counted as a planned click");
                        else if (n == null || !lever.equals(ModUnderTest.call(n, "pos", new Class<?>[0], new Object[0]))) fail("the next step is not that lever back (" + n + ")");
                        else if (centreWater(ctx)) fail("the off-plan warning is drawn in the middle of the screen");
                        else if (!logged("not part of this board")) fail("the solver never named the unused lever");
                        else {
                            phase = 2;
                            stage = 0;
                        }
                        return;
                    }
                    if (phase == 2) {
                        if (step(ctx, t, lever)) phase = 3;
                        return;
                    }
                    if (phase == 3) {
                        if (!idle()) {
                            step(ctx, t, lever);
                            return;
                        }
                        if (t < at + 8) return;
                        Object n = next(ctx);
                        if (serial(ctx) != serial0) fail("the stray click started a board reset");
                        else if (n != null && lever.equals(ModUnderTest.call(n, "pos", new Class<?>[0], new Object[0]))) fail("the lever is still asked for after it was put back");
                        else done = true;
                    }
                }
            };
        }
    }

    /**
     * 93-solve-waterboard-labels1213: before anything is clicked the water lever is never marked ready while another lever
     * is due first, one tracer is drawn with Crosshair Tracer off and on, on board 0 / 013, whose water and four other levers all start at 0 s.
     */
    public static final class Labels extends SimPuzzleSolveTests.Base {
        public Labels() {
            super(spec("waterboard-labels1213", 60));
        }

        @Override
        SolveExtra extra() {
            return new Play() {
                int phase;

                @Override
                void begin(String name, long mark) {
                    super.begin(name, mark);
                    ModUnderTest.staticCall("com.killer560.hub.roomsim.puzzles.SimWaterPuzzle", "forceBoardForTest",
                            new Class<?>[]{int.class, String.class}, new Object[]{0, "013"});
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    ModUnderTest.staticCall("com.killer560.hub.roomsim.puzzles.SimWaterPuzzle", "clearForTest");
                    if (!logged("solution computed: board 0 wool slots 013")) return "board 0 / 013 was never read";
                    return bad != null ? bad : done ? null : "the labels were never checked";
                }

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    Object cfg = ModUnderTest.config("com.killer560.hub.puzzlesolvers.WaterSolverConfig");
                    ctx.runOnClient(mc -> {
                        ModUnderTest.set(cfg, "setEnabled", false);
                        ModUnderTest.staticCall(SOLVER, "forgetBoard");
                    });
                    ctx.waitTicks(3);
                    ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setEnabled", true));
                    ctx.waitTicks(5);
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (done || t < 60 || next(ctx) == null) return;
                    Object cfg = ModUnderTest.config("com.killer560.hub.puzzlesolvers.WaterSolverConfig");
                    if (phase == 0) {
                        if (planned(ctx).size() < 2) fail("fewer than two clicks planned, the water gate is not tested");
                        String water = lever(ctx, "WATER");
                        if (water != null && water.contains("CLICK ME")) {
                            fail("the water lever reads ready before the others are clicked");
                            return;
                        }
                        if (tracers(ctx) != 1) fail(tracers(ctx) + " tracer lines with Crosshair Tracer off");
                        ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setCrosshairTracer", true));
                        phase = t;
                    } else if (t >= phase + 10) {
                        int drawn = tracers(ctx);
                        ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setCrosshairTracer", false));
                        if (drawn != 1) fail(drawn + " tracer lines with Crosshair Tracer on");
                        done = true;
                    }
                }

                int tracers(ClientGameTestContext ctx) {
                    return (Integer) ctx.computeOnClient(mc -> ModUnderTest.staticCall(SOLVER, "tracersForTest"));
                }
            };
        }
    }

    /**
     * 93-solve-waterboard-stuck1213: a new plan has run out, the solver's model says every outlet got water, and the wool
     * is still up (his run of 12-13). The solver must call the board failed, not sit there as if solved.
     */
    public static final class Stuck extends SimPuzzleSolveTests.Base {
        public Stuck() {
            super(spec("waterboard-stuck1213", 60));
        }

        @Override
        SolveExtra extra() {
            return new Play() {
                long at = -1;

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (done || t < 60) return;
                    if (at < 0) {
                        if (next(ctx) == null) return;
                        serial0 = serial(ctx);
                        ctx.runOnClient(mc -> {
                            try {
                                Class<?> solver = Class.forName(SOLVER);
                                long now = (Long) ModUnderTest.staticCall(SOLVER, "getTickCounter");
                                field(solver, "replanned").set(null, true);
                                field(solver, "openedWaterTick").set(null, now - 400);
                                field(solver, "lastClickTick").set(null, now - 200);
                                ((java.util.Map<?, ?>) field(solver, "solutions").get(null)).clear();
                                field(solver, "remainingCache").set(null, null);
                                Object live = field(solver, "live").get(null);
                                String slots = (String) field(solver, "boardSlots").get(null);
                                int mask = 0;
                                for (char ch : slots.toCharArray()) mask |= 1 << (ch - '0');
                                field(live.getClass(), "reached").set(live, mask);
                            } catch (ReflectiveOperationException e) {
                                throw new AssertionError(e);
                            }
                        });
                        at = t;
                        return;
                    }
                    if (serial(ctx) > serial0) done = true;
                    else if (t > at + 100) fail("the plan ran out with the wool still up and the solver did nothing");
                }

                private java.lang.reflect.Field field(Class<?> type, String name) throws NoSuchFieldException {
                    java.lang.reflect.Field f = type.getDeclaredField(name);
                    f.setAccessible(true);
                    return f;
                }
            };
        }
    }
}
