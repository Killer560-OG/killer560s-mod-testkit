package dev.testkit.gametest.logic;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

/**
 * autopilot-userstop-1224 (his 12-24 runs): a stop mid-room was logged "done" and learned as the room's time (Ice Path
 * 10.0 s, Slime 19.3 s with 20 s of it in his inventory). A stop must count and teach nothing; a normal end still does both.
 */
final class ApUserStop1224Cases {
    private static final String AP = "autosecret.Autopilot";
    private static final String EST = "autosecret.AutopilotEstimates";
    private static final String P = "autosecret.AutopilotPlanner";

    private ApUserStop1224Cases() {
    }

    private static int number(String field) {
        return (Integer) Mod.field(AP, field);
    }

    private static int samples(String key) {
        return (Integer) Mod.call(Mod.field(EST, "FACTORS"), "count", key);
    }

    /** A clear of {@code room} under way for 19 s. */
    private static void begin(String room) throws Exception {
        Object c = Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class,
                        double.class, boolean.class, int.class)
                .newInstance(Mod.enumValue(P + "$Kind", "CLEAR"), room, 1.0, 5.0, false, -1);
        Mod.setField(AP, "current", c);
        Mod.setField(AP, "currentStartMs", System.currentTimeMillis() - 19_000);
    }

    private static boolean said(long mark, String what) {
        return LogTap.since(mark).stream().anyMatch(l -> l.contains("[Autopilot] " + what));
    }

    static void userStop(LogicCase c) throws Exception {
        Mod.staticCall(EST, "resetForTest");
        String stopped = "ZzStopped" + System.nanoTime();
        int done = number("actionsDone");
        int learned = number("clearsLearned");
        begin(stopped);
        long mark = LogTap.mark();
        Mod.staticCall(AP, "onStopped");
        c.check("the stopped clear is closed", Mod.field(AP, "current") == null, "still current");
        c.check("and not logged done", !said(mark, "done CLEAR " + stopped), "logged done");
        c.check("but left mid-way", said(mark, "left mid-way: CLEAR " + stopped), "no left mid-way line");
        c.eq("not counted as a done action", done, number("actionsDone"));
        c.eq("no clear time learned", learned, number("clearsLearned"));
        c.eq("no estimate sample for the room", 0, samples("CLEAR:" + stopped));

        String ended = "ZzEnded" + System.nanoTime();
        begin(ended);
        mark = LogTap.mark();
        Mod.staticCall(AP, "closeAction");
        c.check("a normal end is logged done", said(mark, "done CLEAR " + ended), "no done line");
        c.eq("counted", done + 1, number("actionsDone"));
        c.eq("its clear time learned", learned + 1, number("clearsLearned"));
        c.eq("and one estimate sample", 1, samples("CLEAR:" + ended));

        String givenUp = "ZzGivenUp" + System.nanoTime();
        begin(givenUp);
        Mod.staticCall(AP, "noteNotDone");
        Mod.staticCall(AP, "closeAction");
        c.eq("a clear given up is not counted", done + 1, number("actionsDone"));
        c.eq("and teaches nothing", 0, samples("CLEAR:" + givenUp));
        Mod.staticCall(EST, "resetForTest");
    }
}
