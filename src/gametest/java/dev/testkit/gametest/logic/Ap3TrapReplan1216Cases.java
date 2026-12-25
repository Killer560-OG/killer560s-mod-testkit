package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;

import java.lang.reflect.Array;

/**
 * 1216-logic-trapwalk-replan-early (mod ap3cfix-1216, audit-ap3c-trapreplan). A trap-room walk asks for a mid-walk re-plan
 * for the step PLAN_LATENCY ahead; one that finishes before that step must wait for it and then be adopted. Origin dropped
 * it on the first tick it was published, so the walk kept its stale plan. Walking state is set up directly, the re-plan is
 * published for step 11 while the walk is at step 5, and the walk is ticked until step 11.
 */
final class Ap3TrapReplan1216Cases {

    private static final String TW = "ap3.Ap3TrapWalk";
    private static final String RP = "ap3.Ap3RoutePlanner";

    private Ap3TrapReplan1216Cases() {
    }

    private static Object plan(int n) {
        Object p = R.construct(RP + "$Plan");
        Object step = R.construct(RP + "$Step", R.construct("ap3.Ap3DiscretePlanner$Action", 0, 0, false), 0f, false, true);
        Object steps = Array.newInstance(Mod.cls(RP + "$Step"), n);
        for (int i = 0; i < n; i++) {
            Array.set(steps, i, step);
        }
        R.set(p, "steps", steps);
        R.set(p, "ticks", n);
        R.set(p, "complete", true);
        return p;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void replanEarly(LogicCase c) {
        if (!Mod.isCheat()) {
            c.skip("trap walk re-plan", "AP3 is cheat-only");
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            c.check("a world is open", false, "no player");
            return;
        }
        Object model = R.construct("ap3.Ap3DiscretePlanner$Model");
        R.set(model, "baseSpeedAttr", 0.1);
        R.set(model, "blockFriction", 0.6f);
        R.set(model, "onGround", true);
        R.set(model, "sneakMul", 0.3);
        R.set(model, "tolerance", 0.001);
        R.set(model, "trig", R.get("ap3.Ap3Executor", "MTH"));
        Object gate = R.construct(RP + "$Gate");
        R.set(gate, "x", mc.player.getX() + 40);
        R.set(gate, "z", mc.player.getZ() + 40);
        R.set(gate, "y", mc.player.getY());
        R.set(gate, "halfW", 0.5);
        R.set(gate, "halfL", 0.5);
        Object old = plan(40);
        Object fresh = plan(40);
        try {
            R.set(TW, "phase", Enum.valueOf((Class) Mod.cls("com.killer560.hub.pathfinding.TrapWalk$Phase"), "WALKING"));
            R.set(TW, "gate", gate);
            R.set(TW, "plan", old);
            R.set(TW, "stepIndex", 5);
            R.set(TW, "lastPlanStep", 5);
            R.set(TW, "ticks", 0);
            R.set(TW, "landWait", false);
            R.set(TW, "firstPlanDone", true);
            R.set(TW, "planning", true); // no new re-plan asked meanwhile
            R.set(TW, "predicted", null);
            R.set(TW, "planModel", model);
            R.set(TW, "chain", null);
            R.set(TW, "through", false);
            R.set(TW, "lead", null);
            R.set(TW, "acceptFrom", 0);
            R.set(TW, "pendingAt", 11);
            R.set(TW, "pendingFirst", false);
            R.set(TW, "pendingFrom", null);
            R.set(TW, "pending", fresh);
            R.set(TW, "pendingSeq", 1);
            int adoptedAt = -1;
            for (int i = 0; i < 10 && adoptedAt < 0; i++) {
                int at = (Integer) R.get(TW, "stepIndex");
                Mod.staticCall(TW, "tick", mc, mc.player);
                if (R.get(TW, "plan") == fresh) {
                    adoptedAt = at;
                }
            }
            c.note("re-plan for step 11 adopted at step " + adoptedAt);
            c.check("a re-plan that finished early is adopted at its step", adoptedAt == 11,
                    adoptedAt < 0 ? "never adopted (dropped before its step)" : "adopted at step " + adoptedAt);
        } finally {
            Mod.staticCall(TW, "cancel", "testkit");
            R.set(TW, "planning", false);
            R.set(TW, "pending", null);
        }
    }
}
