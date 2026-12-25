package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;

/**
 * "1222-logic-water-precision" (water-precision-slider-1222): Water Board Solver's Timing Precision, how many ticks (0 to 8)
 * a timed click may be off in the Optimized Solutions.
 * <ul>
 *   <li>The setting: 8 in a new file, kept in 0 to 8, still there after a save and a load, and 8 is what counts while
 *       Optimized Solutions is off. The solutions of every step are 1223-logic-water-boards' to judge.</li>
 *   <li>A plan made at a step for water that is running or at rest finishes the board and has the same room and the walks, its
 *       first click no sooner than asked for.</li>
 *   <li>Looking at the running water every 5 ticks, the planner never calls the clicks left of a fast set lost while each one
 *       comes at its time, and does call them lost before the water rests in every flow that one click 1 to 6 ticks later than the step
 *       makes fail (steps 0, 1 and 3 on boards 0 and 1).</li>
 * </ul>
 */
public class WaterPrecision1222LogicTests implements FabricClientGameTest {
    private static final String NAME = "1222-logic-water-precision";
    private static final String CONFIG = "com.killer560.hub.puzzlesolvers.WaterSolverConfig";
    private static final String FEATURE = "com.killer560.hub.puzzlesolvers.WaterSolverFeature";
    private static final int WIDEST = WaterBoards1223LogicTests.WIDEST;
    private static final int LEAD = 24;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        try {
            setting(problems);
            running(problems);
            looks(problems);
        } catch (Throwable t) {
            problems.add("threw: " + t + (t.getCause() == null ? "" : " / " + t.getCause()));
        }
        for (String p : problems) {
            System.out.println("[" + NAME + "] FAIL: " + p);
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private void setting(List<String> problems) throws ReflectiveOperationException {
        Method tolerance = Class.forName(FEATURE).getMethod("tolerance");
        Object cfg = ModUnderTest.config(CONFIG);
        boolean optimized = ModUnderTest.getBoolean(cfg, "isOptimizedPath");
        int fresh = ModUnderTest.getInt(cfg, "getPrecisionTicks");
        if (fresh != WIDEST) problems.add("Timing Precision is " + fresh + " ticks in a new file (want " + WIDEST + ")");
        for (int[] c : new int[][]{{3, 3}, {0, 0}, {40, WIDEST}, {-2, 0}, {5, 5}}) {
            cfg = ModUnderTest.config(CONFIG);
            ModUnderTest.set(cfg, "setOptimizedPath", true);
            ModUnderTest.set(cfg, "setPrecisionTicks", c[0]);
            WaterOneFlow1222LogicTests.inv(cfg, "save");
            Class.forName(CONFIG).getMethod("load").invoke(null);
            cfg = ModUnderTest.config(CONFIG);
            int kept = ModUnderTest.getInt(cfg, "getPrecisionTicks");
            int on = (Integer) tolerance.invoke(null);
            ModUnderTest.set(cfg, "setOptimizedPath", false);
            int off = (Integer) tolerance.invoke(null);
            if (kept != c[1] || on != c[1] || off != WIDEST || ModUnderTest.getInt(cfg, "getPrecisionTicks") != c[1]) {
                problems.add("Timing Precision set to " + c[0] + " ticks: " + kept + " after a save and a load, solved for " + on
                        + " with Optimized Solutions on and " + off + " with it off (want " + c[1] + ", " + c[1] + ", " + WIDEST + ")");
            }
        }
        ModUnderTest.set(cfg, "setOptimizedPath", optimized);
        ModUnderTest.set(cfg, "setPrecisionTicks", fresh);
        WaterOneFlow1222LogicTests.inv(cfg, "save");
    }

    /** The mod's planner with a search that ends after {@code checks} looks at the clock. */
    private static Object planner(int tolerance, int[][] gap, int checks) throws ReflectiveOperationException {
        int[] n = {0};
        BooleanSupplier stop = () -> ++n[0] > checks;
        return Class.forName(WaterOneFlow1222LogicTests.PLANNER)
                .getConstructor(int[].class, int[][].class, long.class, BooleanSupplier.class, boolean.class, int.class)
                .newInstance(WaterOneFlow1222LogicTests.OUTLETS, gap, Long.MAX_VALUE, stop, false, tolerance);
    }

    /** The shifts of the clicks from {@code from} on by {@code by} ticks that break the solution: each alone both ways, all late, all early, alternating both ways. */
    private static List<String> broken(WaterBoards1223LogicTests.Water start, int shut, WaterBoards1223LogicTests.Clicks clicks, int from, int by) {
        List<String> out = new ArrayList<>();
        int[] lever = clicks.lever();
        int n = lever.length - from;
        for (int which = -4; which < 2 * n; which++) {
            if (n == 0) break;
            long[] t = clicks.at().clone();
            long floor = -1;
            for (int k = 0; k < t.length; k++) {
                int i = k - from;
                int shift = i < 0 ? 0 : which == -1 ? by : which == -2 ? -by : which < 0 ? (i + which & 1) == 0 ? by : -by
                        : which / 2 != i ? 0 : (which & 1) == 0 ? by : -by;
                floor = t[k] = Math.max(floor + 1, t[k] + shift);
            }
            if (WaterBoards1223LogicTests.done(start, shut, new WaterBoards1223LogicTests.Clicks(lever, t, clicks.water())) < 0) {
                out.add(which == -1 ? "all " + by + " late" : which == -2 ? "all " + by + " early" : which < 0 ? "alternating by " + by
                        : "click " + (from + which / 2 + 1) + " " + by + ((which & 1) == 0 ? " late" : " early"));
            }
        }
        return out;
    }

    private record Read(String where, int tolerance, int shut, long lead, int[][] gap, WaterBoards1223LogicTests.Water water,
            Object planner) {
    }

    /**
     * Plans for the board reads of his run and the sim's, each at one of the steps 0, 2, 4 and 6. A plan ends after a fixed
     * number of looks at the clock, not after a time, and has its own planner and model: they are made side by side.
     */
    private static void running(List<String> problems) throws Exception {
        int planned = 0;
        int full = 0;
        List<Read> reads = new ArrayList<>();
        for (String file : new String[]{"hisboard3", "simboard0"}) {
            int[][] gates = new int[7][];
            for (WaterOneFlow1222LogicTests.Dump d : WaterOneFlow1222LogicTests.read("water-" + file + "-1222.txt", gates)) {
                int t = reads.size() % 4 * 2;
                WaterBoards1223LogicTests.Water m = new WaterBoards1223LogicTests.Water(WaterOneFlow1222LogicTests.model(d, gates));
                reads.add(new Read(file + " plan " + d.plan() + " at " + t + " ticks", t, d.shut(), m.busy() ? LEAD : 10,
                        WaterBoards1223LogicTests.gaps(t), m, planner(t, WaterBoards1223LogicTests.gaps(t), 40_000)));
            }
        }
        int n = reads.size();
        ExecutorService pool = Executors.newFixedThreadPool(Math.clamp(Runtime.getRuntime().availableProcessors() / 4, 1, 8));
        try {
            List<Future<Object>> plans = new ArrayList<>();
            for (Read r : reads) {
                plans.add(pool.submit(() -> WaterOneFlow1222LogicTests.inv(r.planner(), "plan", r.water().model, r.shut(), r.lead(), List.of())));
            }
            for (int i = 0; i < n; i++) {
                Read r = reads.get(i);
                Object p = plans.get(i).get();
                String where = r.where();
                int t = r.tolerance();
                long lead = r.lead();
                List<?> clicks = (List<?>) WaterOneFlow1222LogicTests.inv(p, "clicks");
                if (!(Boolean) WaterOneFlow1222LogicTests.inv(p, "ok")) {
                    problems.add(where + ": no whole plan");
                    continue;
                }
                if (clicks.isEmpty()) continue; // the water finishes it by itself
                planned++;
                WaterBoards1223LogicTests.Clicks made = WaterBoards1223LogicTests.Clicks.of(clicks);
                if (made.at()[0] < lead) problems.add(where + ": the first click is " + made.at()[0] + " ticks after the read (want " + lead + ")");
                for (String w : made.shortWalks(r.gap())) problems.add(where + ": " + w);
                if (WaterBoards1223LogicTests.done(r.water(), r.shut(), made) < 0) problems.add(where + ": its clicks do not open the doors: " + clicks);
                int margin = (Integer) WaterOneFlow1222LogicTests.inv(p, "margin");
                if (margin < t) continue; // found no clicks with that much room in the time: it says so in chat
                full++;
                int from = (Integer) WaterOneFlow1222LogicTests.inv(p, "timedFrom");
                for (int by = 1; by <= t; by++) {
                    List<String> broken = broken(r.water(), r.shut(), made, from, by);
                    if (!broken.isEmpty()) problems.add(where + ": not solved with " + broken + ": " + clicks);
                }
            }
        } finally {
            pool.shutdownNow();
        }
        System.out.println("[" + NAME + "] running water: " + n + " board reads, " + planned + " plans, " + full + " with the full room of their step");
        if (n != 65 || planned < 50) problems.add(n + " board reads, " + planned + " plans (want 65 and 50 or more)");
        if (full * 10 < planned * 8) problems.add("only " + full + " of " + planned + " plans have the full room of their step");
    }

    /** The fast sets of two boards with every click at its time and with one a tick later than the step: which flows the planner calls lost, and when. */
    private static void looks(List<String> problems) throws Exception {
        for (int t : new int[]{0, 1, 3}) {
            Object planner = planner(t, WaterBoards1223LogicTests.gaps(t), 1);
            int good = 0;
            int failing = 0;
            long wait = 0;
            for (int board = 0; board < 2; board++) {
                WaterBoards1223LogicTests.Water still = WaterBoards1223LogicTests.start(WaterBoards1223LogicTests.boards()[board], 0);
                for (String wool : WaterBoards1223LogicTests.wools()) {
                    String where = "board " + board + " wool " + wool + " at " + t + " ticks";
                    int shut = WaterBoards1223LogicTests.shut(wool);
                    WaterBoards1223LogicTests.Clicks clicks = WaterBoards1223LogicTests.bundled(t, board, wool, -1);
                    long said = calledLost(planner, still, shut, clicks, clicks.at());
                    if (said >= 0) problems.add(where + ": called lost at tick " + said + " with every click at its time");
                    good++;
                    long[] at = clicks.at();
                    for (int k = clicks.water() + 1; k < at.length; k++) for (int late = t + 1; late <= t + 6; late++) {
                        long[] real = at.clone();
                        real[k] += late;
                        if (k + 1 < at.length && real[k] >= at[k + 1]
                                || WaterBoards1223LogicTests.done(still, shut, new WaterBoards1223LogicTests.Clicks(clicks.lever(), real, clicks.water())) >= 0) continue;
                        failing++;
                        said = calledLost(planner, still, shut, clicks, real);
                        if (said < 0) problems.add(where + ": click " + (k + 1) + " " + late + " late loses the board, and the clicks left were never called lost");
                        else wait += said - real[k];
                    }
                }
            }
            System.out.println("[" + NAME + "] looks at " + t + " ticks: " + good + " good flows, " + failing + " lost ones called "
                    + (failing == 0 ? "-" : wait / failing) + " ticks after the late click");
            if (failing < 20 || wait > 30L * failing) problems.add("looks at " + t + " ticks: " + failing + " lost flows, called " + wait + " ticks after the late click in all (want 20 or more, 30 each)");
        }
    }

    /** The tick at which the clicks left are called lost, -1 when they never are: {@code real} is when each click comes. */
    private static long calledLost(Object planner, WaterBoards1223LogicTests.Water start, int shut, WaterBoards1223LogicTests.Clicks clicks, long[] real) throws ReflectiveOperationException {
        Method lost = WaterBoards1223LogicTests.method("WaterReplanner", "lost", start.model.getClass(), int.class, List.class);
        WaterBoards1223LogicTests.Water m = start.copy();
        int doors = shut;
        int wet = m.wet();
        int made = 0;
        for (int now = 0; now < 1200; now++) {
            while (made < real.length && real[made] <= now) m.toggle(clicks.lever()[made++]);
            if (made == real.length && !m.busy()) return -1;
            // The model's own clock runs a tick ahead of this one: it is a read of tick 0 that starts at 1.
            if (now % 5 == 0 && made > clicks.water() && (made == real.length || clicks.at()[made] > now)
                    && (Boolean) WaterBoards1223LogicTests.invoke(lost, planner, m.model, doors, clicks.left(made, 0))) return now;
            m.step();
            int w = m.wet();
            doors ^= w & ~wet;
            wet = w;
        }
        return -1;
    }
}
