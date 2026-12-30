package dev.testkit.gametest.logic;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

/**
 * 1225-logic-ap-paused-mark: an action marked paused or given up and then dropped (Hide When Low, a drain that left for
 * the Quiz, a new run) must not hand that mark to the next action: the next one ends done, counted and learned from.
 * <p>1230-logic-ap-laststep: the closing visit for the prince's tomb or a crypt is a CLEAR by name, priced at a flat 30 s. It
 * ends in under a second, which taught the room's clear a tenth of its cost (his 07:32 and 07:50 runs of 12-30: Altar, Pipes,
 * Diagonal) and pulled the mean clear time down. It teaches neither; a real clear right after it still teaches both.
 */
final class ApPaused1225Cases {
    private static final String AP = "autosecret.Autopilot";
    private static final String EST = "autosecret.AutopilotEstimates";
    private static final String P = "autosecret.AutopilotPlanner";

    private ApPaused1225Cases() {
    }

    /** A clear of {@code room} under way for 19 s. */
    private static void begin(String room) throws Exception {
        Object c = Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class,
                        double.class, boolean.class, int.class)
                .newInstance(Mod.enumValue(P + "$Kind", "CLEAR"), room, 1.0, 5.0, false, -1);
        Mod.setField(AP, "current", c);
        Mod.setField(AP, "currentStartMs", System.currentTimeMillis() - 19_000);
    }

    static void lastStep(LogicCase c) throws Exception {
        Mod.staticCall(EST, "resetForTest");
        Mod.staticCall(AP, "reset");
        for (boolean last : new boolean[]{true, false}) {
            String room = "ZzLast" + System.nanoTime();
            Object v = Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                    boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", "CLEAR"), room, 1.0, last ? 30.0 : 3.0, false, -1);
            Mod.setField(AP, "current", v);
            Mod.setField(AP, "currentStartMs", System.currentTimeMillis() - 800);
            if (last && java.util.Arrays.stream(Mod.cls(AP).getDeclaredFields()).anyMatch(f -> f.getName().equals("lastStep"))) {
                Mod.setField(AP, "lastStep", v);
            }
            int clears = (Integer) Mod.field(AP, "clearsLearned");
            int done = (Integer) Mod.field(AP, "actionsDone");
            Mod.staticCall(AP, "closeAction");
            String what = last ? "the closing visit: " : "a real clear after it: ";
            c.eq(what + "counted as done", done + 1, (Integer) Mod.field(AP, "actionsDone"));
            c.eq(what + "samples for the room's clear", last ? 0 : 1, (Integer) Mod.call(Mod.field(EST, "FACTORS"), "count", "CLEAR:" + room));
            c.eq(what + "samples for the mean clear", clears + (last ? 0 : 1), (Integer) Mod.field(AP, "clearsLearned"));
        }
        Mod.staticCall(EST, "resetForTest");
    }

    static void dropped(LogicCase c) throws Exception {
        Mod.staticCall(EST, "resetForTest");
        for (String how : new String[]{"given up, then dropped", "paused, then a new run"}) {
            boolean drop = how.startsWith("given up");
            begin("ZzFirst" + System.nanoTime());
            Mod.staticCall(AP, drop ? "noteNotDone" : "notePaused");
            c.check(how + ": the first action carries the mark", (Boolean) Mod.field(AP, "currentPaused"), "not marked");
            if (drop) {
                Mod.staticCall(AP, "dropCurrent", "test");
            } else {
                Mod.staticCall(AP, "reset");
            }
            c.check(how + ": the first action is gone", Mod.field(AP, "current") == null, "still current");
            String room = "ZzNext" + System.nanoTime();
            int done = (Integer) Mod.field(AP, "actionsDone");
            begin(room);
            long mark = LogTap.mark();
            Mod.staticCall(AP, "closeAction");
            c.check(how + ": the next action is logged done",
                    LogTap.since(mark).stream().anyMatch(l -> l.contains("[Autopilot] done CLEAR " + room)), "not logged done");
            c.eq(how + ": and counted", done + 1, (Integer) Mod.field(AP, "actionsDone"));
            c.eq(how + ": and learned from", 1, (Integer) Mod.call(Mod.field(EST, "FACTORS"), "count", "CLEAR:" + room));
        }
        Mod.staticCall(EST, "resetForTest");
    }
}
