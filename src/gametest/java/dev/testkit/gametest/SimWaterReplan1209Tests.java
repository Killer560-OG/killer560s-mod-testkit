package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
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
    enum Mistake { NONE, EARLY, LATE, TWICE, HISLOG, AUTOLATE, LATEALL, MANY, SPOIL, PREWATER, LATECLICK }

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
        /** The case also reads the chat window: no line of the removed "Off the plan" family may be in it. */
        private final boolean noChat;
        private final java.util.Set<String> offPlanChat = new java.util.LinkedHashSet<>();

        Live(int board, String slots, Mistake mistake, boolean noChat) {
            this.board = board;
            this.slots = slots;
            this.mistake = mistake;
            this.noChat = noChat;
            this.lateBy = mistake == Mistake.LATEALL || mistake == Mistake.MANY ? 10 : 0;
            this.holdArmed = mistake == Mistake.LATE;
        }

        @Override
        void begin(String name, long mark) {
            super.begin(name, mark);
            ModUnderTest.staticCall(SIM, "forceBoardForTest", new Class<?>[]{int.class, String.class}, new Object[]{board, slots});
            if (mistake == Mistake.SPOIL) ModUnderTest.staticCall(SIM, "spoilRunsForTest", new Class<?>[]{int.class}, new Object[]{1});
            resets0 = resets();
            plans0 = (Integer) ModUnderTest.staticCall(SOLVER, "planSerial");
            plansSeen = plans0;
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
            int plans = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SOLVER, "planSerial"));
            if (plans > plansSeen) {
                if (mistake == Mistake.HISLOG && plansSeen == plans0 && injectStage >= 2) holdArmed = true;
                plansSeen = plans;
            }
            long opened = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(SOLVER, "getOpenedWaterTick"));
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

        /** Holds Auto Water Board off for 40 ticks once its first timed click is next. */
        private void autoLate(ClientGameTestContext ctx, int t) {
            Object cfg = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
            if (injectStage == 0 && openedAt >= 0 && t >= openedAt + 5) {
                ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setAutoWaterEnabled", false));
                injectStage = 1;
                injectAt = t;
            } else if (injectStage == 1 && t >= injectAt + 110) {
                ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setAutoWaterEnabled", true));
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
            if (click(ctx, t, pos) && opened != -1 && time > 0.0) timedClicks++;
        }

        /** The case's own mistake; true while it is busy with it. */
        private boolean injected(ClientGameTestContext ctx, int t) {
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

        private boolean click(ClientGameTestContext ctx, int t, BlockPos pos) {
            boolean ok = ctx.computeOnClient(mc -> Boolean.TRUE.equals(ModUnderTest.staticCall(AUTO, "leverClickForTest",
                    new Class<?>[]{BlockPos.class}, new Object[]{pos})));
            if (ok) {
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
            if (resets != 0 || resetLines != 0) return "the board was reset (" + resets + ", " + resetLines + " log lines)";
            if (solvedAt < 0) return "the board did not solve by its real water";
            if (!doors.equals("0,0,0,0,0")) return "a door is shut 10 s after the board was solved: " + doors;
            if (model == null || model[0] < 5) return "the water model was checked " + (model == null ? 0 : model[0]) + " times (want 5+)";
            if (model[1] * 5 > model[0] || mistake == Mistake.NONE && model[2] > 3) return "the water model did not match the real water: " + checks;
            boolean needsPlan = mistake != Mistake.NONE && mistake != Mistake.PREWATER && mistake != Mistake.LATEALL;
            return needsPlan && (plans < 1 || plan == null) ? "no new plan was made after the mistake" : null;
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

        Case(String slug, String slots, Mistake mistake, int seconds) {
            this(slug, -1, slots, mistake, seconds, false);
        }

        Case(String slug, int board, String slots, Mistake mistake, int seconds) {
            this(slug, board, slots, mistake, seconds, false);
        }

        Case(String slug, int board, String slots, Mistake mistake, int seconds, boolean noChat) {
            super(spec(slug, seconds));
            this.board = board;
            this.slots = slots;
            this.mistake = mistake;
            this.noChat = noChat;
        }

        @Override
        SolveExtra extra() {
            return new Live(board, slots, mistake, noChat);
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
}
