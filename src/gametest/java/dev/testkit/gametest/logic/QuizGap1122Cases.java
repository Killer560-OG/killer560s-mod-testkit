package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/**
 * 1122-logic-quizgap-pick (mod ap-quizfill-1122): which room Dungeons Autopilot fills a Quiz countdown with, on the round
 * trips (there + route + back) his 11-22 F7 logged. At 20:03:21 (94 ticks to question 2) Steps' 79 was "too long" for the
 * 20-tick spare, at 20:03:29 (86 to question 3) Duncan's 95 was over by 9, and both times it went back and stood 83 and 73
 * ticks at the Quiz. Now: a room that fits with the spare is still chosen as before (most unfound, then quickest); with none,
 * the longest that still keeps 10 ticks in hand is taken instead of standing there; past that (quiz-early-1126, his 11-23
 * "rather it get back a second late than a second early ... no time limit"), the least late one.
 */
public final class QuizGap1122Cases {

    private static final String AS = "autosecret.AutoSecretFeature";

    private QuizGap1122Cases() {
    }

    private static int pick(double[] totals, int[] unfound, long left, boolean loose) {
        return ((Number) Mod.staticCall(AS, "quizGapPickForTest", totals, unfound, left, loose)).intValue();
    }

    static void pick(LogicCase c) {
        // 20:03:19, 138 ticks to question 2: Bridges, Atlas, Big Red Flag, Mines, Steps, Duncan, Archway, New Trap.
        double[] q2a = {192, 173, 106, 320, 87, 95, 130, 146};
        int[] u2a = {6, 6, 2, 10, 1, 1, 3, 3};
        c.eq("138 left: Big Red Flag (fits with the spare, most unfound) as his run picked", 2, pick(q2a, u2a, 138, false));
        // 20:03:21, 94 ticks: Bridges, Atlas, Mines, Steps, Duncan, Archway, New Trap.
        double[] q2 = {206, 185, 324, 79, 109, 146, 152};
        int[] u2 = {6, 6, 10, 1, 1, 3, 3};
        c.eq("94 left: nothing fits with the 20-tick spare", -1, pick(q2, u2, 94, false));
        c.eq("94 left: Steps (79) is taken rather than standing 83 ticks at the Quiz", 3, pick(q2, u2, 94, true));
        // 20:03:29, 86 ticks: Bridges, Atlas, Mines, Duncan, Archway, New Trap.
        double[] q3 = {196, 181, 320, 95, 142, 146};
        int[] u3 = {6, 6, 10, 1, 3, 3};
        c.eq("86 left: nothing fits with the spare", -1, pick(q3, u3, 86, false));
        c.eq("86 left: Duncan (95, 9 late) is taken rather than standing 73 ticks at the Quiz", 3, pick(q3, u3, 86, true));
        // The loose pick still keeps half the spare (10 ticks): 1017 sim 11-22, an exact 95-of-95 fit came back 22 late.
        c.eq("95 left, nothing keeps 10 ticks: the least late (95) rather than standing", 1,
                pick(new double[]{120, 95}, new int[]{4, 1}, 95, true));
        c.eq("the longest that keeps 10 ticks wins", 1,
                pick(new double[]{115, 102, 98}, new int[]{9, 1, 1}, 120, true));
        // His 11-26 3:56 PM run (quiz-early-1126): 110 ticks to question 1, Mural 102 "(too long)" for the 10-tick spare, then
        // 95 ticks stood at the Quiz. Stairs, Mines, Redstone Crypt, Slime, Sarcophagus, Grass Ruin, Mural, Hallway.
        double[] a2 = {176, 533, 220, 248, 179, 228, 102, 237};
        int[] ua2 = {2, 5, 2, 3, 2, 3, 1, 3};
        c.eq("11-26 110 left: nothing in time", -1, pick(a2, ua2, 110, false));
        c.eq("11-26 110 left: Mural (8 late) rather than 95 ticks at the Quiz", 6, pick(a2, ua2, 110, true));
        // 15:58:50, 94 ticks to question 2, then 69 stood: Crypt, Skull, Leaves, Pit, Wizard.
        double[] b3 = {300, 108, 102, 266, 173};
        int[] ub3 = {4, 2, 2, 3, 3};
        c.eq("11-26 94 left: Leaves (8 late) rather than 69 ticks at the Quiz", 2, pick(b3, ub3, 94, true));
    }
}
