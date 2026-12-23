package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

/**
 * "1222-logic-water-precision" (water-precision-slider-1222): Water Board Solver's Timing Precision, how many ticks (0 to 8)
 * a timed click may be off in the Optimized Solutions.
 * <ul>
 *   <li>The setting: 8 in a new file, kept in 0 to 8, still there after a save and a load, and 8 is what counts while
 *       Optimized Solutions is off.</li>
 *   <li>8 is exactly how it was: the two bundled sets are the same numbers (by hash), the walks between levers are the same,
 *       and the planner gives the 85 plans of the jar before (testkit-logic/water-today-1222.txt: every wool set of boards 0
 *       and 3, and the 65 board reads of water-oneflow-replan-1222), with its search cut by count, not by time.</li>
 *   <li>Every step under 8 has clicks for every wool set of boards 0 and 3 that open all five doors in the water model at
 *       their times and with the timed clicks 1 to that many ticks off (each alone both ways, all late, all early,
 *       alternating, and 40 times each by a random number), leave the walk between two levers its time, and take no longer
 *       than the next wider step's, the widest no longer than the usual plan (where that has the room of 8). A step may keep
 *       the usual clicks nothing faster was found for: those have neither the walks nor the random room. The model is stepped
 *       by this case, not by the planner. At one tick more than the step at least one of its sets fails.</li>
 *   <li>Given the widest step's plan of the same board as well (as the solver does for a board with no bundled fast set), a
 *       search at steps 2, 5 and 7 that had little time gives one with the room of its step that is no slower than
 *       either, for every wool set of boards 0 and 3; its own plan leaves every walk its time, the one from the water lever too.</li>
 *   <li>A plan made at a step for water that is running or at rest finishes the board and has the same room and the walks, its
 *       first click no sooner than asked for.</li>
 *   <li>Looking at the running water every 5 ticks, the planner never calls the clicks left of a fast set lost while each one
 *       comes at its time, and does call them lost before the water rests in every flow that one click 1 to 6 ticks later than the step
 *       makes fail (steps 0, 1 and 3 on board 0).</li>
 * </ul>
 */
public class WaterPrecision1222LogicTests implements FabricClientGameTest {
    private static final String NAME = "1222-logic-water-precision";
    private static final String CONFIG = "com.killer560.hub.puzzlesolvers.WaterSolverConfig";
    private static final String BOARDS = "com.killer560.hub.puzzlesolvers.WaterBoards";
    private static final String FEATURE = "com.killer560.hub.puzzlesolvers.WaterSolverFeature";
    private static final int WIDEST = 8;
    private static final int WATER = 6;
    private static final int LEAD = 24;
    /** The bundled "false" and "true" sets of the jar before, one "set/board/wool/lever=[times]" line each, sorted. */
    private static final String SETS_SHA = "fa3a1c05c5f95b1db8736bbe07ca89f41a92b176e90462022724341c9f064a7b";

    /** The plans of the jar before, by "still0 012" for a wool set or "his3 1 1" for a board read. */
    private final Map<String, String> before = new HashMap<>();
    private Method step;
    private Method busy;
    private Method toggle;
    private Method copy;
    private Field kind;

    private Object invoke(Method m, Object target, Object... args) {
        try {
            return m.invoke(target, args);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(m + " failed: " + e.getCause(), e);
        }
    }

    private static Method method(String cls, String name, Class<?>... types) throws ReflectiveOperationException {
        Method m = Class.forName(cls).getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m;
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        try {
            step = method(WaterOneFlow1222LogicTests.MODEL, "step");
            busy = method(WaterOneFlow1222LogicTests.MODEL, "busy");
            toggle = method(WaterOneFlow1222LogicTests.MODEL, "toggle", int.class, int.class);
            copy = method(WaterOneFlow1222LogicTests.MODEL, "copy");
            kind = Class.forName(WaterOneFlow1222LogicTests.MODEL).getDeclaredField("kind");
            kind.setAccessible(true);
            setting(problems);
            usual(problems);
            for (int board : new int[]{0, 3}) steps(board, problems);
            beside(problems);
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
        Method tolerance = method(FEATURE, "tolerance");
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

    private static final int[][] LEVER_XZ = {{20, 10}, {20, 15}, {20, 20}, {10, 20}, {10, 15}, {10, 10}, {15, 5}};

    private static int[][] gaps(int tolerance) throws ReflectiveOperationException {
        return (int[][]) method(FEATURE, "leverGaps", int.class).invoke(null, tolerance);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, List<Double>> bundled(boolean optimized, int board, String wool) throws ReflectiveOperationException {
        return (Map<String, List<Double>>) method(BOARDS, "bundledSolution", boolean.class, int.class, String.class).invoke(null, optimized, board, wool);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, List<Double>> fast(int tolerance, int board, String wool) throws ReflectiveOperationException {
        return (Map<String, List<Double>>) method(BOARDS, "fastSolution", int.class, int.class, String.class).invoke(null, tolerance, board, wool);
    }

    private static List<String> wools() {
        List<String> out = new ArrayList<>();
        for (int a = 0; a < 5; a++) for (int b = a + 1; b < 5; b++) for (int c = b + 1; c < 5; c++) out.add("" + a + b + c);
        return out;
    }

    private static int shut(String wool) {
        int mask = 0;
        for (char c : wool.toCharArray()) mask |= 1 << (c - '0');
        return mask;
    }

    /** At the widest step everything is as in the jar before: the sets, the walks and the plans. */
    private void usual(List<String> problems) throws Exception {
        Method solution = method(BOARDS, "solution", boolean.class, int.class, int.class, String.class);
        StringBuilder all = new StringBuilder();
        int sets = 0;
        for (boolean optimized : new boolean[]{false, true}) {
            for (int board = 0; board < 4; board++) {
                for (String wool : wools()) {
                    Map<String, List<Double>> set = bundled(optimized, board, wool);
                    if (set == null) continue;
                    sets++;
                    for (Map.Entry<String, List<Double>> e : new TreeMap<>(set).entrySet()) {
                        all.append(optimized).append('/').append(board).append('/').append(wool).append('/').append(e.getKey()).append('=').append(e.getValue()).append('\n');
                    }
                    if (fast(WIDEST, board, wool) != null) problems.add("board " + board + " " + wool + ": a fast set is used at the widest step");
                    if (solution.invoke(null, optimized, WIDEST, board, wool) != set) problems.add("board " + board + " " + wool + ": the widest step does not give the usual set");
                }
            }
        }
        String sha = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(all.toString().getBytes(StandardCharsets.UTF_8)));
        if (sets != 80 || !sha.equals(SETS_SHA)) problems.add("the usual bundled sets changed: " + sets + " sets, " + sha);
        int[][] gap = gaps(WIDEST);
        for (int a = 0; a < 7; a++) {
            for (int b = 0; b < 7; b++) {
                double dist = Math.hypot(LEVER_XZ[a][0] - LEVER_XZ[b][0], LEVER_XZ[a][1] - LEVER_XZ[b][1]);
                int want = 10 + 3 * (int) Math.ceil(Math.max(0, dist - 4));
                if (gap[a][b] != want) problems.add("the walk from lever " + a + " to " + b + " at the widest step is " + gap[a][b] + " ticks (was " + want + ")");
            }
        }
        int lines = 0; // three board reads of the sim are in there twice
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                WaterPrecision1222LogicTests.class.getResourceAsStream("/testkit-logic/water-today-1222.txt"), StandardCharsets.UTF_8))) {
            for (String l = in.readLine(); l != null; l = in.readLine()) {
                if (!l.contains(" | ")) continue;
                lines++;
                before.put(l.substring(0, l.indexOf(" | ")), l.substring(l.indexOf(" | ") + 3).trim());
            }
        }
        Method stillSeed = method(FEATURE, "stillSeed", Map.class, int[][].class);
        Method byLever = method(BOARDS, "byLever", Map.class);
        int same = 0;
        for (int board : new int[]{0, 3}) {
            int[][] gates = new int[7][];
            Object still = WaterOneFlow1222LogicTests.model(WaterOneFlow1222LogicTests.read("water-still" + board + "-1222.txt", gates).get(0), gates);
            for (String wool : wools()) {
                List<Object> seeds = new ArrayList<>();
                for (boolean optimized : new boolean[]{true, false}) seeds.add(stillSeed.invoke(null, byLever.invoke(null, bundled(optimized, board, wool)), gap));
                same += asBefore("still" + board + " " + wool, before, plan(WIDEST, gap, still, shut(wool), 10, seeds, 4000), problems);
            }
        }
        for (String file : new String[]{"hisboard3", "simboard0"}) {
            int[][] gates = new int[7][];
            for (WaterOneFlow1222LogicTests.Dump d : WaterOneFlow1222LogicTests.read("water-" + file + "-1222.txt", gates)) {
                Object m = WaterOneFlow1222LogicTests.model(d, gates);
                Object p = plan(WIDEST, gap, m, d.shut(), (Boolean) busy.invoke(m) ? LEAD : 10, List.of(), 4000);
                same += asBefore((file.startsWith("his") ? "his3 " : "sim0 ") + d.plan() + " " + d.tick(), before, p, problems);
            }
        }
        System.out.println("[" + NAME + "] widest step: " + sets + " usual sets, " + same + " of " + lines + " plans as in the jar before");
        if (lines != 85) problems.add(lines + " plans of the jar before were read (want 85)");
    }

    private static int asBefore(String which, Map<String, String> before, Object plan, List<String> problems) throws ReflectiveOperationException {
        StringBuilder s = new StringBuilder();
        for (Object c : (List<?>) WaterOneFlow1222LogicTests.inv(plan, "clicks")) {
            s.append(WaterOneFlow1222LogicTests.inv(c, "lever")).append(':').append(WaterOneFlow1222LogicTests.inv(c, "tick")).append(' ');
        }
        s.append("| ").append(WaterOneFlow1222LogicTests.inv(plan, "done")).append(' ').append(WaterOneFlow1222LogicTests.inv(plan, "margin"))
                .append(' ').append(WaterOneFlow1222LogicTests.inv(plan, "tight")).append(' ').append(WaterOneFlow1222LogicTests.inv(plan, "timedFrom"));
        if (s.toString().equals(before.get(which))) return 1;
        problems.add(which + ": the plan at the widest step is \"" + s + "\" (was \"" + before.get(which) + "\")");
        return 0;
    }

    /** The mod's planner with a search that ends after {@code checks} looks at the clock. */
    private static Object planner(int tolerance, int[][] gap, int checks) throws ReflectiveOperationException {
        int[] n = {0};
        BooleanSupplier stop = () -> ++n[0] > checks;
        return Class.forName(WaterOneFlow1222LogicTests.PLANNER)
                .getConstructor(int[].class, int.class, int[][].class, long.class, BooleanSupplier.class, boolean.class, int.class)
                .newInstance(WaterOneFlow1222LogicTests.OUTLETS, 4, gap, Long.MAX_VALUE, stop, false, tolerance);
    }

    private static Object plan(int tolerance, int[][] gap, Object model, int shut, long lead, List<?> seeds, int checks) throws ReflectiveOperationException {
        return WaterOneFlow1222LogicTests.inv(planner(tolerance, gap, checks), "plan", model, shut, lead, seeds);
    }

    /** A tight search that ends early is given the widest step's plan: the better one for the step comes out, never a slower one. */
    private void beside(List<String> problems) throws Exception {
        Class<?> planClass = Class.forName(WaterOneFlow1222LogicTests.PLANNER + "$Plan");
        Method orBetter = method(WaterOneFlow1222LogicTests.PLANNER, "orBetter", planClass, List.class);
        Method room = Class.forName(WaterOneFlow1222LogicTests.PLANNER).getMethod("margin", Class.forName(WaterOneFlow1222LogicTests.MODEL), int.class, List.class);
        Method stillSeed = method(FEATURE, "stillSeed", Map.class, int[][].class);
        Method byLever = method(BOARDS, "byLever", Map.class);
        int widest = 0;
        int own = 0;
        for (int board : new int[]{0, 3}) {
            int[][] gates = new int[7][];
            Object still = WaterOneFlow1222LogicTests.model(WaterOneFlow1222LogicTests.read("water-still" + board + "-1222.txt", gates).get(0), gates);
            for (String wool : wools()) {
                List<Object> seeds = new ArrayList<>();
                for (boolean optimized : new boolean[]{true, false}) {
                    seeds.add(stillSeed.invoke(null, byLever.invoke(null, bundled(optimized, board, wool)), gaps(WIDEST)));
                }
                Object wide = plan(WIDEST, gaps(WIDEST), still, shut(wool), 10, seeds, 4000);
                Object clicks = WaterOneFlow1222LogicTests.inv(wide, "clicks");
                for (int t : new int[]{7, 5, 2}) {
                    String where = "board " + board + " wool " + wool + " at " + t + " ticks beside the widest search";
                    Object planner = planner(t, gaps(t), 2000);
                    Object alone = WaterOneFlow1222LogicTests.inv(planner, "plan", still, shut(wool), 10L, List.of());
                    for (String w : shortWalks(levers(alone), ticks(alone), gaps(t))) problems.add(where + ": its own plan leaves " + w);
                    Object both = orBetter.invoke(planner, alone, clicks);
                    long wideWorth = (Integer) room.invoke(planner, still, shut(wool), clicks) < t ? Long.MAX_VALUE : worth(wide, t);
                    long aloneWorth = number(alone, "margin").intValue() < t || number(alone, "done").longValue() < 0 ? Long.MAX_VALUE : worth(alone, t);
                    long least = Math.min(wideWorth, aloneWorth);
                    if (number(both, "done").longValue() < 0 || least != Long.MAX_VALUE && (number(both, "margin").intValue() != t || worth(both, t) > least)) {
                        problems.add(where + ": done " + number(both, "done") + " with room for " + number(both, "margin") + " ticks (alone " + number(alone, "done")
                                + ", the widest " + number(wide, "done") + ")");
                    }
                    if (wideWorth < aloneWorth) widest++;
                    else own++;
                }
            }
        }
        System.out.println("[" + NAME + "] beside the widest search: its plan was the better one " + widest + " times, the step's own " + own + " times");
        if (widest < 5 || own < 5) problems.add("the widest search's plan was the better one " + widest + " times, the step's own " + own + " (want 5 of each): the case did not act");
    }

    private static int[] levers(Object plan) throws ReflectiveOperationException {
        return ((List<?>) WaterOneFlow1222LogicTests.inv(plan, "clicks")).stream().mapToInt(c -> number(c, "lever").intValue()).toArray();
    }

    private static long[] ticks(Object plan) throws ReflectiveOperationException {
        return ((List<?>) WaterOneFlow1222LogicTests.inv(plan, "clicks")).stream().mapToLong(c -> number(c, "tick").longValue()).toArray();
    }

    /** The clicks that come sooner after the one before than the walk between the two levers takes. */
    private static List<String> shortWalks(int[] lever, long[] at, int[][] gap) {
        List<String> out = new ArrayList<>();
        for (int k = 1; k < lever.length; k++) {
            int want = gap[lever[k - 1]][lever[k]];
            if (at[k] - at[k - 1] < want) out.add((at[k] - at[k - 1]) + " ticks for the walk to click " + (k + 1) + " (want " + want + ")");
        }
        return out;
    }

    /** Whether these are the clicks of {@code was} ("lever:tick lever:tick | done margin tight timedFrom"), those from the water on at the same times after it. */
    private static boolean asWidest(String was, int[] lever, long[] at, int water) {
        String[] then = was.substring(0, was.indexOf(" | ")).split(" ");
        if (then.length != lever.length || water < 0) return false;
        long opened = Long.parseLong(then[water].split(":")[1]);
        for (int k = 0; k < then.length; k++) {
            String[] c = then[k].split(":");
            if (Integer.parseInt(c[0]) != lever[k] || k > water && Long.parseLong(c[1]) - opened != at[k] - at[water]) return false;
        }
        return true;
    }

    /** What the planner compares plans of the same room by: the tick the last door moves, and the step once for every click. */
    private static long worth(Object plan, int tolerance) throws ReflectiveOperationException {
        return number(plan, "done").longValue() + (long) ((List<?>) WaterOneFlow1222LogicTests.inv(plan, "clicks")).size() * tolerance;
    }

    /** The tick the last door moved when these clicks open all five on a copy of {@code start}, else -1. */
    private int done(Object start, int shut, int[] lever, long[] at) throws ReflectiveOperationException {
        Object m = invoke(copy, start);
        byte[] cells = (byte[]) kind.get(m);
        int doors = shut;
        int wet = wet(cells);
        int moved = 0;
        int k = 0;
        for (int now = 0; now < 1200; now++) {
            while (k < lever.length && at[k] <= now) invoke(toggle, m, lever[k++], 4);
            if (k == lever.length && !(Boolean) invoke(busy, m)) return doors == 0 ? moved : -1;
            invoke(step, m);
            int w = wet(cells);
            if ((w & ~wet) != 0) {
                doors ^= w & ~wet;
                moved = now + 1;
            }
            wet = w;
        }
        return -1;
    }

    private static int wet(byte[] cells) {
        int mask = 0;
        for (int c = 0; c < 5; c++) if (cells[WaterOneFlow1222LogicTests.OUTLETS[c]] == 2) mask |= 1 << c;
        return mask;
    }

    /** The shifts of the clicks from {@code from} on by {@code by} ticks that break the solution: each alone both ways, all late, all early, alternating both ways. */
    private List<String> broken(Object start, int shut, int[] lever, long[] at, int from, int by) throws ReflectiveOperationException {
        List<String> out = new ArrayList<>();
        int n = lever.length - from;
        for (int which = -4; which < 2 * n; which++) {
            if (n == 0) break;
            long[] t = at.clone();
            long floor = -1;
            for (int k = 0; k < t.length; k++) {
                int i = k - from;
                int shift = i < 0 ? 0 : which == -1 ? by : which == -2 ? -by : which < 0 ? (i + which & 1) == 0 ? by : -by
                        : which / 2 != i ? 0 : (which & 1) == 0 ? by : -by;
                floor = t[k] = Math.max(floor + 1, at[k] + shift);
            }
            if (done(start, shut, lever, t) < 0) {
                out.add(which == -1 ? "all " + by + " late" : which == -2 ? "all " + by + " early" : which < 0 ? "alternating by " + by
                        : "click " + (from + which / 2 + 1) + " " + by + ((which & 1) == 0 ? " late" : " early"));
            }
        }
        return out;
    }

    /** Every step's clicks for every wool set of a board. */
    private void steps(int board, List<String> problems) throws Exception {
        Method stillSeed = method(FEATURE, "stillSeed", Map.class, int[][].class);
        Method byLever = method(BOARDS, "byLever", Map.class);
        int[][] gates = new int[7][];
        Object still = WaterOneFlow1222LogicTests.model(WaterOneFlow1222LogicTests.read("water-still" + board + "-1222.txt", gates).get(0), gates);
        Map<String, Integer> wider = new HashMap<>();
        for (String wool : wools()) { // the first click at tick 10; one with less room than 8 is no bound for a step that needs its own
            String was = before.get("still" + board + " " + wool);
            String[] plan = was.substring(was.indexOf("| ") + 2).split(" ");
            wider.put(wool, Integer.parseInt(plan[1]) < WIDEST ? Integer.MAX_VALUE : Integer.parseInt(plan[0]) - 10);
        }
        for (int t = WIDEST - 1; t >= 0; t--) {
            int[][] gap = gaps(t);
            int tight = 0;
            int runs = 0;
            StringBuilder took = new StringBuilder();
            for (String wool : wools()) {
                String where = "board " + board + " wool " + wool + " at " + t + " ticks";
                Map<String, List<Double>> set = fast(t, board, wool);
                if (set == null) {
                    problems.add(where + ": no clicks");
                    continue;
                }
                List<?> clicks = (List<?>) stillSeed.invoke(null, byLever.invoke(null, set), gap);
                int[] lever = new int[clicks.size()];
                long[] at = new long[clicks.size()];
                int water = -1;
                for (int k = 0; k < lever.length; k++) {
                    lever[k] = (Integer) WaterOneFlow1222LogicTests.inv(clicks.get(k), "lever");
                    at[k] = (Long) WaterOneFlow1222LogicTests.inv(clicks.get(k), "tick");
                    if (lever[k] == WATER) water = k;
                }
                boolean usual = set.equals(bundled(true, board, wool)) || set.equals(bundled(false, board, wool))
                        || asWidest(before.get("still" + board + " " + wool), lever, at, water);
                if (!usual) for (String w : shortWalks(lever, at, gap)) problems.add(where + ": " + w);
                int done = done(still, shut(wool), lever, at);
                if (water < 0 || done < 0) {
                    problems.add(where + ": its clicks do not open the doors: " + set);
                    continue;
                }
                for (int by = 1; by <= t; by++) {
                    List<String> broken = broken(still, shut(wool), lever, at, water + 1, by);
                    if (!broken.isEmpty()) problems.add(where + ": not solved with " + broken + ": " + set);
                }
                java.util.SplittableRandom random = new java.util.SplittableRandom(1222);
                for (int i = 0; i < 40 && t > 0 && !usual; i++) { // and each a random number of ticks up to that
                    long[] off = at.clone();
                    for (int k = water + 1; k < off.length; k++) off[k] += random.nextInt(-t, t + 1);
                    if (done(still, shut(wool), lever, off) < 0) problems.add(where + ": not solved with the clicks at " + Arrays.toString(off) + ": " + set);
                }
                if (!broken(still, shut(wool), lever, at, water + 1, t + 1).isEmpty()) tight++;
                int ticks = done - 10;
                if (wider.get(wool) < ticks) problems.add(where + ": " + ticks + " ticks, more than the " + wider.get(wool) + " of the step before");
                wider.put(wool, ticks);
                took.append(' ').append(wool).append(':').append(ticks).append(usual ? " (usual set)" : "");
                runs++;
            }
            System.out.println("[" + NAME + "] board " + board + " at " + t + " ticks: " + runs + " of 10 solved with every click that far off, " + tight
                    + " not at one more; ticks from the first click to the last door" + took);
            if (tight == 0) problems.add("board " + board + ": every set of the " + t + "-tick step also works at " + (t + 1));
        }
    }

    /** Plans for the board reads of his run and the sim's, each at one of the steps 0, 2, 4 and 6. */
    private void running(List<String> problems) throws Exception {
        int planned = 0;
        int full = 0;
        int n = 0;
        for (String file : new String[]{"hisboard3", "simboard0"}) {
            int[][] gates = new int[7][];
            for (WaterOneFlow1222LogicTests.Dump d : WaterOneFlow1222LogicTests.read("water-" + file + "-1222.txt", gates)) {
                int t = n++ % 4 * 2;
                Object m = WaterOneFlow1222LogicTests.model(d, gates);
                boolean moving = (Boolean) busy.invoke(m);
                long lead = moving ? LEAD : 10;
                int[][] gap = gaps(t);
                Object p = plan(t, gap, m, d.shut(), lead, List.of(), 40_000);
                String where = file + " plan " + d.plan() + " at " + t + " ticks";
                List<?> clicks = (List<?>) WaterOneFlow1222LogicTests.inv(p, "clicks");
                if (!(Boolean) WaterOneFlow1222LogicTests.inv(p, "ok")) {
                    problems.add(where + ": no whole plan");
                    continue;
                }
                if (clicks.isEmpty()) continue; // the water finishes it by itself
                planned++;
                int[] lever = levers(p);
                long[] at = ticks(p);
                if (at[0] < lead) problems.add(where + ": the first click is " + at[0] + " ticks after the read (want " + lead + ")");
                for (String w : shortWalks(lever, at, gap)) problems.add(where + ": " + w);
                if (done(m, d.shut(), lever, at) < 0) problems.add(where + ": its clicks do not open the doors: " + clicks);
                int margin = (Integer) WaterOneFlow1222LogicTests.inv(p, "margin");
                if (margin < t) continue; // found no clicks with that much room in the time: it says so in chat
                full++;
                int from = (Integer) WaterOneFlow1222LogicTests.inv(p, "timedFrom");
                for (int by = 1; by <= t; by++) {
                    List<String> broken = broken(m, d.shut(), lever, at, from, by);
                    if (!broken.isEmpty()) problems.add(where + ": not solved with " + broken + ": " + clicks);
                }
            }
        }
        System.out.println("[" + NAME + "] running water: " + n + " board reads, " + planned + " plans, " + full + " with the full room of their step");
        if (n != 65 || planned < 50) problems.add(n + " board reads, " + planned + " plans (want 65 and 50 or more)");
        if (full * 10 < planned * 8) problems.add("only " + full + " of " + planned + " plans have the full room of their step");
    }

    /** The fast sets of board 0 with every click at its time and with one a tick later than the step: which flows the planner calls lost, and when. */
    private void looks(List<String> problems) throws Exception {
        Method stillSeed = method(FEATURE, "stillSeed", Map.class, int[][].class);
        Method byLever = method(BOARDS, "byLever", Map.class);
        int[][] gates = new int[7][];
        Object still = WaterOneFlow1222LogicTests.model(WaterOneFlow1222LogicTests.read("water-still0-1222.txt", gates).get(0), gates);
        for (int t : new int[]{0, 1, 3}) {
            int[][] gap = gaps(t);
            Object planner = planner(t, gap, 1);
            int good = 0;
            int failing = 0;
            long wait = 0;
            for (String wool : wools()) {
                List<?> clicks = (List<?>) stillSeed.invoke(null, byLever.invoke(null, fast(t, 0, wool)), gap);
                int[] lever = new int[clicks.size()];
                long[] at = new long[clicks.size()];
                int water = -1;
                for (int k = 0; k < lever.length; k++) {
                    lever[k] = (Integer) WaterOneFlow1222LogicTests.inv(clicks.get(k), "lever");
                    at[k] = (Long) WaterOneFlow1222LogicTests.inv(clicks.get(k), "tick");
                    if (lever[k] == WATER) water = k;
                }
                long said = calledLost(planner, still, shut(wool), lever, at, at, water);
                if (said >= 0) problems.add("wool " + wool + " at " + t + " ticks: called lost at tick " + said + " with every click at its time");
                good++;
                for (int k = water + 1; k < lever.length; k++) for (int late = t + 1; late <= t + 6; late++) {
                    long[] real = at.clone();
                    real[k] += late;
                    if (k + 1 < lever.length && real[k] >= at[k + 1] || done(still, shut(wool), lever, real) >= 0) continue;
                    failing++;
                    said = calledLost(planner, still, shut(wool), lever, at, real, water);
                    if (said < 0) problems.add("wool " + wool + " at " + t + " ticks: click " + (k + 1) + " " + late + " late loses the board, and the clicks left were never called lost");
                    else wait += said - real[k];
                }
            }
            System.out.println("[" + NAME + "] looks at " + t + " ticks: " + good + " good flows, " + failing + " lost ones called "
                    + (failing == 0 ? "-" : wait / failing) + " ticks after the late click");
            if (failing < 20 || wait > 30L * failing) problems.add("looks at " + t + " ticks: " + failing + " lost flows, called " + wait + " ticks after the late click in all (want 20 or more, 30 each)");
        }
    }

    /** The tick at which the clicks left are called lost, -1 when they never are: {@code at} is when each click is planned, {@code real} when it comes. */
    private long calledLost(Object planner, Object start, int shut, int[] lever, long[] at, long[] real, int water) throws ReflectiveOperationException {
        Method lost = method(planner.getClass().getName(), "lost", start.getClass(), int.class, List.class);
        var click = Class.forName(planner.getClass().getName() + "$Click").getDeclaredConstructor(int.class, long.class);
        click.setAccessible(true);
        Object m = invoke(copy, start);
        byte[] cells = (byte[]) kind.get(m);
        int doors = shut;
        int wet = wet(cells);
        int made = 0;
        for (int now = 0; now < 1200; now++) {
            while (made < lever.length && real[made] <= now) invoke(toggle, m, lever[made++], 4);
            if (made == lever.length && !(Boolean) invoke(busy, m)) return -1;
            if (now % 5 == 0 && made > water && (made == lever.length || at[made] > now)) {
                List<Object> left = new ArrayList<>();
                for (int k = made; k < lever.length; k++) left.add(click.newInstance(lever[k], at[k])); // on the model's own clock
                if ((Boolean) invoke(lost, planner, m, doors, left)) return now;
            }
            invoke(step, m);
            int w = wet(cells);
            doors ^= w & ~wet;
            wet = w;
        }
        return -1;
    }

    private static Number number(Object target, String name) {
        try {
            return (Number) WaterOneFlow1222LogicTests.inv(target, name);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no " + name + " on " + target, e);
        }
    }
}
