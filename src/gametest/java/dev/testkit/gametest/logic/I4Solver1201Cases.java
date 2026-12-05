package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/** 1201-logic-i4-solver: Hit Color / Show Predictions settings and the rule that hides a spot beside a hit block. */
final class I4Solver1201Cases {

    private static final String CFG = "i4sensors.I4SensorsConfig";
    private static final String SOLVER = "i4sensors.I4SolverFeature";

    private I4Solver1201Cases() {
    }

    static void solver(LogicCase c) throws Exception {

        Object cfg = Mod.staticCall(CFG, "getInstance");
        try (AutoCloseable p = Mod.with(CFG, "SolverShowPredictions", true);
             AutoCloseable h = Mod.with(CFG, "SolverHitColor", 0xFF123456)) {
            c.check("Show Predictions turns on", (Boolean) Mod.call(cfg, "isSolverShowPredictions"), "still off");
            c.eq("Hit Color keeps the picked color", 0xFF123456, Mod.call(cfg, "getSolverHitColor"));
        }
        c.check("Show Predictions restored off", !(Boolean) Mod.call(cfg, "isSolverShowPredictions"), "left on");
        c.check("both neighbors unhit: spot shown", (Boolean) Mod.staticCall(SOLVER, "spotShown", true, true), "hidden");
        c.check("one neighbor hit: spot hidden", !(Boolean) Mod.staticCall(SOLVER, "spotShown", false, true), "shown");
        c.check("other neighbor hit: spot hidden", !(Boolean) Mod.staticCall(SOLVER, "spotShown", true, false), "shown");
        c.check("both hit: spot hidden", !(Boolean) Mod.staticCall(SOLVER, "spotShown", false, false), "shown");
    }
}
