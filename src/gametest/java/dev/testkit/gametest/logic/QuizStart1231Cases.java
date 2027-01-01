package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/**
 * 1231-logic-ac-quizstart: only walking into the Quiz is a try at starting it. Trips that found no way there (a live alpha run:
 * two in a row from a pocket while the floor was still being worked out) left the Quiz to the end of the run, where its whole
 * countdown was stood out. Two visits in which Oruo never begins still use the tries up,
 * and a Quiz no trip reaches is left after a few.
 */
final class QuizStart1231Cases {
    private static final String PLAN = "autosecret.QuizPlan";

    private QuizStart1231Cases() {
    }

    static void failedTrips(LogicCase c) throws Exception {
        c.check("premise: Oruo has not begun", !(Boolean) Mod.staticCall("puzzlesolvers.QuizState", "started"), "begun");
        int most = (Integer) Mod.field(PLAN, "MAX_START_TRIES");
        Mod.staticCall(PLAN, "reset");
        try {
            for (int trip = 1; trip <= most + 2; trip++) {
                c.check("trip " + trip + " to the Quiz may go, all before it found no way",
                        (Boolean) Mod.staticCall(PLAN, "tryStart"), "the tries are used up");
                Mod.staticCall(PLAN, "tripFailed", false);
            }
            for (int visit = 1; visit <= most; visit++) {
                c.check("visit " + visit + " may go", (Boolean) Mod.staticCall(PLAN, "tryStart"), "the tries are used up");
            }
            c.check("after " + most + " visits without Oruo the tries are used up", !(Boolean) Mod.staticCall(PLAN, "tryStart"),
                    "another one may go");
            Mod.staticCall(PLAN, "reset");
            int trips = 0;
            while (trips < 20 && !(Boolean) Mod.staticCall(PLAN, "gaveUp")) {
                trips++;
                Mod.staticCall(PLAN, "tryStart");
                Mod.staticCall(PLAN, "tripFailed", false);
            }
            c.check("a Quiz no trip ever reaches is left in the end", trips > most && trips <= 6, trips + " trips");
        } finally {
            Mod.staticCall(PLAN, "reset");
        }
    }
}
