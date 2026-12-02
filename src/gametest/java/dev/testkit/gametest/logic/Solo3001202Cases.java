package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.List;

/**
 * 1202-logic-ap-solo300-noblood (killer560, 2026-12-02: "solo 300 is just getting 300 score as fast as possible. It does not
 * need to factor blood camp if I wanted it to factor blood camp, I would put it on blood first mode"), pure, both jars:
 * Solo 300 never weighs the blood door, its key or the Watcher ({@code Autopilot.bloodInPlan}, read by the planner's blood
 * door step, the dropped blood key and the end), Blood First does, and the other modes are as they were. 141-sim-autopilot
 * checks the same on a floor.
 */
final class Solo3001202Cases {
    private static final String P = "autosecret.AutopilotPlanner";
    private static final String MODE = "autosecret.AutoSecretConfig$Mode";

    private Solo3001202Cases() {
    }

    static void noBlood(LogicCase c) throws Exception {
        if (java.util.Arrays.stream(Mod.cls("autosecret.Autopilot").getDeclaredMethods())
                .noneMatch(m -> m.getName().equals("bloodInPlan"))) {
            c.check("Solo 300 has a rule leaving blood out (Autopilot.bloodInPlan)", false, "missing: it plans around the Watcher");
            return;
        }
        c.check("Solo 300 leaves blood out", !in("SOLO_300", false), "");
        c.check("Solo 300 with Blood First counts it", in("SOLO_300", true), "");
        for (String m : List.of("CLEAR_THEN_SECRET", "SECRET_THEN_CLEAR", "PARTY_SECRETS")) {
            c.check(m + " as before", in(m, false) && in(m, true), "");
        }
        c.check("the blood key room is never moved to the front for the Watcher (bloodKeyFirst is gone)",
                java.util.Arrays.stream(Mod.cls(P).getDeclaredMethods()).noneMatch(m -> m.getName().equals("bloodKeyFirst")), "");
        // Blood First still goes to blood first: the rush path's first room before a nearer room off it.
        Object off = cand("Off", 1.0, -1);
        Object second = cand("Rush2", 2.0, 2);
        Object first = cand("Rush1", 9.0, 1);
        Object pick = Mod.call(Mod.staticCall(P, "chooseBloodFirst", List.of(off, second, first)), "pick");
        c.check("Blood First clears the rush path in order, not the nearest room", "Rush1".equals(Mod.call(pick, "room")),
                String.valueOf(Mod.call(pick, "room")));
    }

    private static boolean in(String mode, boolean bloodFirst) throws Exception {
        return (Boolean) Mod.staticCall("autosecret.Autopilot", "bloodInPlan", Mod.enumValue(MODE, mode), bloodFirst);
    }

    private static Object cand(String room, double seconds, int rush) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", "CLEAR"), room, 3.9, seconds, false, rush);
    }
}
