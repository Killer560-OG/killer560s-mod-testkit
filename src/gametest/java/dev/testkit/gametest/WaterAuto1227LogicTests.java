package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;

/**
 * "1227-logic-water-auto" (waterboard-fastest-1227, killer560 12-27: "the absolute fastest way to get the room done"): the bundled clicks Auto Water
 * Board plays with Etherwarp Reposition, on Hypixel's four boards with every wool, in every rotation of the room.
 * <ul>
 *   <li>They open all five doors for good at their times, and with every timed click a tick late or early.</li>
 *   <li>The auto can make them: a warp is 8 ticks, a spot reaches at most two levers, one lever goes again after 10 ticks.</li>
 *   <li>None of them needs water that is at an outlet for less than {@link #STAY} ticks: 5 ticks of it moved no door on Hypixel (12-28, board 0 wool
 *       014), 9.8 always did. The water model says the same of 5.</li>
 *   <li>From the first lever to the last door they take at most {@link #MOST} ticks, never more than the usual clicks for it.</li>
 * </ul>
 */
public class WaterAuto1227LogicTests implements FabricClientGameTest {
    private static final String NAME = "1227-logic-water-auto";
    /** The mod's number for the auto's own solutions. */
    private static final int AUTO = -1;
    /** The mod's tolerance for it without Etherwarp Reposition. */
    private static final int USUAL = 6;
    private static final int STAY = 10;
    private static final int WATER = WaterBoards1223LogicTests.WATER;
    private static final int WARP = 8;
    private static final int SAME = 10;
    /** The levers (a bit each) in reach of the two-lever spots: coal 0, gold 1, quartz 2, diamond 3, emerald 4, clay 5, water 6. */
    private static final int[] SPOTS = {1 | 2, 2 | 4, 8 | 16, 16 | 32, 32 | 64, 1 | 64};
    /** Ticks from the first lever to the last door, by board and wool in {@link WaterBoards1223LogicTests#wools}' order. */
    private static final int[][] MOST = {
            {166, 180, 188, 185, 187, 204, 165, 171, 178, 178},
            {212, 206, 211, 200, 206, 196, 215, 222, 215, 206},
            {215, 215, 215, 215, 215, 232, 195, 195, 195, 206},
            {190, 193, 191, 215, 191, 190, 215, 199, 196, 205}
    };

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) return;
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        int sum = 0;
        int usual = 0;
        int faster = 0;
        try {
            lostBoard(problems);
            SplittableRandom random = new SplittableRandom(1227);
            List<String> wools = WaterBoards1223LogicTests.wools();
            for (int b = 0; b < 4; b++) {
                for (int n = 0; n < wools.size(); n++) {
                    String wool = wools.get(n);
                    String where = "board " + b + " wool " + wool;
                    int total = total(b, wool, AUTO, random, problems, where);
                    int one = total(b, wool, USUAL, null, problems, where + " without warps");
                    if (total > MOST[b][n]) problems.add(where + ": " + total + " ticks, want " + MOST[b][n] + " at most");
                    if (total > one) problems.add(where + ": " + total + " ticks, slower than the " + one + " of the usual clicks");
                    if (total < one) faster++;
                    sum += total;
                    usual += one;
                }
            }
        } catch (Throwable t) {
            problems.add("threw: " + t + (t.getCause() == null ? "" : " / " + t.getCause()));
        }
        System.out.println("[" + NAME + "] mean ticks from the first lever to the last door " + sum / 40.0 + ", with the usual clicks " + usual / 40.0
                + "; " + faster + " of 40 boards faster");
        for (String p : problems) System.out.println("[" + NAME + "] FAIL: " + p);
        if (!problems.isEmpty()) throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems.subList(0, Math.min(8, problems.size()))));
        System.out.println("[" + NAME + "] PASS");
    }

    /** Ticks from the first lever to the last door, the slowest rotation; with {@code random} the clicks are checked as the auto's own too. */
    private static int total(int board, String wool, int set, SplittableRandom random, List<String> problems, String where) throws Exception {
        WaterBoards1223LogicTests.Clicks clicks = WaterBoards1223LogicTests.bundled(set, board, wool, -1);
        int shut = WaterBoards1223LogicTests.shut(wool);
        int timed = clicks.lever().length - clicks.water() - 1;
        int before = Integer.MAX_VALUE;
        for (int spot : SPOTS) if ((spot & 1 << WATER) != 0) before = Math.min(before, before(clicks, spot));
        if (random != null && !possible(clicks)) problems.add(where + ": too fast for the auto's warps: " + clicks);
        int last = 0;
        for (int rot = 0; rot < 360; rot += 90) {
            WaterBoards1223LogicTests.Water still = WaterBoards1223LogicTests.start(WaterBoards1223LogicTests.boards()[board], rot);
            int done = WaterBoards1223LogicTests.done(still, shut, clicks);
            if (done < 0) {
                problems.add(where + ", room turned " + rot + ": its clicks do not open the doors: " + clicks);
                continue;
            }
            last = Math.max(last, done - (int) clicks.at()[clicks.water()]);
            if (random == null) continue;
            int stay = shortest(still, clicks);
            if (stay < STAY) problems.add(where + ", room turned " + rot + ": water that is at an outlet for " + stay + " ticks only: " + clicks);
            for (int which = -4; which < 2 * timed; which++) {
                int[] off = new int[timed];
                for (int i = 0; i < timed; i++) {
                    off[i] = which == -1 ? 1 : which == -2 ? -1 : which < 0 ? (i + which & 1) == 0 ? 1 : -1 : which / 2 != i ? 0 : (which & 1) == 0 ? 1 : -1;
                }
                if (WaterBoards1223LogicTests.done(still, shut, clicks.moved(off)) < 0) {
                    problems.add(where + ", room turned " + rot + ": not solved with its timed clicks off by " + Arrays.toString(off) + ": " + clicks);
                }
            }
            int failed = 0;
            for (int i = 0; i < 20; i++) {
                if (WaterBoards1223LogicTests.done(still, shut, clicks.moved(random.ints(timed, -1, 2).toArray())) < 0) failed++;
            }
            if (failed > 3) problems.add(where + ", room turned " + rot + ": " + failed + " of 20 random mixes of clicks a tick off do not finish the board");
        }
        return before + last;
    }

    /** The shortest time in ticks that water is at an outlet when these clicks are played on a copy of {@code start}. */
    private static int shortest(WaterBoards1223LogicTests.Water start, WaterBoards1223LogicTests.Clicks clicks) {
        WaterBoards1223LogicTests.Water m = start.copy();
        int[] since = new int[5];
        int wet = m.wet();
        int out = Integer.MAX_VALUE;
        int k = 0;
        for (int now = 1; now < 1200 && (k < clicks.lever().length || m.busy()); now++) {
            while (k < clicks.lever().length && clicks.at()[k] <= now) m.toggle(clicks.lever()[k++]);
            m.step();
            int w = m.wet();
            for (int c = 0; c < 5; c++) {
                if ((w & ~wet & 1 << c) != 0) since[c] = now;
                if ((wet & ~w & 1 << c) != 0) out = Math.min(out, now - since[c]);
            }
            wet = w;
        }
        return out;
    }

    /** The clicks of the board lost on Hypixel at their ticks there: two doors stayed shut, and the model has to say so. */
    private static void lostBoard(List<String> problems) throws Exception {
        WaterBoards1223LogicTests.Clicks clicks = new WaterBoards1223LogicTests.Clicks(new int[]{WATER, 0, 3, 3, 3, 5, 5, 4},
                new long[]{10, 54, 75, 85, 101, 119, 138, 156}, 0);
        Object planner = WaterBoards1223LogicTests.planner(WaterBoards1223LogicTests.gaps(USUAL));
        for (int rot = 0; rot < 360; rot += 90) {
            WaterBoards1223LogicTests.Water still = WaterBoards1223LogicTests.start(WaterBoards1223LogicTests.boards()[0], rot);
            long said = (Long) WaterBoards1223LogicTests.invoke(WaterBoards1223LogicTests.method("WaterReplanner", "done", still.model.getClass(), int.class, List.class),
                    planner, still.model, WaterBoards1223LogicTests.shut("014"), clicks.list());
            if (said >= 0) problems.add("the clicks of the board lost on Hypixel (0, wool 014), room turned " + rot + ", are called good: done at " + said);
        }
    }

    /** Fewest ticks to set the levers before the water, the water opened from {@code spot}: a warp (7 ticks) between spots, one tick on one. */
    private static int before(WaterBoards1223LogicTests.Clicks clicks, int spot) {
        int levers = 0;
        for (int k = 0; k < clicks.water(); k++) levers |= 1 << clicks.lever()[k];
        int best = Integer.MAX_VALUE;
        for (int some = 0; some < 1 << SPOTS.length; some++) { // which other spots he stands on
            int reach = spot;
            for (int s = 0; s < SPOTS.length; s++) if ((some & 1 << s) != 0) reach |= SPOTS[s];
            if ((levers & ~reach) == 0) best = Math.min(best, 7 * Integer.bitCount(some));
        }
        return best + Math.max(0, clicks.water() - best / 7);
    }

    /** Whether warps of {@link #WARP} ticks and spots of two levers allow the timed clicks. */
    private static boolean possible(WaterBoards1223LogicTests.Clicks c) {
        for (int first : SPOTS) {
            if ((first & 1 << WATER) == 0) continue;
            int reach = first;
            long[] seen = new long[WATER + 1];
            Arrays.fill(seen, -100);
            boolean ok = true;
            for (int k = c.water() + 1; ok && k < c.lever().length; k++) {
                int bit = 1 << c.lever()[k];
                long gap = c.at()[k] - c.at()[k - 1];
                if (c.at()[k] - seen[c.lever()[k]] < SAME) ok = false;
                if (gap >= WARP) reach = all(bit);
                else if (gap < 1 || (reach & bit) == 0) ok = false;
                else reach = narrowed(reach, c.lever()[k - 1], bit);
                seen[c.lever()[k]] = c.at()[k];
            }
            if (ok) return true;
        }
        return false;
    }

    /** Every lever that some spot reaches together with {@code bit}. */
    private static int all(int bit) {
        int out = bit;
        for (int spot : SPOTS) if ((spot & bit) != 0) out |= spot;
        return out;
    }

    /** The levers in reach of the spot that has both the lever clicked before and {@code bit}. */
    private static int narrowed(int reach, int before, int bit) {
        return (1 << before) == bit ? reach : 1 << before | bit;
    }
}
