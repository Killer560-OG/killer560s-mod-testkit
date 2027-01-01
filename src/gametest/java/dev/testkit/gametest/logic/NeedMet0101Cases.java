package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * run18-0101 (alpha clear 18, 01-01 2:11 AM): at score 286 with no useful secret left the work plan still asked for
 * Crypt's one secret, the Autopilot picked its route and the route's own 300 rule stopped it at once, for two minutes.
 */
final class NeedMet0101Cases {
    private static final String A = "autosecret.Autopilot";
    private static final String P = "autosecret.AutopilotPlanner";
    private static final String S = "autosecret.AutopilotScore";

    private NeedMet0101Cases() {
    }

    private static Object cand(double gain) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", "SECRET"), "Crypt", gain, 2.0, false, -1);
    }

    private static String pick(boolean party, double need) {
        Object travel = java.lang.reflect.Proxy.newProxyInstance(NeedMet0101Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$Travel")}, (proxy, m, args) -> m.getReturnType() == double.class ? 0.0 : null);
        try {
            Object c = Mod.staticCall(P, "chooseFastest", party, new ArrayList<>(List.of(cand(0.741))), travel, need, false,
                    50_000_000L, Mod.field(P + "$Shape", "NONE"), Map.of());
            return c == null ? "nothing" : String.valueOf(Mod.call(Mod.call(c, "pick"), "room"));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    static void needMet(LogicCase c) throws Exception {
        Object skipBefore = Mod.staticField(A, "skipPlan");
        try {
            // F7, 49 of 54 secrets, bonus 5, 286 on the sidebar: his state when the loop began.
            Class<?>[] sig = new Class<?>[11];
            sig[0] = String.class;
            for (int i = 1; i < 11; i++) {
                sig[i] = int.class;
            }
            Object s = Mod.cls(S + "$State").getConstructor(sig).newInstance("F7", 36, 33, 54, 49, 5, 0, 0, 100, 286, 1);
            Mod.staticCall(S, "setSweep", false);
            Mod.staticCall(S, "setUndone", 0);
            c.eq("no useful secret left, so the route's own rule stops it", true,
                    Mod.staticCall(S, "routeDoneAtNeed", s, false, 0));
            Mod.setField(A, "skipPlan", Set.of("Crypt"));
            Object need = Mod.staticCall(A, "plannedSecrets", s, new List<?>[]{new ArrayList<>(List.of(cand(0.741)))});
            c.eq("the work plan asks for no secret score either", 0.0, need);
            c.eq("Solo picks no secret route it would stop at once", "nothing", pick(false, (Double) need));
            c.eq("a need left still picks it", "Crypt", pick(false, 0.741));
            c.eq("Party keeps its spare secrets", "Crypt", pick(true, 0.0));
        } finally {
            Mod.setField(A, "skipPlan", skipBefore);
        }
        // The guard: left at once three times with nothing scored between.
        Object k = cand(0.741);
        boolean has = false;
        for (java.lang.reflect.Method m : Mod.cls(A).getDeclaredMethods()) {
            has |= m.getName().equals("spinning");
        }
        c.check("a pick left at once again and again is remembered", has, "no Autopilot.spinning on this jar");
        if (!has) {
            return;
        }
        Mod.setField(A, "scoreMark", "score 286, 49 secrets");
        Mod.setField(A, "spins", 0);
        Mod.staticCall(A, "noteLeft", k, 0.5);
        Mod.staticCall(A, "noteLeft", k, 0.4);
        c.eq("two in a row: still picked", false, Mod.staticCall(A, "spinning", k));
        Mod.staticCall(A, "noteLeft", k, 0.2);
        c.eq("three in a row: not picked again", true, Mod.staticCall(A, "spinning", k));
        Mod.setField(A, "scoreMark", "score 287, 50 secrets");
        c.eq("picked again once the score or secrets move", false, Mod.staticCall(A, "spinning", k));
        Mod.setField(A, "spins", 0);
        Mod.staticCall(A, "noteLeft", k, 0.5);
        Mod.staticCall(A, "noteLeft", k, 4.0);
        Mod.staticCall(A, "noteLeft", k, 0.5);
        c.eq("a longer visit between does not count", false, Mod.staticCall(A, "spinning", k));
        Mod.setField(A, "spins", 0);
    }
}
