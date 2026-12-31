package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.SimSeed;

import java.util.List;

/**
 * 1231-logic-sim-forget: {@link SimSeed#forgetLearned} puts every time the planner learned on the floors before back to the start, so a
 * floor of a seeded 1020-sim-300 run is priced the same whatever was played before it.
 */
final class SimForget1231Cases {
    private static final String KEY = "Zzz testkit";
    private static final String[][] STORES = {{"autosecret.AutopilotEstimates", "FACTORS"}, {"autosecret.ClearEta", "STORE"},
            {"autoroutes.RouteTimes", "STORE"}, {"autoroutes.RouteTimes", "RUNS"}, {"autoroutes.SecretCoverage", "LEARNED"},
            {"autoroutes.MissedSecrets", "STORE"}, {"autoclear.RoomCosts", "STORE"}};

    private SimForget1231Cases() {
    }

    static void forget(LogicCase c) throws Exception {
        SimSeed.forgetLearned();
        double start = clearSeconds().getDouble(null);
        for (String[] s : STORES) {
            Object store = Mod.field(s[0], s[1]);
            store.getClass().getMethod("add", String.class, double.class).invoke(store, KEY, 7.0);
            c.eq(s[0] + "." + s[1] + " learned", 7.0, median(store));
        }
        clearSeconds().setDouble(null, 5.5);
        String insta = "autosecret.InstaClearTracker";
        Mod.staticCall(insta, "testAdd", KEY, "from=0,0;land=0,0,0", "INSTA", 50L);
        c.eq("the insta entry is there", true, String.join("\n", (List<String>) Mod.staticCall(insta, "testSummaryLines")).contains(KEY));

        SimSeed.forgetLearned();
        for (String[] s : STORES) {
            c.eq(s[0] + "." + s[1] + " forgot", null, median(Mod.field(s[0], s[1])));
        }
        c.eq("the mean clear time is the starting figure", start, clearSeconds().getDouble(null));
        c.eq("the insta entry is gone", false, String.join("\n", (List<String>) Mod.staticCall(insta, "testSummaryLines")).contains(KEY));
    }

    private static Double median(Object store) throws ReflectiveOperationException {
        double[] m = (double[]) store.getClass().getMethod("median", String.class).invoke(store, KEY);
        return m == null ? null : m[0];
    }

    private static java.lang.reflect.Field clearSeconds() throws ReflectiveOperationException {
        java.lang.reflect.Field f = Class.forName("com.killer560.hub.autosecret.Autopilot").getDeclaredField("clearSeconds");
        f.setAccessible(true);
        return f;
    }
}
