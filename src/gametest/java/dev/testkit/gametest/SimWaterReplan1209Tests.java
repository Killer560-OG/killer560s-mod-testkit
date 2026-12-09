package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Water Board live replan (mod waterreplan-1209, killer560 12-09: "look at what is left once it fails and where everything
 * is then find a good solution for how it is currently set that is still fast"). The sim's Water Board (board 0, the room's
 * own geometry) is judged by its real water here ({@code SimWaterPuzzle.judgeByWaterForTest}): a color's wool moves when
 * water reaches its outlet, so a board finished with other clicks than the bundled ones is solved too.
 * <ul>
 *   <li>93-solve-waterboard-model1209a/b/c: Auto Water Board plays the bundled clicks of wool 023 / 124 / 013; the solver's
 *       water model, built from the board as read, is checked every 20 ticks against the real water. The board must solve
 *       by its real water, with no replan and no reset, and the model must match.</li>
 *   <li>93-solve-waterboard-replanearly1209: the player clicks the diamond lever 4 s early.
 *       replanlate1209: his first timed click goes 2 s late. replantwice1209: the coal lever clicked twice.
 *       replanhislog1209 (his 12-09 log on wool 124: the water lever clicked again right after opening it, then the next
 *       lever 1.5 s late). Each must get a new plan from where the water stands (no reset), told with its time, faster than
 *       a reset, and the board must solve when he follows it.</li>
 *   <li>93-solve-waterboard-replanauto1209: Auto Water Board held 2 s at its first timed click: it must click the new plan
 *       and solve with no reset.</li>
 * </ul>
 * The player is played by teleporting to each lever and clicking when it is due, as the solver tells him.
 */
public final class SimWaterReplan1209Tests {

    private SimWaterReplan1209Tests() {
    }

    private static final String SOLVER = "com.killer560.hub.puzzlesolvers.WaterSolverFeature";
    private static final String SIM = "com.killer560.hub.roomsim.puzzles.SimWaterPuzzle";
    private static final String AUTO = "com.killer560.hub.autopuzzles.AutoWater";
    private static final Pattern PLAN = Pattern.compile("done in (\\d+) ticks, reset (\\d+)");
    private static final Pattern NEXT = Pattern.compile("Next: the [a-z]+ lever in \\d+s|Click the [a-z]+ lever now");

    private static SimPuzzleSolveTests.Spec spec(String slug, int seconds) {
        return new SimPuzzleSolveTests.Spec(slug, "Water Board", "setAutoWaterEnabled", "isAutoWaterEnabled",
                "WaterSolverConfig", "SimWaterPuzzle", 0, false, seconds, SimPuzzleSolveTests.Approach.NONE,
                "WaterSolverFeature.nextClick", "WaterSolverFeature.getCountedClicks",
                "WaterSolverFeature.getOpenedWaterTick", "WaterSolverFeature.planSerial",
                "WaterSolverFeature.recoverySerial");
    }

    /** What a case does to the board: nothing (the model cases), or one mistake of the player's. */
    enum Mistake { NONE, EARLY, LATE, TWICE, HISLOG, AUTOLATE }

    private static final class Live extends SolveExtra {
        private final String slots;
        private final Mistake mistake;
        private int resets0;
        private int plans0;
        private int[] model;
        private String told;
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

        Live(String slots, Mistake mistake) {
            this.slots = slots;
            this.mistake = mistake;
            this.holdArmed = mistake == Mistake.LATE;
        }

        @Override
        void begin(String name, long mark) {
            super.begin(name, mark);
            ModUnderTest.staticCall(SIM, "forceBoardForTest", new Class<?>[]{int.class, String.class}, new Object[]{-1, slots});
            ModUnderTest.staticCall(SIM, "judgeByWaterForTest", new Class<?>[]{boolean.class}, new Object[]{true});
            resets0 = (Integer) ModUnderTest.staticCall(SOLVER, "recoverySerial");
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
        }

        @Override
        boolean satisfied() {
            return !autoOff() || chestT >= 0 && lastT >= chestT + 5;
        }

        @Override
        boolean autoOff() {
            return mistake != Mistake.NONE && mistake != Mistake.AUTOLATE;
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            lastT = t;
            int[] m = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(SOLVER, "modelCheckForTest"));
            if (m != null) model = m;
            int plans = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SOLVER, "planSerial"));
            if (plans > plansSeen) {
                if (mistake == Mistake.HISLOG && plansSeen == plans0 && injectStage >= 2) holdArmed = true;
                plansSeen = plans;
            }
            if (plans > plans0 && told == null) {
                String status = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(SOLVER, "statusForTest"));
                if (status != null && NEXT.matcher(status).find()) told = status;
            }
            long opened = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(SOLVER, "getOpenedWaterTick"));
            if (opened != -1 && openedAt < 0) openedAt = t;
            if (solvedAt >= 0) {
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
            boolean due = water ? opened == -1 || tick >= opened + Math.round(time * 20)
                    : time == 0.0 || opened != -1 && tick >= opened + Math.round(time * 20);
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
            int resets = (Integer) ModUnderTest.staticCall(SOLVER, "recoverySerial") - resets0;
            int plans = (Integer) ModUnderTest.staticCall(SOLVER, "planSerial") - plans0;
            String plan = (String) ModUnderTest.staticCall(SOLVER, "lastPlanForTest");
            ModUnderTest.staticCall(SIM, "judgeByWaterForTest", new Class<?>[]{boolean.class}, new Object[]{false});
            ModUnderTest.staticCall(SIM, "clearForTest");
            String checks = model == null ? "no model checks" : "model checked " + model[0] + "x against the real water, "
                    + model[1] + " off, worst " + model[2] + " blocks";
            summary = "wool " + slots + ", " + mistake + ": solved " + (solvedAt >= 0) + ", " + resets + " reset(s), " + plans
                    + " new plan(s) (" + plan + "), told \"" + told + "\"; " + checks;
            if (resets != 0) return "the board was reset (" + resets + ")";
            if (solvedAt < 0) return "the board did not solve by its real water";
            if (model == null || model[0] < 5) return "the water model was checked " + (model == null ? 0 : model[0]) + " times (want 5+)";
            if (model[1] * 5 > model[0] || model[2] > 3) return "the water model did not match the real water: " + checks;
            if (mistake == Mistake.NONE) {
                return plans == 0 ? null : "a clean run was replanned " + plans + " time(s)";
            }
            if (plans < 1 || plan == null) return "no new plan was made after the mistake";
            Matcher pm = PLAN.matcher(plan);
            if (!pm.find() || Long.parseLong(pm.group(1)) >= Long.parseLong(pm.group(2))) return "the new plan is not faster than a reset: " + plan;
            if (mistake != Mistake.AUTOLATE && told == null) return "the new plan's next click was never shown with its time";
            return null;
        }

        @Override
        String summary() {
            return summary;
        }
    }

    private abstract static class Case extends SimPuzzleSolveTests.Base {
        private final String slots;
        private final Mistake mistake;

        Case(String slug, String slots, Mistake mistake, int seconds) {
            super(spec(slug, seconds));
            this.slots = slots;
            this.mistake = mistake;
        }

        @Override
        SolveExtra extra() {
            return new Live(slots, mistake);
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
}
