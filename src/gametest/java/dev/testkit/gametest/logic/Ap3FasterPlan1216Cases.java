package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Array;
import java.util.List;

/**
 * 1216-logic-ap3-faster-plan (mod ap3cfix-1216; killer560 12-16 on the AP3 planner preferring a jump-free plan however
 * slower: "if it is faster that is all that matters"). A 30-block straight on open flat ground: sprint-jumping beats
 * running, so the portfolio planner and the plain plan() must hand back a plan no slower than the running-only plan,
 * and one with jumps when it is strictly faster. Origin returned the running plan whenever one completed.
 */
final class Ap3FasterPlan1216Cases {

    private static final String RP = "ap3.Ap3RoutePlanner";

    private Ap3FasterPlan1216Cases() {
    }

    private static Object model() {
        Object m = R.construct("ap3.Ap3DiscretePlanner$Model");
        R.set(m, "baseSpeedAttr", 0.1);
        R.set(m, "blockFriction", 0.6f);
        R.set(m, "onGround", true);
        R.set(m, "sneakMul", 0.3);
        R.set(m, "tolerance", 0.001);
        R.set(m, "trig", R.get("ap3.Ap3Executor", "MTH"));
        R.set(m, "yawSteerable", true);
        R.set(m, "yawStepCap", 180.0);
        R.set(m, "sprintKeyHeld", true);
        return m;
    }

    private static Object[] plan(boolean portfolio, boolean allowJump) {
        Object start = R.construct("ap3.Ap3RouteMath$RouteState");
        Object gate = R.construct(RP + "$Gate");
        R.set(gate, "x", 0.0);
        R.set(gate, "z", 30.0);
        R.set(gate, "halfW", 0.5);
        R.set(gate, "halfL", 0.5);
        Object o = R.construct(RP + "$Options");
        R.set(o, "portfolio", portfolio);
        R.set(o, "allowJump", allowJump);
        R.set(o, "budgetMs", 4000L);
        Object p = Mod.staticCall(RP, "plan", start, List.of(gate), List.of(), model(), o);
        Object steps = R.get(p, "steps");
        int jumps = 0;
        for (int i = 0; i < Array.getLength(steps); i++) {
            if ((Boolean) Mod.call(Array.get(steps, i), "jump")) {
                jumps++;
            }
        }
        return new Object[]{R.get(p, "complete"), R.get(p, "ticks"), jumps};
    }

    static void fasterPlan(LogicCase c) {
        if (!Mod.isCheat()) {
            c.skip("faster plan", "AP3 is cheat-only");
            return;
        }
        Object[] run = plan(false, false);
        c.check("running-only plan completes", (Boolean) run[0], "running plan incomplete");
        int runTicks = (Integer) run[1];
        for (boolean portfolio : new boolean[]{true, false}) {
            Object[] any = plan(portfolio, true);
            String what = portfolio ? "portfolio" : "plan()";
            int ticks = (Integer) any[1];
            int jumps = (Integer) any[2];
            c.note(what + ": " + ticks + " ticks, " + jumps + " jumps; running only: " + runTicks + " ticks");
            c.check(what + " completes", (Boolean) any[0], what + " incomplete");
            c.check(what + " picks the faster plan with jumps over the slower running one", ticks < runTicks && jumps > 0,
                    what + ": " + ticks + " ticks, " + jumps + " jumps; running only: " + runTicks + " ticks");
        }
    }
}
