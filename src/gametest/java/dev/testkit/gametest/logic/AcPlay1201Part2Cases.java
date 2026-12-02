package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/**
 * acplay2-1201 (killer560's four Auto Clear runs of 2026-12-01, second part), pure, both jars:
 * <ul>
 *   <li>1201-logic-acplay2-samevisit: a Quiz-gap room still to clear is priced with its clear REPLACING the walk there
 *   (AutoSecretFeature.quizGapTotal), so a room whose clear does not fit the countdown is no longer picked and visited
 *   again later for it (run 3: Quartz Knight, Withermancer, Red Blue).</li>
 *   <li>1201-logic-acplay2-instatrip: a countdown trip stops for an insta clear on the way only with 100 ticks to spare
 *   (the trip back to the Quiz, the gap room's trip).</li>
 *   <li>1201-logic-acplay2-gatebudget: the room-by-room planner is tried 150 ms, not the whole planner timeout, for a trip
 *   through a shut gate (run 2: Entrance to Atlas failed it for 670 ms before the exact search found the way).</li>
 * </ul>
 */
final class AcPlay1201Part2Cases {
    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String EP = "livemap.autoclear.EtherwarpPathfinder";

    private AcPlay1201Part2Cases() {
    }

    private static double total(double[] clear, double there, double work, double back) {
        return ((Number) Mod.staticCall(AS, "quizGapTotalForTest", clear, there, work, back)).doubleValue();
    }

    static void sameVisit(LogicCase c) {
        c.eq("no clear: the walk, the route and the trip back", 150.0, total(null, 30, 80, 40));
        c.eq("a clear replaces the walk there: its trip and clear, the route, the trip back", 180.0,
                total(new double[]{60, 0, 0, 0}, 30, 80, 40));
        // Left 200 with the 20-tick spare: the plain room (Mural, 150) fits, Quartz Knight with its 60-tick clear (180) does
        // not leave the spare, so the countdown goes to Mural instead of a visit that is repeated later for the clear.
        double[] totals = {total(new double[]{60, 0, 0, 0}, 30, 80, 70), total(null, 40, 70, 40)};
        c.eq("Quartz Knight with its clear 210, Mural 150", 210.0, totals[0]);
        int pick = ((Number) Mod.staticCall(AS, "quizGapPickForTest", totals, new int[]{3, 3}, 200L, false)).intValue();
        c.eq("200 ticks left: Mural, not the room whose clear would be late", 1, pick);
    }

    static void instaTrip(LogicCase c) {
        c.check("300 ticks left, the trip back 60: 240 spare, room for an insta clear",
                (Boolean) Mod.staticCall(AS, "quizTripSparesInstaForTest", 240.0), "");
        c.check("exactly 100 spare is enough", (Boolean) Mod.staticCall(AS, "quizTripSparesInstaForTest", 100.0), "");
        c.check("120 ticks left, the trip back 60: 60 spare, no stop (the answer must not be late)",
                !(Boolean) Mod.staticCall(AS, "quizTripSparesInstaForTest", 60.0), "");
        c.check("past the trip back: no stop", !(Boolean) Mod.staticCall(AS, "quizTripSparesInstaForTest", -5.0), "");
    }

    static void gateBudget(LogicCase c) {
        long timeout = 2_500_000_000L;
        long gate = ((Number) Mod.staticCall(EP, "legacyBudgetNanos", timeout, true)).longValue();
        long open = ((Number) Mod.staticCall(EP, "legacyBudgetNanos", timeout, false)).longValue();
        c.eq("a gate trip: room by room for 150 ms", 150_000_000L, gate);
        c.eq("no gate: the planner's own timeout", timeout, open);
        long tiny = ((Number) Mod.staticCall(EP, "legacyBudgetNanos", 100_000_000L, true)).longValue();
        c.eq("a timeout under 150 ms is kept", 100_000_000L, tiny);
    }
}
