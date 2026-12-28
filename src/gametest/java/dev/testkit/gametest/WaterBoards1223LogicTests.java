package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * "1223-logic-water-boards" (water-slowdown-1223, killer560 12-23: "our waterboard solutions ... slowed down a dramatic amount"): the four Water
 * Boards as Hypixel builds them (testkit-logic/water-1223-boards.txt), in every rotation of the room.
 * <ul>
 *   <li>The water model against 16 boards recorded on Hypixel (water-1223-stays.txt): with the clicks and the random ticks of that run, 98 in 100
 *       of the cells that got or lost water there do so within 2 ticks of it, and next to none else does. A jar that runs the water by today's
 *       rules is given the boards through its own methods and gets about two in three.</li>
 *   <li>The same runs read as the solver reads a board: one that was finished is never called lost.</li>
 *   <li>Every bundled solution run and read tick by tick: from the water it saw change the solver knows which water runs next and in what order,
 *       so the board it restores from a read runs on just as the real one, at all but 1 in 1000 reads.</li>
 *   <li>A bundled solution for all 40 boards at every Timing Precision: it opens all five doors at its times and with its timed clicks up to that
 *       many ticks off (each alone both ways, all late, all early, alternating), leaves the walks between the levers their time, is no slower
 *       than the next wider step's, and at 8 ticks no slower than the clicks bundled before.</li>
 *   <li>A board one of whose levers stands the other way is still finished by its solution with that lever put right.</li>
 * </ul>
 */
public class WaterBoards1223LogicTests implements FabricClientGameTest {
    private static final String NAME = "1223-logic-water-boards";
    private static final String PACKAGE = "com.killer560.hub.puzzlesolvers.";
    static final int W = 25;
    static final int H = 26;
    static final int WATER = 6;
    static final int WIDEST = 8;
    private static final byte WET = 2;
    /** The bundled solutions of the jar before, ticks from the first lever set to the last door at 10 a lever, by board and wool in {@link #wools}' order; three of them never finished. */
    private static final int[][] BEFORE = {
            {269, 316, 268, 302, 326, 353, 259, 0, 235, 228}, {261, 333, 270, 312, 318, 285, 281, 0, 289, 263},
            {274, 327, 377, 311, 251, 294, 264, 223, 0, 297}, {272, 278, 271, 235, 286, 356, 235, 285, 298, 292}};

    /** A board: its rows from the top (# wall, . open, S and F the water above the gate) and the cells of each lever's gates. */
    record Board(String[] rows, int[][] gates) {
    }

    /** One recorded board: {lever, tick} of each click, {tick, cell} of each random tick, {tick, cell, 1 wet or -1 dry} of each change. */
    private record Stay(int board, String wool, int rot, List<int[]> clicks, List<int[]> random, List<int[]> changes) {
    }

    static Method method(String cls, String name, Class<?>... types) throws ReflectiveOperationException {
        Method m = Class.forName(PACKAGE + cls).getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m;
    }

    static Object invoke(Method m, Object target, Object... args) {
        try {
            return m.invoke(target, args);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(m + " failed: " + e.getCause(), e);
        }
    }

    /** The mod's water model. */
    static final class Water {
        private static final Method STEP;
        private static final Method BUSY;
        private static final Method COPY;
        private static final Method TICK;
        private static final Method TOGGLE;
        private static final Field KIND;
        private static final Field LEVEL;
        private static final Field NOW;

        static {
            try {
                STEP = method("WaterFlowModel", "step");
                BUSY = method("WaterFlowModel", "busy");
                COPY = method("WaterFlowModel", "copy");
                TOGGLE = Arrays.stream(Class.forName(PACKAGE + "WaterFlowModel").getMethods()).filter(m -> m.getName().equals("toggle")).findFirst().orElseThrow();
                TICK = TOGGLE.getParameterCount() > 1 ? null : method("WaterFlowModel", "tick", int.class);
                KIND = Class.forName(PACKAGE + "WaterFlowModel").getDeclaredField("kind");
                KIND.setAccessible(true);
                LEVEL = TICK == null ? null : Class.forName(PACKAGE + "WaterFlowModel").getDeclaredField("level");
                if (LEVEL != null) LEVEL.setAccessible(true);
                NOW = TICK == null ? null : Class.forName(PACKAGE + "WaterFlowModel").getDeclaredField("now");
                if (NOW != null) NOW.setAccessible(true);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("the water model has changed", e);
            }
        }

        final Object model;
        final byte[] kind;
        final byte[] level;

        Water(Object model) {
            this.model = model;
            try {
                kind = (byte[]) KIND.get(model);
                level = LEVEL == null ? null : (byte[]) LEVEL.get(model);
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }

        void step() { invoke(STEP, model); }

        boolean busy() { return (Boolean) invoke(BUSY, model); }

        Water copy() { return new Water(invoke(COPY, model)); }

        /** A lever's click, which the server takes before the tick that runs next. */
        void toggle(int lever) {
            if (TICK == null) invoke(TOGGLE, model, lever, 4);
            else invoke(TOGGLE, model, lever);
        }

        /** One of the server's random ticks in the tick just run, after the water due in it; the model of the jar before knew none. */
        void randomTick(int cell) {
            if (TICK == null) return;
            try {
                NOW.setLong(model, NOW.getLong(model) - 1);
                invoke(TICK, model, cell);
                NOW.setLong(model, NOW.getLong(model) + 1);
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }

        /** The outlets with water, a bit per color. */
        int wet() {
            int mask = 0;
            for (int c = 0; c < 5; c++) if (kind[WaterOneFlow1222LogicTests.OUTLETS[c]] == WET) mask |= 1 << c;
            return mask;
        }
    }

    /** The doors that water newly at its outlet moves: on Hypixel a stream already cut off when it gets there (it stays 5 ticks) moves none. */
    static int entered(Water m, int wetBefore) {
        int mask = m.wet() & ~wetBefore;
        for (int c = 0; c < 5; c++) if (m.kind[WaterOneFlow1222LogicTests.OUTLETS[c] + W] != WET) mask &= ~(1 << c);
        return mask;
    }

    /** Whether this jar runs the water by the rules of today's game, not by Hypixel's. */
    static boolean before() {
        return Water.TICK == null;
    }

    /** The world directions (Minecraft's numbers) of the plane's -x and +x neighbors in a room turned by {@code rot}. */
    private static int[] dirs(int rot) {
        return switch (rot) {
            case 90 -> new int[]{2, 3};
            case 180 -> new int[]{5, 4};
            case 270 -> new int[]{3, 2};
            default -> new int[]{4, 5};
        };
    }

    /** The cells of each lever in the order the server moves them: by the world's x, then y, then z. */
    private static int[][] ordered(int[][] gates, int rot) {
        Comparator<Integer> order = Comparator.comparingInt(c -> {
            int x = c % W;
            int y = c / W;
            return switch (rot) {
                case 90 -> y * 100 + x;
                case 180 -> (W - x) * 100 + y;
                case 270 -> y * 100 + W - x;
                default -> x * 100 + y;
            };
        });
        return Arrays.stream(gates).map(g -> Arrays.stream(g).boxed().sorted(order).mapToInt(Integer::intValue).toArray()).toArray(int[][]::new);
    }

    private static Constructor<?> planeMaker;
    private static Method planeRead;
    private static Method planeSee;
    private static Method planeModel;

    /** The solver's reading of the water plane ({@code WaterPlane}), nothing read yet. */
    static Object plane(int[] dirs, int[][] gates) throws ReflectiveOperationException {
        if (planeMaker == null) {
            planeMaker = Class.forName(PACKAGE + "WaterPlane").getDeclaredConstructor(int.class, int.class, int[][].class, int[].class);
            planeMaker.setAccessible(true);
            planeRead = method("WaterPlane", "read", long.class);
            planeSee = method("WaterPlane", "see", int.class, byte.class, byte.class, boolean.class);
            planeModel = method("WaterPlane", "model");
        }
        return planeMaker.newInstance(dirs[0], dirs[1], gates, WaterOneFlow1222LogicTests.OUTLETS);
    }

    /** Shows the plane the rows of a board, with {@code first} as its first sight of it. */
    static void show(Object plane, long tick, String[] rows, boolean first) {
        invoke(planeRead, plane, tick);
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                char c = rows[H - 1 - y].charAt(x);
                int level = c == 'S' ? 0 : c == 'F' ? 8 : c == '#' || c == '.' ? -1 : 8 - (c - '0');
                invoke(planeSee, plane, y * W + x, (byte) (c == '#' ? 1 : c == '.' ? 0 : 2), (byte) Math.max(0, level), first);
            }
        }
    }

    static Water model(Object plane) {
        return new Water(invoke(planeModel, plane));
    }

    /** The board as Hypixel builds it, water shut, in a room turned by {@code rot}. */
    static Water start(Board b, int rot) throws ReflectiveOperationException {
        int[] dirs = dirs(rot);
        if (!before()) {
            Object plane = plane(dirs, ordered(b.gates(), rot));
            show(plane, 100, b.rows(), true);
            return model(plane);
        }
        Object m = Class.forName(PACKAGE + "WaterFlowModel").getConstructor(int.class, int.class, int.class, int.class, int[][].class)
                .newInstance(W, H, dirs[0], dirs[1], b.gates());
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                char c = b.rows()[H - 1 - y].charAt(x);
                if (c == '.') WaterOneFlow1222LogicTests.inv(m, "setAir", x, y);
                else if (c != '#') WaterOneFlow1222LogicTests.inv(m, "setWater", x, y, 8, c == 'F', c == 'S');
                if (y == H - 1) WaterOneFlow1222LogicTests.inv(m, "freeze", x, y);
            }
        }
        return new Water(m);
    }

    private static List<String> lines(String file) throws IOException {
        List<String> out = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                WaterBoards1223LogicTests.class.getResourceAsStream("/testkit-logic/" + file), StandardCharsets.UTF_8))) {
            for (String l = in.readLine(); l != null; l = in.readLine()) if (!l.startsWith("# ")) out.add(l);
        }
        return out;
    }

    private static int cell(String xy) {
        int comma = xy.indexOf(',');
        return Integer.parseInt(xy.substring(comma + 1)) * W + Integer.parseInt(xy.substring(0, comma));
    }

    private static Board[] boards;

    /** The four boards, by identifier. */
    static Board[] boards() throws IOException {
        if (boards != null) return boards;
        Board[] out = new Board[4];
        List<String> l = lines("water-1223-boards.txt");
        for (int n = 0; n < l.size(); ) {
            int b = Integer.parseInt(l.get(n++).split(" ")[1]);
            int[][] gates = new int[7][];
            for (int k = 0; k < 7; k++) gates[k] = Arrays.stream(l.get(n++).split(" ")).skip(2).mapToInt(WaterBoards1223LogicTests::cell).toArray();
            out[b] = new Board(l.subList(n, n + H).toArray(new String[0]), gates);
            n += H;
        }
        return boards = out;
    }

    private static List<Stay> stays() throws IOException {
        List<Stay> out = new ArrayList<>();
        for (String l : lines("water-1223-stays.txt")) {
            String[] p = l.split(" ");
            if (p[0].equals("STAY")) {
                out.add(new Stay(Integer.parseInt(p[1]), p[2], Integer.parseInt(p[3]), new ArrayList<>(), new ArrayList<>(), new ArrayList<>()));
                continue;
            }
            Stay s = out.get(out.size() - 1);
            for (int i = 1; i < p.length; i++) {
                if (p[0].equals("C")) {
                    s.clicks().add(new int[]{Integer.parseInt(p[i].substring(0, p[i].indexOf('@'))), Integer.parseInt(p[i].substring(p[i].indexOf('@') + 1))});
                    continue;
                }
                int tick = Integer.parseInt(p[i].substring(0, p[i].indexOf(':')));
                int cell = cell(p[i].substring(p[i].indexOf(':') + 1));
                if (p[0].equals("R")) s.random().add(new int[]{tick, cell});
                else s.changes().add(new int[]{tick, cell, p[0].equals("W") ? 1 : -1});
            }
        }
        return out;
    }

    static List<String> wools() {
        List<String> out = new ArrayList<>();
        for (int a = 0; a < 5; a++) for (int b = a + 1; b < 5; b++) for (int c = b + 1; c < 5; c++) out.add("" + a + b + c);
        return out;
    }

    static int shut(String wool) {
        int mask = 0;
        for (char c : wool.toCharArray()) mask |= 1 << (c - '0');
        return mask;
    }

    /** Least ticks between two levers' clicks at a step. */
    static int[][] gaps(int tolerance) throws ReflectiveOperationException {
        return (int[][]) method("WaterSolverFeature", "leverGaps", int.class).invoke(null, tolerance);
    }

    /** Clicks on a still board: the levers before the water at a walk each, the water lever, the timed ones. */
    record Clicks(int[] lever, long[] at, int water) {
        /** With the timed clicks moved by {@code off} ticks each, still in their order. */
        Clicks moved(int[] off) {
            long[] t = at.clone();
            for (int k = water + 1; k < t.length; k++) t[k] = Math.max(t[k - 1] + 1, at[k] + off[k - water - 1]);
            return new Clicks(lever, t, water);
        }

        List<Object> list() throws ReflectiveOperationException {
            return left(0, 0);
        }

        /** The clicks from the {@code from}th on, on a clock {@code sooner} ticks behind. */
        List<Object> left(int from, long sooner) throws ReflectiveOperationException {
            Constructor<?> click = Class.forName(PACKAGE + "WaterReplanner$Click").getDeclaredConstructor(int.class, long.class);
            click.setAccessible(true);
            List<Object> out = new ArrayList<>();
            for (int k = from; k < lever.length; k++) out.add(click.newInstance(lever[k], Math.max(sooner == 0 ? 0 : 1, at[k] - sooner)));
            return out;
        }

        /** Of a plan's or a solution's clicks. */
        static Clicks of(List<?> clicks) throws ReflectiveOperationException {
            int[] lever = new int[clicks.size()];
            long[] at = new long[clicks.size()];
            int water = -1;
            for (int k = 0; k < lever.length; k++) {
                lever[k] = (Integer) WaterOneFlow1222LogicTests.inv(clicks.get(k), "lever");
                at[k] = (Long) WaterOneFlow1222LogicTests.inv(clicks.get(k), "tick");
                if (lever[k] == WATER && water < 0) water = k;
            }
            return new Clicks(lever, at, water);
        }

        List<String> shortWalks(int[][] gap) {
            List<String> out = new ArrayList<>();
            for (int k = 1; k < lever.length; k++) {
                int want = gap[lever[k - 1]][lever[k]];
                if (at[k] - at[k - 1] < want) out.add((at[k] - at[k - 1]) + " ticks for the walk to click " + (k + 1) + " (want " + want + ")");
            }
            return out;
        }

        @Override
        public String toString() {
            StringBuilder s = new StringBuilder();
            for (int k = 0; k < lever.length; k++) s.append(k == 0 ? "" : " ").append(lever[k]).append('@').append(at[k]);
            return s.toString();
        }
    }

    /** The bundled solution at a step as clicks on the still board, null without one; {@code gates} the levers standing open, -1 for a board as built. */
    static Clicks bundled(int tolerance, int board, String wool, int gates) throws ReflectiveOperationException {
        Object times = gates < 0 ? method("WaterBoards", "solution", int.class, int.class, String.class).invoke(null, tolerance, board, wool)
                : method("WaterBoards", "solution", int.class, int.class, String.class, int.class).invoke(null, tolerance, board, wool, gates);
        return times == null ? null : Clicks.of((List<?>) method("WaterSolverFeature", "stillSeed", Map.class, int[][].class).invoke(null, times, gaps(tolerance)));
    }

    /** The tick the last door moved when these clicks open all five on a copy of {@code start}, else -1: stepped here, not by the planner. */
    static int done(Water start, int shut, Clicks clicks) {
        Water m = start.copy();
        int doors = shut;
        int wet = m.wet();
        int moved = 0;
        int k = 0;
        for (int now = 1; now < 1200; now++) { // a click at tick t comes before the t-th tick after the read
            while (k < clicks.lever().length && clicks.at()[k] <= now) m.toggle(clicks.lever()[k++]);
            if (k == clicks.lever().length && !m.busy()) return doors == 0 ? moved : -1;
            m.step();
            int entered = entered(m, wet);
            if (entered != 0) {
                doors ^= entered;
                moved = now + 1;
            }
            wet = m.wet();
        }
        return -1;
    }

    /** The mod's planner, with no search to do. */
    static Object planner(int[][] gap) throws ReflectiveOperationException {
        return Class.forName(PACKAGE + "WaterReplanner").getConstructor(int[].class, int[][].class, long.class)
                .newInstance(WaterOneFlow1222LogicTests.OUTLETS, gap, Long.MAX_VALUE);
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        try {
            recorded(problems);
            if (!before()) {
                looks(problems);
                restored(problems);
                solutions(problems);
                turnedLevers(problems);
            }
        } catch (Throwable t) {
            problems.add("threw: " + t + (t.getCause() == null ? "" : " / " + t.getCause()));
        }
        for (String p : problems) {
            say("FAIL: " + p);
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("; ", problems.subList(0, Math.min(8, problems.size()))) + (problems.size() > 8 ? "; " + (problems.size() - 8) + " more" : ""));
        }
        say("PASS");
    }

    private static void say(String line) {
        System.out.println("[" + NAME + "] " + line);
    }

    /** The recorded boards run by the mod's model. */
    private static void recorded(List<String> problems) throws Exception {
        int all = 0;
        int right = 0;
        int extra = 0;
        int n = 0;
        StringBuilder each = new StringBuilder();
        for (Stay s : stays()) {
            n++;
            Water m = start(boards()[s.board()], s.rot());
            int end = s.changes().stream().mapToInt(c -> c[0]).max().orElse(0);
            Map<Integer, List<int[]>> made = new HashMap<>(); // by cell
            byte[] was = m.kind.clone();
            int k = 0;
            for (int t = 0; t <= end + 3; t++) {
                while (k < s.clicks().size() && s.clicks().get(k)[1] <= t) m.toggle(s.clicks().get(k++)[0]);
                m.step();
                for (int[] r : s.random()) if (r[0] == t) m.randomTick(r[1]);
                for (int c = 0; c < was.length; c++) {
                    if (was[c] == m.kind[c]) continue;
                    if (was[c] == WET || m.kind[c] == WET) made.computeIfAbsent(c, x -> new ArrayList<>()).add(new int[]{t, m.kind[c] == WET ? 1 : -1, 0});
                    was[c] = m.kind[c];
                }
            }
            int hit = 0;
            for (int[] c : s.changes()) {
                int[] best = null;
                for (int[] x : made.getOrDefault(c[1], List.of())) {
                    if (x[2] == 0 && x[1] == c[2] && Math.abs(x[0] - c[0]) <= 2 && (best == null || Math.abs(x[0] - c[0]) < Math.abs(best[0] - c[0]))) best = x;
                }
                if (best == null) continue;
                best[2] = 1;
                hit++;
            }
            int more = 0;
            for (int c : s.changes().stream().mapToInt(c -> c[1]).distinct().toArray()) {
                for (int[] x : made.getOrDefault(c, List.of())) {
                    if (x[2] != 0 || x[0] >= end - 2) continue;
                    int before = -1; // these cells start dry
                    int after = 0;
                    for (int[] r : s.changes().stream().filter(r -> r[1] == c).sorted(Comparator.comparingInt(r -> r[0])).toList()) {
                        if (r[0] <= x[0]) before = r[2];
                        else if (after == 0) after = r[2];
                    }
                    if (after != before) more++; // else the recording lacks one here: twice the same way
                }
            }
            all += s.changes().size();
            right += hit;
            extra += more;
            each.append(' ').append(s.board()).append(' ').append(s.wool()).append(" rot ").append(s.rot()).append(": ").append(hit).append('/').append(s.changes().size())
                    .append(more == 0 ? "" : " +" + more).append(',');
        }
        double percent = 100.0 * right / Math.max(1, all + extra);
        String told = String.format("the water model ran %d recorded boards of Hypixel: %d of %d changes of its water within 2 ticks, %d it did not have (%.1f percent)",
                n, right, all, extra, percent);
        say(told + ":" + each);
        if (n != 16 || all < 1800) problems.add(n + " recorded boards with " + all + " changes were read (want 16 and 1800 or more)");
        if (percent < 98) problems.add(told + ", want 98");
    }

    /** The recorded boards read as the solver reads them, the clicks he still made as the plan: a finished one is never called lost. */
    private static void looks(List<String> problems) throws Exception {
        Method steady = method("WaterPlane", "steady");
        Method lost = method("WaterReplanner", "lost", Class.forName(PACKAGE + "WaterFlowModel"), int.class, List.class);
        Object planner = planner(gaps(WIDEST));
        SplittableRandom random = new SplittableRandom(1223);
        int looks = 0;
        int wrong = 0;
        int finished = 0;
        for (Stay s : stays()) {
            Board board = boards()[s.board()];
            Clicks clicks = new Clicks(s.clicks().stream().mapToInt(c -> c[0]).toArray(), s.clicks().stream().mapToLong(c -> c[1]).toArray(), 0);
            for (int phase = 0; phase < 5; phase += 2) {
                Water m = start(board, s.rot());
                Object plane = plane(dirs(s.rot()), ordered(board.gates(), s.rot()));
                int doors = shut(s.wool());
                int wet = 0;
                int k = 0;
                int row = 0;
                int most = 0;
                int no = 0;
                boolean opened = false;
                for (int t = 0; k < clicks.lever().length || m.busy() || t < 5; t++) {
                    if (t > 1200) break;
                    Water old = random.nextInt(10) == 0 ? m.copy() : m; // now and then the client is a tick behind
                    while (k < clicks.lever().length && clicks.at()[k] <= t) {
                        opened |= clicks.lever()[k] == WATER;
                        m.toggle(clicks.lever()[k++]);
                    }
                    m.step();
                    for (int[] r : s.random()) if (r[0] == t) m.randomTick(r[1]);
                    doors ^= entered(m, wet);
                    wet = m.wet();
                    int now = t + 1;
                    invoke(planeRead, plane, (long) now);
                    for (int c = 0; c < W * H; c++) invoke(planeSee, plane, c, old.kind[c], old.kind[c] == WET ? old.level[c] : (byte) 0, now == 1);
                    if (!opened || now % 5 != phase || !(Boolean) invoke(steady, plane)) continue;
                    if (k < clicks.lever().length && clicks.at()[k] <= now + 1 || now - clicks.at()[k - 1] < 5) continue;
                    looks++;
                    if ((Boolean) invoke(lost, planner, model(plane).model, doors, clicks.left(k, now - 1))) {
                        no++;
                        most = Math.max(most, ++row);
                    } else {
                        row = 0;
                    }
                }
                if (doors != 0) continue; // this one he had not finished with these clicks
                finished++;
                wrong += no;
                if (most >= 5) problems.add("board " + s.board() + " wool " + s.wool() + " as recorded: called lost " + most + " looks in a row, and it was finished");
            }
        }
        say(finished + " finished runs of the recorded boards read every 5 ticks: " + wrong + " of " + looks + " looks said lost, never 5 in a row");
        if (finished < 24 || looks < 1500) problems.add("only " + finished + " finished runs with " + looks + " looks (want 24 and 1500): the case did not act");
        if (wrong * 20 > looks) problems.add(wrong + " of " + looks + " looks at finished boards said lost");
    }

    /** Every bundled solution run in all four rotations: the board the solver restores at each read against the one that was read, 40 ticks on. */
    private static void restored(List<String> problems) throws Exception {
        int reads = 0;
        int wrong = 0;
        String first = null;
        for (int b = 0; b < 4; b++) {
            for (String wool : wools()) {
                Clicks clicks = bundled(WIDEST, b, wool, -1);
                if (clicks == null) continue; // solutions() names it
                for (int rot = 0; rot < 360; rot += 90) {
                    Water m = start(boards()[b], rot);
                    Object plane = plane(dirs(rot), ordered(boards()[b].gates(), rot));
                    int k = 0;
                    for (long t = 1; t < clicks.at()[clicks.at().length - 1] + 200; t++) {
                        while (k < clicks.lever().length && clicks.at()[k] <= t) m.toggle(clicks.lever()[k++]);
                        m.step();
                        invoke(planeRead, plane, t);
                        for (int c = 0; c < W * H; c++) invoke(planeSee, plane, c, m.kind[c], m.kind[c] == WET ? m.level[c] : (byte) 0, t == 1);
                        if (t <= clicks.at()[clicks.water()] || k < clicks.lever().length && clicks.at()[k] <= t + 1) continue; // a click on its way is not to be seen
                        reads++;
                        Water real = m.copy();
                        Water own = model(plane);
                        for (int s = 1; s <= 40; s++) {
                            real.step();
                            own.step();
                            if (Arrays.equals(real.kind, own.kind)) continue;
                            wrong++;
                            if (first == null) {
                                int c = Arrays.mismatch(real.kind, own.kind);
                                first = "board " + b + " wool " + wool + ", room turned " + rot + ", read at " + t + ": " + s + " ticks on at " + c % W + "," + c / W;
                            }
                            break;
                        }
                    }
                }
            }
        }
        String told = wrong + " of " + reads + " boards restored from a read run another way than the real one within 40 ticks" + (first == null ? "" : " (first: " + first + ")");
        say(told);
        if (reads < 50000) problems.add("only " + reads + " reads of running boards (want 50000): the case did not act");
        if (wrong * 1000 > reads) problems.add(told + ", want 1 in 1000 at most");
    }

    /** Every bundled solution, in all four rotations. */
    private static void solutions(List<String> problems) throws Exception {
        Method plannerDone = method("WaterReplanner", "done", Class.forName(PACKAGE + "WaterFlowModel"), int.class, List.class);
        SplittableRandom random = new SplittableRandom(1223);
        int[] sum = new int[WIDEST + 1];
        int runs = 0;
        int mixes = 0;
        int missed = 0;
        for (int b = 0; b < 4; b++) {
            StringBuilder took = new StringBuilder();
            for (int n = 0; n < wools().size(); n++) {
                String wool = wools().get(n);
                int wider = BEFORE[b][n] == 0 ? Integer.MAX_VALUE : BEFORE[b][n];
                for (int t = WIDEST; t >= 0; t--) {
                    String where = "board " + b + " wool " + wool + " at " + t + " ticks";
                    int[][] gap = gaps(t);
                    Clicks clicks = bundled(t, b, wool, -1);
                    if (clicks == null || clicks.water() < 0) {
                        problems.add(where + ": no bundled solution");
                        continue;
                    }
                    for (String w : clicks.shortWalks(gap)) problems.add(where + ": " + w);
                    int timed = clicks.lever().length - clicks.water() - 1;
                    int last = 0;
                    int failed = 0;
                    Object planner = planner(gap);
                    for (int rot = 0; rot < 360; rot += 90) {
                        Water still = start(boards()[b], rot);
                        int done = done(still, shut(wool), clicks);
                        long said = (Long) invoke(plannerDone, planner, still.model, shut(wool), clicks.list());
                        if (done < 0) {
                            problems.add(where + ", room turned " + rot + ": its clicks do not open the doors: " + clicks);
                            continue;
                        }
                        if (said < done || said > Math.max(done, clicks.at()[clicks.at().length - 1] + 10)) { // it counts the way back from a click after the last door
                            problems.add(where + ", room turned " + rot + ": done at " + done + ", by the planner at " + said);
                        }
                        last = Math.max(last, done);
                        for (int by = 1; by <= t; by++) {
                            for (int which = -4; which < 2 * timed; which++) {
                                int[] off = new int[timed];
                                for (int i = 0; i < timed; i++) {
                                    off[i] = which == -1 ? by : which == -2 ? -by : which < 0 ? (i + which & 1) == 0 ? by : -by : which / 2 != i ? 0 : (which & 1) == 0 ? by : -by;
                                }
                                runs++;
                                if ((Long) invoke(plannerDone, planner, still.model, shut(wool), clicks.moved(off).list()) < 0) {
                                    problems.add(where + ", room turned " + rot + ": not solved with its timed clicks off by " + Arrays.toString(off) + ": " + clicks);
                                }
                            }
                        }
                        for (int i = 0; i < 20 && t > 0; i++) {
                            int[] off = random.ints(timed, -t, t + 1).toArray();
                            if ((Long) invoke(plannerDone, planner, still.model, shut(wool), clicks.moved(off).list()) < 0) failed++;
                        }
                    }
                    mixes += t > 0 ? 80 : 0;
                    missed += failed;
                    if (failed > 12) problems.add(where + ": " + failed + " of 80 random mixes of clicks up to " + t + " ticks off do not finish the board");
                    int total = last - (int) clicks.at()[clicks.water()] + 10 * clicks.water();
                    if (total > wider) problems.add(where + ": " + total + " ticks, more than the " + wider + (t == WIDEST ? " of the clicks bundled before" : " of the step before"));
                    wider = total;
                    sum[t] += total;
                    if (t == WIDEST) took.append(' ').append(wool).append(": ").append(total).append(BEFORE[b][n] == 0 ? " (never)" : " (" + BEFORE[b][n] + ")").append(',');
                }
            }
            say("board " + b + ", ticks at 8 (of the clicks bundled before):" + took);
        }
        StringBuilder mean = new StringBuilder();
        for (int t = WIDEST; t >= 0; t--) mean.append(' ').append(t).append(": ").append(sum[t] / 40);
        say("all 40 boards solved at every step in every rotation, and with " + runs + " ways of clicks off by up to it; " + missed + " of " + mixes
                + " random mixes missed; mean ticks by step" + mean);
        if (missed * 50 > mixes) problems.add(missed + " of " + mixes + " random mixes of clicks inside their step do not finish the board");
    }

    /** Each lever in turn standing the other way at the first read. */
    private static void turnedLevers(List<String> problems) throws Exception {
        Method gateMask = method("WaterPlane", "gateMask");
        int solved = 0;
        for (int b = 0; b < 4; b++) {
            Board board = boards()[b];
            Object plane = plane(dirs(0), ordered(board.gates(), 0));
            show(plane, 100, board.rows(), true);
            int gates = (Integer) invoke(gateMask, plane);
            for (String wool : wools()) {
                Clicks usual = bundled(WIDEST, b, wool, -1);
                Clicks same = bundled(WIDEST, b, wool, gates);
                if (usual == null || same == null || !usual.toString().equals(same.toString())) {
                    problems.add("board " + b + " wool " + wool + " as built is not given its own solution: " + same + " (want " + usual + ")");
                    continue;
                }
                for (int lever = 0; lever < WATER; lever++) {
                    Water m = start(board, 0);
                    m.toggle(lever);
                    for (int t = 0; t < 40; t++) m.step();
                    Clicks clicks = bundled(WIDEST, b, wool, gates ^ 1 << lever);
                    if (m.busy() || clicks == null || Math.abs(clicks.water() - usual.water()) != 1 || done(m, shut(wool), clicks) < 0) {
                        problems.add("board " + b + " wool " + wool + " with lever " + lever + " the other way is not solved by " + clicks + " (usual " + usual + ")");
                    } else {
                        solved++;
                    }
                }
            }
        }
        say(solved + " of 240 boards with one lever the other way solved by their bundled clicks with it put right");
    }
}
