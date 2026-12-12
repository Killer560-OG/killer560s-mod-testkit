package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/**
 * 1210-logic-ap3-leap-quiet (mod ap3-auditfix-1210, audit-1210-ap3 item 3): a Leap node's own teleport (his 12-05 log: "Server
 * correction: moved you 37.87 blocks during leap") is not a correction: no chat line, no alarm, no count. Controls: the same
 * packet before the leap was clicked, and during an align, are still reported.
 */
final class Ap3LeapQuiet1210Cases {

    private static final String EX = "ap3.Ap3Executor";
    private static final String NODE = "com.killer560.hub.ap3.Ap3Node";
    private static final String TYPE = NODE + "$Type";

    private Ap3LeapQuiet1210Cases() {
    }

    private static int reports() {
        return ((Number) Mod.staticCall("util.ServerCorrections", "reports")).intValue();
    }

    private static Object node(String type) {
        return R.construct("ap3.Ap3Node", Mod.enumValue(TYPE, type), 0.5, 120.0, 0.5, 0f, 0f);
    }

    /** Reports drawn by one 37.87-block server move with this node active in step CONFIRM. */
    private static int movesReported(String type, boolean clicked) {
        long now = System.currentTimeMillis();
        R.set(EX, "activeNode", node(type));
        R.set(EX, "step", Mod.enumValue("com.killer560.hub.ap3.Ap3Executor$Step", "CONFIRM"));
        R.set(EX, "leapStartMs", clicked ? now - 100L : now + 60_000L);
        R.set("fastleap.LeapManager", "lastLeapMs", now);
        int before = reports();
        Mod.staticCall(EX, "onServerPositionPacket", 37.87, 0.0, 0.0);
        return reports() - before;
    }

    static void leapQuiet(LogicCase c) {
        if (!Mod.isCheat()) {
            c.skip("leap teleport", "AP3 is cheat-only");
            return;
        }
        Object node0 = R.get(EX, "activeNode");
        Object step0 = R.get(EX, "step");
        Object start0 = R.get(EX, "leapStartMs");
        Object leap0 = R.get("fastleap.LeapManager", "lastLeapMs");
        try {
            int ownLeap = movesReported("LEAP", true);
            int notClicked = movesReported("LEAP", false);
            int align = movesReported("FAST_ALIGN", false);
            c.note("reports drawn: own leap " + ownLeap + ", leap not clicked yet " + notClicked + ", during an align " + align);
            c.check("the clicked leap's own teleport is not a server correction", ownLeap == 0, ownLeap + " report(s)");
            c.check("a move before the leap was clicked is still reported (control)", notClicked == 1, notClicked + " report(s)");
            c.check("a move during an align is still reported (control)", align == 1, align + " report(s)");
        } finally {
            R.set(EX, "activeNode", node0);
            R.set(EX, "step", step0);
            R.set(EX, "leapStartMs", start0);
            R.set("fastleap.LeapManager", "lastLeapMs", leap0);
        }
    }
}
