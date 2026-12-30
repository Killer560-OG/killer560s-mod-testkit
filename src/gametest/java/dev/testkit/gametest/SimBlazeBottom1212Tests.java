package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * 1212-sim-blazebottom (flake-blaze-1212): Lower Blaze with its first blaze at the foot of the shaft, out of one warp's
 * reach from where he starts. Auto Blaze stood 6 s there looking for a two-warp route, 40 spots a tick, before it asked
 * the Interactive Map.
 */
public final class SimBlazeBottom1212Tests {

    /** Auto on to the first shot, in ticks. */
    private static final int FIRST_SHOT_BOUND = 70;

    private SimBlazeBottom1212Tests() {
    }

    static final class Bottom extends SimPuzzleSpeedTests.BlazeTimed {
        private boolean searched;
        private Object plan;

        /** The room's plan warps straight to a spot; without it (its table not there) the auto has to search. */
        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            plan = swapPlanField("rooms", null);
            swapPlanField("asked", true);
        }

        private static Object swapPlanField(String name, Object to) {
            try {
                java.lang.reflect.Field f = Class.forName("com.killer560.hub.autopuzzles.BlazePlan").getDeclaredField(name);
                f.setAccessible(true);
                Object was = f.get(null);
                f.set(null, to);
                return was;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("no BlazePlan." + name + " to switch the plan off with", e);
            }
        }

        @Override
        void line(int t, String l) {
            if (l.contains("[AutoPuzzles] Blaze: searching ")) {
                searched = true;
            }
            super.line(t, l);
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            swapPlanField("rooms", plan);
            swapPlanField("asked", plan != null);
            String base = super.verdict(ctx, solvedAt);
            if (!searched) {
                return "the auto never searched the room for a spot: the first blaze was not at the bottom, nothing tested";
            }
            if (firstShot > FIRST_SHOT_BOUND) {
                return "first shot " + firstShot + " ticks after the auto came on (bound " + FIRST_SHOT_BOUND + ")"
                        + (base == null ? "" : "; " + base);
            }
            return base;
        }

        @Override
        String summary() {
            String s = "first shot at tick " + firstShot + " | " + super.summary();
            SimPuzzleSpeedTests.say(name, s);
            return s;
        }
    }

    public static final class Lower extends SimPuzzleSpeedTests.BlazeSpeedBase {
        public Lower() {
            super("blazebottom-1212", "Lower Blaze");
        }

        @Override
        String scenarioName() {
            return "1212-sim-blazebottom";
        }

        @Override
        Long blazeSeed() {
            return 7L; // the first blaze at the foot of the shaft
        }

        @Override
        SolveExtra extra() {
            return new Bottom();
        }
    }
}
