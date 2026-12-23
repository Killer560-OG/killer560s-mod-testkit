package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * Water Board re-solving. The solver never puts a board back: after any mistake it solves the board again from where the
 * doors, levers and water stand. The sim judges by its real water (a door flips each time water enters its outlet).
 * <ul>
 *   <li>93-solve-waterboard-model1209a/b/c: Auto Water Board on wool 023 / 124 / 013; the solver's water model is checked
 *       every 20 ticks against the real water and must match.</li>
 *   <li>replanearly1209 (a lever 4 s early), replanlate1209 (first timed click 2 s late), replantwice1209 (a lever
 *       clicked twice), replanhislog1209 (water lever clicked again, then a lever 1.5 s late), replanauto1209 (Auto Water
 *       Board held 2 s).</li>
 *   <li>resolvelate1214: every timed click 0.5 s late, for the whole board. resolvemany1214: a wrong lever, an extra
 *       click and every click late. resolvespoil1214: the first water run moves no door (the server disagreeing with the
 *       model). resolveprewater1214: two wrong levers before the water. resolveboard1/2/3-1214: the other three board
 *       markers (their bundled clicks do not fit the sim's geometry, so the solver has to solve them itself), one click
 *       2 s late.</li>
 *   <li>nochatlate1222 (first timed click 0.6 s late) and nochatmiss1222 (first timed click not clicked for 2 s): the
 *       board is solved again for the late lever and nothing of the removed "Off the plan" chat family is in the chat
 *       window (water-offplan-line-1222; the jar before wrote "[Water Solver] Off the plan - ...").</li>
 *   <li>lag1222: every click on time over a connection of 300 ms, where a gate moves 6 ticks after its click in the player's
 *       view: the board must not be solved again for "the water went another way than planned" (the check of the water model
 *       started before the gate had moved, on a server that ran slow too).</li>
 *   <li>oneflow...1222 (water-oneflow-replan-1222): after a mistake the new clicks are a whole solution, made while the
 *       water runs. oneflowmany1222 (a wrong lever, an extra click and every click late: three missed times, after which
 *       the jar before gave one click per settle), oneflowlate1222 (one click 0.6 s late), oneflowtwice1222 (a lever
 *       clicked twice), oneflowduring1222 (a second wrong lever while the new clicks are worked out), onefloweach1222
 *       (each of the six levers clicked wrongly, one after the other). Each must show no "waiting for the water to
 *       settle" and no "next step" plan, only whole plans, every click of a plan for running water with its time, and
 *       new clicks within 3 s of the mistake.</li>
 *   <li>reaction...1222 (water-reaction-slider-1222): the first click of new clicks for running water is never sooner after
 *       they appear than Replan Reaction Time, and the board is solved when they are clicked at their times. reactionone1222
 *       (1 s, each of the six levers clicked wrongly), reactionmax1222 (3 s, a lever clicked twice), reactionzero1222 (0 s,
 *       as reactionone), reactionauto1222 (Auto Water Board with the setting at 3 s: it keeps its own 0.75 s).</li>
 * </ul>
 * Every case must end with all five doors open and still open 10 s later, with no reset. The player is played by
 * teleporting to each lever and clicking when the solver shows it due.
 */
public final class SimWaterReplan1209Tests {

    private SimWaterReplan1209Tests() {
    }

    private static final String SOLVER = "com.killer560.hub.puzzlesolvers.WaterSolverFeature";
    private static final String SIM = "com.killer560.hub.roomsim.puzzles.SimWaterPuzzle";
    private static final String AUTO = "com.killer560.hub.autopuzzles.AutoWater";

    private static SimPuzzleSolveTests.Spec spec(String slug, int seconds) {
        return new SimPuzzleSolveTests.Spec(slug, "Water Board", "setAutoWaterEnabled", "isAutoWaterEnabled",
                "WaterSolverConfig", "SimWaterPuzzle", 0, false, seconds, SimPuzzleSolveTests.Approach.NONE,
                "WaterSolverFeature.nextClick", "WaterSolverFeature.getCountedClicks",
                "WaterSolverFeature.getOpenedWaterTick", "WaterSolverFeature.planSerial");
    }

    /** What a case does to the board: nothing (the model cases), or one mistake of the player's. */
    enum Mistake { NONE, EARLY, LATE, TWICE, HISLOG, AUTOLATE, LATEALL, MANY, SPOIL, PREWATER, LATECLICK, DURING, EACH, LAG }

    private static final int LAG_MS = 300;

    private static final String TIDY = "com.killer560.hub.chattidy.ChatTidy";

    /** Resets counted by a jar that still has them; 0 on one that has none. */
    private static int resets() {
        try {
            return (Integer) Class.forName(SOLVER).getMethod("recoverySerial").invoke(null);
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }

    private static final class Live extends SolveExtra {
        private final String slots;
        private final Mistake mistake;
        private final int board;
        private final int lateBy;
        private int solvedT = -1;
        private int resets0;
        private int plans0;
        private int[] model;
        private String summary = "not evaluated";
        // the player
        private BlockPos at;
        private int arrived;
        private int openedAt = -1;
        private int injectStage;
        private int injectAt;
        private int holdUntil = -1;
        private boolean holdArmed;
        private int plansSeen;
        private int plansAtHold;
        private BlockPos lastClicked;
        private int lastClickT = -100;
        private int timedClicks;
        private int chestT = -1;
        private int lastT;
        /** LAG: the gates open before the last click and its tick until one moves, and the most ticks any took. */
        private int gatesBefore;
        private int gateClickT = -1;
        private int slowestGate = -1;
        /** The case also reads the chat window: no line of the removed "Off the plan" family may be in it. */
        private final boolean noChat;
        private final java.util.Set<String> offPlanChat = new java.util.LinkedHashSet<>();
        /** The case also wants every new plan whole and made while the water runs (water-oneflow-replan-1222). */
        private final boolean oneFlow;
        /** Tick of a mistake no new plan has answered yet, the longest any took to be answered, and plans with an untimed click. */
        private int mistakeT = -1;
        private int worstAnswer = -1;
        private final List<String> untimed = new java.util.ArrayList<>();
        /** Replan Reaction Time in ticks, -1 to leave it; what it was before; and the least ticks from new clicks for running water being seen to the first of them. */
        private final int reaction;
        private int reactionBefore = -1;
        private long soonest = Long.MAX_VALUE;
        /** The ticks the solver itself leaves before the first new click while Auto Water Board is on, read as each new plan shows; -1 before one did. */
        private int autoWait = -1;

        Live(int board, String slots, Mistake mistake, boolean noChat, boolean oneFlow, int reaction) {
            this.reaction = reaction;
            this.board = board;
            this.slots = slots;
            this.mistake = mistake;
            this.noChat = noChat;
            this.oneFlow = oneFlow;
            this.lateBy = mistake == Mistake.LATEALL || mistake == Mistake.MANY ? 10 : 0;
            this.holdArmed = mistake == Mistake.LATE;
        }

        @Override
        void begin(String name, long mark) {
            super.begin(name, mark);
            ModUnderTest.staticCall(SIM, "forceBoardForTest", new Class<?>[]{int.class, String.class}, new Object[]{board, slots});
            if (mistake == Mistake.SPOIL) ModUnderTest.staticCall(SIM, "spoilRunsForTest", new Class<?>[]{int.class}, new Object[]{1});
            if (reaction >= 0) reactionBefore = setReaction(reaction);
            resets0 = resets();
            plans0 = (Integer) ModUnderTest.staticCall(SOLVER, "planSerial");
            plansSeen = plans0;
        }

        /** Sets Replan Reaction Time and gives what it was; -1 on a jar without it, whose new clicks are then judged by the same times. */
        private static int setReaction(int ticks) {
            Object cfg = ModUnderTest.config("com.killer560.hub.puzzlesolvers.WaterSolverConfig");
            try {
                int before = (Integer) cfg.getClass().getMethod("getReplanReactionTicks").invoke(cfg);
                ModUnderTest.set(cfg, "setReplanReactionTicks", ticks);
                return before;
            } catch (ReflectiveOperationException e) {
                return -1;
            }
        }

        /** As the recovery cases: cycle the solver once the client has the forced board, so it reads what the room shows. */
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
            if (mistake == Mistake.LAG) ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(LAG_MS));
            // The chat window keeps 100 lines: emptied, so every line read from it was written during this board.
            if (noChat) ctx.runOnClient(mc -> dev.testkit.compat.McCompat.chat(mc).clearMessages(false));
        }

        /** Notes every chat-window line of the removed family: "Off the plan - ...", with either of its two endings. */
        @SuppressWarnings("unchecked")
        private void scanChat(ClientGameTestContext ctx) {
            List<String> lines = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(TIDY, "testChatLines",
                    new Class<?>[]{int.class}, new Object[]{100}));
            for (String l : lines) {
                String s = l.toLowerCase(java.util.Locale.ROOT);
                if (s.contains("off the plan") || s.contains("let the water settle") || s.contains("clicks shown are new")) offPlanChat.add(l);
            }
        }

        @Override
        boolean satisfied() {
            return solvedT >= 0 && lastT >= solvedT + 200 && (!autoOff() || chestT >= 0);
        }

        @Override
        boolean autoOff() {
            return mistake != Mistake.NONE && mistake != Mistake.AUTOLATE;
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            lastT = t;
            if (noChat && t % 10 == 0) scanChat(ctx);
            int[] m = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(SOLVER, "modelCheckForTest"));
            if (m != null) model = m;
            if (gateClickT >= 0 && openGates(ctx) != gatesBefore) {
                slowestGate = Math.max(slowestGate, t - gateClickT);
                gateClickT = -1;
            }
            int plans = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SOLVER, "planSerial"));
            long opened = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(SOLVER, "getOpenedWaterTick"));
            if (plans > plansSeen) {
                if (mistake == Mistake.HISLOG && plansSeen == plans0 && injectStage >= 2) holdArmed = true;
                plansSeen = plans;
                if (oneFlow || reaction >= 0) newPlan(ctx, t, opened);
            }
            if (opened != -1 && openedAt < 0) openedAt = t;
            if (solvedAt >= 0) {
                if (solvedT < 0) solvedT = t;
                if (autoOff() && chestT < 0) { // stand on Auto Water's chest spot, so Secret Aura can take the reward
                    BlockPos chest = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(SIM, "rewardChestPos"));
                    if (chest != null) SimPuzzleRoundTests.serverTeleport(ctx, chest.getX() + 0.5, chest.getY() + 2, chest.getZ() + 0.5);
                    chestT = t;
                }
                return;
            }
            if (mistake == Mistake.AUTOLATE) {
                autoLate(ctx, t);
            } else if (autoOff()) {
                play(ctx, t, opened);
            }
        }

        /** New clicks are up: how long the mistake waited for them, and whether each click of a plan for running water has its time. */
        @SuppressWarnings("unchecked")
        private void newPlan(ClientGameTestContext ctx, int t, long opened) {
            if (mistakeT >= 0) worstAnswer = Math.max(worstAnswer, t - mistakeT);
            mistakeT = -1;
            if (opened == -1) return; // clicks for water at rest start at a click of his own
            if (mistake == Mistake.AUTOLATE) autoWait = Math.max(autoWait, ctx.computeOnClient(mc ->
                    (Integer) ModUnderTest.staticCall(SOLVER, "reaction", new Class<?>[0], new Object[0])));
            List<Object> clicks = ctx.computeOnClient(mc -> (List<Object>) ModUnderTest.staticCall(SOLVER, "upcomingClicks"));
            if (!clicks.isEmpty()) {
                double first = (Double) ModUnderTest.call(clicks.get(0), "time", new Class<?>[0], new Object[0]);
                long tick = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(SOLVER, "getTickCounter"));
                soonest = Math.min(soonest, opened + Math.round(first * 20) - tick);
            }
            StringBuilder times = new StringBuilder();
            boolean bad = false; // none listed: a click of his own has them worked out again already
            for (Object c : clicks) {
                double time = (Double) ModUnderTest.call(c, "time", new Class<?>[0], new Object[0]);
                times.append(times.length() == 0 ? "" : " ").append(time);
                bad |= time <= 0.0;
            }
            if (bad) untimed.add("plan " + (plansSeen - plans0) + " at tick " + t + ": [" + times + "]");
        }

        /**
         * Keeps Auto Water Board from its first timed click: switched off for 110 ticks, or with a reaction time set held by
         * his open inventory for 80, because the new clicks are his own to make (and wait for him) while it is off.
         */
        private void autoLate(ClientGameTestContext ctx, int t) {
            Object cfg = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
            if (injectStage == 0 && openedAt >= 0 && t >= openedAt + 5) {
                if (reaction >= 0) ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc, new InventoryScreen(mc.player)));
                else ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setAutoWaterEnabled", false));
                injectStage = 1;
                injectAt = t;
            } else if (injectStage == 1 && t >= injectAt + (reaction >= 0 ? 80 : 110)) {
                if (reaction >= 0) ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc, null));
                else ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setAutoWaterEnabled", true));
                injectStage = 2;
            }
        }

        private void play(ClientGameTestContext ctx, int t, long opened) {
            if (injected(ctx, t)) return;
            Object next = ctx.computeOnClient(mc -> ModUnderTest.staticCall(SOLVER, "nextClick"));
            if (next == null) return;
            BlockPos pos = (BlockPos) ModUnderTest.call(next, "pos", new Class<?>[0], new Object[0]);
            double time = (Double) ModUnderTest.call(next, "time", new Class<?>[0], new Object[0]);
            boolean water = Boolean.TRUE.equals(ModUnderTest.call(next, "water", new Class<?>[0], new Object[0]));
            if (!goTo(ctx, t, pos)) return;
            long tick = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(SOLVER, "getTickCounter"));
            long late = time <= 0.0 ? 0 : mistake == Mistake.LATECLICK && timedClicks == 0 ? 12 : lateBy;
            boolean due = water ? opened == -1 || tick >= opened + Math.round(time * 20) + late
                    : time == 0.0 || opened != -1 && tick >= opened + Math.round(time * 20) + late;
            if (!due || t < lastClickT + 3) return;
            if (holdArmed && opened != -1 && time > 0.0) {
                holdArmed = false;
                holdUntil = t + (mistake == Mistake.LATE ? 40 : 32);
                plansAtHold = plansSeen;
            }
            if (holdUntil >= 0 && t < holdUntil && plansSeen == plansAtHold) return; // a new plan ends the hold
            if (click(ctx, t, pos) && opened != -1 && time > 0.0) {
                timedClicks++;
                if (late > 8) mistakeT = t; // later than any plan's margin: new clicks have to follow
            }
        }

        /** The case's own mistake; true while it is busy with it. */
        private boolean injected(ClientGameTestContext ctx, int t) {
            int before = lastClickT;
            boolean busy = inject(ctx, t);
            if (lastClickT != before) mistakeT = t;
            return busy;
        }

        @SuppressWarnings("unchecked")
        private boolean inject(ClientGameTestContext ctx, int t) {
            List<BlockPos> levers = ctx.computeOnClient(mc -> (List<BlockPos>) ModUnderTest.staticCall(SOLVER, "leverPositionsForTest"));
            switch (mistake) {
                case EARLY -> {
                    if (injectStage == 0 && openedAt >= 0 && t >= openedAt + 10) {
                        if (goTo(ctx, t, levers.get(3)) && click(ctx, t, levers.get(3))) injectStage = 1;
                        return injectStage == 0;
                    }
                }
                case TWICE -> {
                    if (injectStage == 0 && timedClicks == 1 && lastClicked != null && t >= lastClickT + 8) {
                        if (goTo(ctx, t, lastClicked) && click(ctx, t, lastClicked)) injectStage = 1;
                        return injectStage == 0;
                    }
                }
                case HISLOG -> {
                    if (injectStage == 0 && openedAt >= 0 && t >= openedAt + 15) {
                        if (goTo(ctx, t, levers.get(6)) && click(ctx, t, levers.get(6))) injectStage = 2;
                        return injectStage == 0;
                    }
                }
                case MANY -> {
                    if (injectStage == 0 && openedAt >= 0 && t >= openedAt + 10) {
                        if (goTo(ctx, t, levers.get(3)) && click(ctx, t, levers.get(3))) {
                            injectStage = 1;
                            injectAt = t;
                        }
                        return injectStage == 0;
                    }
                    if (injectStage == 1 && t >= injectAt + 120 && lastClicked != null) {
                        if (goTo(ctx, t, lastClicked) && click(ctx, t, lastClicked)) injectStage = 2;
                        return injectStage == 1;
                    }
                }
                case PREWATER -> {
                    if (injectStage < 2 && openedAt < 0 && t >= 20) {
                        BlockPos wrong = levers.get(injectStage == 0 ? 5 : 0);
                        if (goTo(ctx, t, wrong) && t >= lastClickT + 3 && click(ctx, t, wrong)) injectStage++;
                        return true;
                    }
                }
                case DURING -> {
                    // A wrong lever, then another 8 ticks on: the second lands while the new clicks are worked out.
                    if (injectStage < 2 && openedAt >= 0 && t >= (injectStage == 0 ? openedAt + 10 : injectAt + 8)) {
                        BlockPos wrong = levers.get(injectStage == 0 ? 3 : 0);
                        if (goTo(ctx, t, wrong) && click(ctx, t, wrong)) {
                            injectStage++;
                            injectAt = t;
                        }
                        return true;
                    }
                }
                case EACH -> {
                    // Each of the six levers in turn, 3 s apart, his own clicks going on in between.
                    if (injectStage < 6 && openedAt >= 0 && t >= (injectStage == 0 ? openedAt + 10 : injectAt + 60)) {
                        BlockPos wrong = levers.get(injectStage);
                        if (goTo(ctx, t, wrong) && t >= lastClickT + 3 && click(ctx, t, wrong)) {
                            injectStage++;
                            injectAt = t;
                        }
                        return true;
                    }
                }
                default -> { }
            }
            return false;
        }

        /** Stands at {@code pos}; true once he has stood there a few ticks. */
        private boolean goTo(ClientGameTestContext ctx, int t, BlockPos pos) {
            if (!pos.equals(at)) {
                SimPuzzleRoundTests.serverTeleport(ctx, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
                at = pos;
                arrived = t;
                return false;
            }
            return t >= arrived + 3;
        }

        /** The solver's own read of which levers' gates are open. */
        private static int openGates(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> {
                try {
                    var live = Class.forName(SOLVER).getDeclaredField("live");
                    live.setAccessible(true);
                    Object board = live.get(null);
                    return board == null ? 0 : (Integer) ModUnderTest.call(board, "gateMask", new Class<?>[0], new Object[0]);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("no live board on the solver", e);
                }
            });
        }

        private boolean click(ClientGameTestContext ctx, int t, BlockPos pos) {
            int gates = mistake == Mistake.LAG ? openGates(ctx) : 0;
            boolean ok = ctx.computeOnClient(mc -> Boolean.TRUE.equals(ModUnderTest.staticCall(AUTO, "leverClickForTest",
                    new Class<?>[]{BlockPos.class}, new Object[]{pos})));
            if (ok) {
                if (mistake == Mistake.LAG) {
                    gatesBefore = gates;
                    gateClickT = t;
                }
                lastClicked = pos;
                lastClickT = t;
            }
            return ok;
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            int resets = resets() - resets0;
            int plans = (Integer) ModUnderTest.staticCall(SOLVER, "planSerial") - plans0;
            String plan = (String) ModUnderTest.staticCall(SOLVER, "lastPlanForTest");
            String doors = ctx.computeOnClient(SimPuzzleSolveTests::waterLayers);
            long resetLines = LogTap.since(mark).stream().filter(l -> l.contains("[WaterSolver]")
                    && (l.contains("resetting the board") || l.contains("Board failed"))).count();
            ModUnderTest.staticCall(SIM, "clearForTest");
            if (reactionBefore >= 0) setReaction(reactionBefore);
            String checks = model == null ? "no model checks" : "model checked " + model[0] + "x against the real water, "
                    + model[1] + " off, worst " + model[2] + " blocks";
            summary = "board " + board + " wool " + slots + ", " + mistake + ": solved " + (solvedAt >= 0) + ", doors 10 s later "
                    + doors + ", " + resets + " reset(s), " + plans + " new plan(s) (" + plan + "); " + checks;
            if (noChat) {
                scanChat(ctx);
                long resolves = LogTap.since(mark).stream().filter(l -> l.contains("[WaterSolver] plan ")
                        && (l.contains(" late - solving from tick") || l.contains("not clicked in time - solving from tick"))).count();
                summary += "; " + resolves + " re-solve(s) for the late lever, \"Off the plan\" chat lines: " + offPlanChat;
                if (resolves == 0) return "the board was never solved again for the late lever: the case did not act";
                if (!offPlanChat.isEmpty()) return "Water Board Solver wrote in chat: " + offPlanChat;
            }
            if (mistake == Mistake.LAG) {
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
                long astray = LogTap.since(mark).stream().filter(l -> l.contains("[WaterSolver] plan ")
                        && l.contains("the water went another way than planned - solving from tick")).count();
                summary += "; the slowest gate moved " + slowestGate + " ticks after its click, solved again " + astray
                        + " time(s) for water said to go another way";
                if (slowestGate < 5) return "no gate moved 5 or more ticks after its click (" + slowestGate + "): the case did not act";
                if (astray != 0) return "every click was on time, but the board was solved again " + astray + " time(s): the water went another way than planned";
            }
            if (oneFlow) {
                List<String> log = LogTap.since(mark).stream().filter(l -> l.contains("[WaterSolver]")).toList();
                long settle = log.stream().filter(l -> l.contains("waiting for the water to settle")).count();
                long steps = log.stream().filter(l -> l.contains(": next step - solving from tick")).count();
                long running = log.stream().filter(l -> l.contains("- solving from tick") && l.contains("water running")).count();
                List<String> partial = log.stream().filter(l -> l.contains(" - new clicks ") && l.contains("(done at +-")).toList();
                long whole = log.stream().filter(l -> l.contains(" - new clicks ") && !l.contains("(done at +-")).count();
                summary += "; one flow: " + running + " search(es) from running water, " + whole + " whole plan(s), " + partial.size()
                        + " that do not finish the board, " + settle + " wait(s) for the water to settle, " + steps
                        + " next-step plan(s), slowest answer to a mistake " + worstAnswer + " ticks, plans with an untimed click " + untimed;
                if (running == 0 || whole == 0 || worstAnswer < 0) return "no mistake was answered with new clicks from running water: the case did not act";
                if (settle != 0) return "the solver waited for the water to settle " + settle + " time(s) instead of giving the clicks";
                if (steps != 0 || !partial.isEmpty()) {
                    return "the solver gave " + (steps + partial.size()) + " plan(s) that do not finish the board (one click at a time): " + partial;
                }
                if (!untimed.isEmpty()) return "new clicks for running water without a time on every click: " + untimed;
                if (worstAnswer > 60) return "new clicks came " + worstAnswer + " ticks after a mistake (want 60 at most)";
            }
            if (reaction >= 0) {
                String wrong = reactionVerdict();
                if (wrong != null) return wrong;
            }
            if (resets != 0 || resetLines != 0) return "the board was reset (" + resets + ", " + resetLines + " log lines)";
            if (solvedAt < 0) return "the board did not solve by its real water";
            if (!doors.equals("0,0,0,0,0")) return "a door is shut 10 s after the board was solved: " + doors;
            if (model == null || model[0] < 5) return "the water model was checked " + (model == null ? 0 : model[0]) + " times (want 5+)";
            if (model[1] * 5 > model[0] || mistake == Mistake.NONE && model[2] > 3) return "the water model did not match the real water: " + checks;
            boolean needsPlan = mistake != Mistake.NONE && mistake != Mistake.PREWATER && mistake != Mistake.LATEALL && mistake != Mistake.LAG;
            return needsPlan && (plans < 1 || plan == null) ? "no new plan was made after the mistake" : null;
        }

        private static final java.util.regex.Pattern FIRST_CLICK = java.util.regex.Pattern.compile("first click in (-?\\d+) ticks");

        /** The time from new clicks for running water appearing to the first of them, by the solver's own log and by the clicks as read a tick later. */
        private String reactionVerdict() {
            List<Integer> leads = new java.util.ArrayList<>();
            for (String l : LogTap.since(mark)) {
                java.util.regex.Matcher m = l.contains("[WaterSolver]") && l.contains(" - new clicks ") ? FIRST_CLICK.matcher(l) : null;
                if (m != null && m.find()) leads.add(Integer.parseInt(m.group(1)));
            }
            summary += "; Replan Reaction Time " + reaction + " ticks (" + (reactionBefore < 0 ? "this jar has no such setting" : "was " + reactionBefore)
                    + "): first of the new clicks in " + leads + " ticks, read a tick later at least " + (soonest == Long.MAX_VALUE ? "none" : soonest);
            if (leads.isEmpty() || mistake != Mistake.AUTOLATE && soonest == Long.MAX_VALUE) return "no new clicks for running water: the case did not act";
            int least = java.util.Collections.min(leads);
            if (mistake == Mistake.AUTOLATE) { // the board's own next useful click can be further off than either wait: what the solver allows is what counts
                summary += ", Auto Water Board's own wait " + autoWait + " ticks";
                if (autoWait < 0) return "no new clicks for running water: the case did not act";
                return autoWait >= reaction ? "Auto Water Board waits out the player's Replan Reaction Time: " + autoWait + " ticks before the first of its new clicks" : null;
            }
            // The clicks are read by the case a tick or two after they were put up.
            if (least < reaction || soonest < reaction - 2) {
                return "a new click was due " + Math.min(least, soonest) + " ticks after it appeared (want " + reaction + " or more): " + leads;
            }
            return null;
        }

        @Override
        String summary() {
            return summary;
        }
    }

    private abstract static class Case extends SimPuzzleSolveTests.Base {
        private final int board;
        private final String slots;
        private final Mistake mistake;
        private final boolean noChat;
        private final boolean oneFlow;
        private final int reaction;

        Case(String slug, String slots, Mistake mistake, int seconds) {
            this(slug, -1, slots, mistake, seconds, false);
        }

        Case(String slug, int board, String slots, Mistake mistake, int seconds) {
            this(slug, board, slots, mistake, seconds, false);
        }

        Case(String slug, int board, String slots, Mistake mistake, int seconds, boolean noChat) {
            this(slug, board, slots, mistake, seconds, noChat, false);
        }

        Case(String slug, int board, String slots, Mistake mistake, int seconds, boolean noChat, boolean oneFlow) {
            this(slug, board, slots, mistake, seconds, noChat, oneFlow, -1);
        }

        /** With Replan Reaction Time set to {@code reaction} ticks. */
        Case(String slug, String slots, Mistake mistake, int seconds, int reaction) {
            this(slug, -1, slots, mistake, seconds, false, false, reaction);
        }

        private Case(String slug, int board, String slots, Mistake mistake, int seconds, boolean noChat, boolean oneFlow, int reaction) {
            super(spec(slug, seconds));
            this.reaction = reaction;
            this.board = board;
            this.slots = slots;
            this.mistake = mistake;
            this.noChat = noChat;
            this.oneFlow = oneFlow;
        }

        @Override
        SolveExtra extra() {
            return new Live(board, slots, mistake, noChat, oneFlow, reaction);
        }
    }

    /** "93-solve-waterboard-model1209a" */
    public static final class ModelA extends Case {
        public ModelA() { super("waterboard-model1209a", "023", Mistake.NONE, 60); }
    }

    /** "93-solve-waterboard-model1209b" */
    public static final class ModelB extends Case {
        public ModelB() { super("waterboard-model1209b", "124", Mistake.NONE, 60); }
    }

    /** "93-solve-waterboard-model1209c" */
    public static final class ModelC extends Case {
        public ModelC() { super("waterboard-model1209c", "013", Mistake.NONE, 60); }
    }

    /** "93-solve-waterboard-replanearly1209" */
    public static final class Early extends Case {
        public Early() { super("waterboard-replanearly1209", "023", Mistake.EARLY, 80); }
    }

    /** "93-solve-waterboard-replanlate1209" */
    public static final class Late extends Case {
        public Late() { super("waterboard-replanlate1209", "023", Mistake.LATE, 80); }
    }

    /** "93-solve-waterboard-replantwice1209" */
    public static final class Twice extends Case {
        public Twice() { super("waterboard-replantwice1209", "023", Mistake.TWICE, 80); }
    }

    /** "93-solve-waterboard-replanhislog1209" */
    public static final class HisLog extends Case {
        public HisLog() { super("waterboard-replanhislog1209", "124", Mistake.HISLOG, 80); }
    }

    /** "93-solve-waterboard-replanauto1209" */
    public static final class Auto extends Case {
        public Auto() { super("waterboard-replanauto1209", "023", Mistake.AUTOLATE, 80); }
    }

    /** "93-solve-waterboard-resolvelate1214" */
    public static final class LateAll extends Case {
        public LateAll() { super("waterboard-resolvelate1214", "012", Mistake.LATEALL, 150); }
    }

    /** "93-solve-waterboard-resolvemany1214" */
    public static final class Many extends Case {
        public Many() { super("waterboard-resolvemany1214", "013", Mistake.MANY, 180); }
    }

    /** "93-solve-waterboard-resolvespoil1214" */
    public static final class Spoil extends Case {
        public Spoil() { super("waterboard-resolvespoil1214", "234", Mistake.SPOIL, 150); }
    }

    /** "93-solve-waterboard-resolveprewater1214" */
    public static final class PreWater extends Case {
        public PreWater() { super("waterboard-resolveprewater1214", "034", Mistake.PREWATER, 100); }
    }

    /** "93-solve-waterboard-resolveboard1-1214" */
    public static final class Board1 extends Case {
        public Board1() { super("waterboard-resolveboard1-1214", 1, "034", Mistake.LATE, 150); }
    }

    /** "93-solve-waterboard-resolveboard2-1214" */
    public static final class Board2 extends Case {
        public Board2() { super("waterboard-resolveboard2-1214", 2, "123", Mistake.LATE, 150); }
    }

    /** "93-solve-waterboard-resolveboard3-1214" */
    public static final class Board3 extends Case {
        public Board3() { super("waterboard-resolveboard3-1214", 3, "124", Mistake.LATE, 150); }
    }

    /** "93-solve-waterboard-nochatlate1222" */
    public static final class NoChatLate extends Case {
        public NoChatLate() { super("waterboard-nochatlate1222", -1, "023", Mistake.LATECLICK, 100, true); }
    }

    /** "93-solve-waterboard-nochatmiss1222" */
    public static final class NoChatMiss extends Case {
        public NoChatMiss() { super("waterboard-nochatmiss1222", -1, "023", Mistake.LATE, 100, true); }
    }

    /** "93-solve-waterboard-lag1222" */
    public static final class Lag extends Case {
        public Lag() { super("waterboard-lag1222", "023", Mistake.LAG, 100); }
    }

    /** "93-solve-waterboard-oneflowmany1222" */
    public static final class OneFlowMany extends Case {
        public OneFlowMany() { super("waterboard-oneflowmany1222", -1, "013", Mistake.MANY, 180, false, true); }
    }

    /** "93-solve-waterboard-oneflowlate1222" */
    public static final class OneFlowLate extends Case {
        public OneFlowLate() { super("waterboard-oneflowlate1222", -1, "023", Mistake.LATECLICK, 100, false, true); }
    }

    /** "93-solve-waterboard-oneflowtwice1222" */
    public static final class OneFlowTwice extends Case {
        public OneFlowTwice() { super("waterboard-oneflowtwice1222", -1, "023", Mistake.TWICE, 100, false, true); }
    }

    /** "93-solve-waterboard-oneflowduring1222" */
    public static final class OneFlowDuring extends Case {
        public OneFlowDuring() { super("waterboard-oneflowduring1222", -1, "124", Mistake.DURING, 120, false, true); }
    }

    /** "93-solve-waterboard-onefloweach1222" */
    public static final class OneFlowEach extends Case {
        public OneFlowEach() { super("waterboard-onefloweach1222", -1, "023", Mistake.EACH, 240, false, true); }
    }

    /** "93-solve-waterboard-reactionone1222" */
    public static final class ReactionOne extends Case {
        public ReactionOne() { super("waterboard-reactionone1222", "023", Mistake.EACH, 240, 20); }
    }

    /** "93-solve-waterboard-reactionmax1222" */
    public static final class ReactionMax extends Case {
        public ReactionMax() { super("waterboard-reactionmax1222", "023", Mistake.TWICE, 120, 60); }
    }

    /** "93-solve-waterboard-reactionzero1222" */
    public static final class ReactionZero extends Case {
        public ReactionZero() { super("waterboard-reactionzero1222", "013", Mistake.EACH, 240, 0); }
    }

    /** "93-solve-waterboard-reactionauto1222" */
    public static final class ReactionAuto extends Case {
        public ReactionAuto() { super("waterboard-reactionauto1222", "023", Mistake.AUTOLATE, 100, 60); }
    }
}
