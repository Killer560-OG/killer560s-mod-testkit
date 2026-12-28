package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * "1222-logic-water-oneflow" (water-oneflow-replan-1222): his Water Board run of 12-22 (board 3, wool 023), in which the
 * solver gave one click per settle. Every board read the solver logged in that run (39, in
 * testkit-logic/water-hisboard3-1222.txt, with each lever's gate cells worked out from them) and in a run of the sim's
 * resolve cases (26 on board 0, water-simboard0-1222.txt) is planned again by the mod's own planner, with the lead and the
 * search times the feature uses for running water. Each must get a whole plan: clicks that finish the board in the water
 * model when made at their times, the first no sooner than the lead, and every click timed when the water was running.
 *
 * <p>"1222-logic-water-reaction" (water-reaction-slider-1222) plans the same boards with the leads of a Replan Reaction Time
 * of 0, 1 and 3 seconds, and checks that the setting is 0.75 s in a new file, is kept in 0 to 3 s and is still there after a
 * save and a load.
 */
public class WaterOneFlow1222LogicTests implements FabricClientGameTest {
    /** Ticks the feature allows for the search on top of the reaction time. */
    private static final int SEARCH = 9;
    private final String name;
    private final long[] leads;

    public WaterOneFlow1222LogicTests() {
        this("1222-logic-water-oneflow", SEARCH + 15);
    }

    WaterOneFlow1222LogicTests(String name, long... leads) {
        this.name = name;
        this.leads = leads;
    }

    /** "1222-logic-water-reaction" */
    public static final class Reaction extends WaterOneFlow1222LogicTests {
        public Reaction() {
            super("1222-logic-water-reaction", SEARCH, SEARCH + 20, SEARCH + 60);
        }

        @Override
        void setting(List<String> problems) throws ReflectiveOperationException {
            int fresh = reaction();
            if (fresh != 15) problems.add("Replan Reaction Time is " + fresh + " ticks in a new file (want 15)");
            for (int[] c : new int[][]{{20, 20}, {0, 0}, {500, 60}, {-3, 0}}) {
                Object cfg = ModUnderTest.config(CONFIG);
                ModUnderTest.set(cfg, "setReplanReactionTicks", c[0]);
                inv(cfg, "save");
                Class.forName(CONFIG).getMethod("load").invoke(null);
                if (reaction() != c[1]) problems.add("Replan Reaction Time set to " + c[0] + " ticks is " + reaction() + " after a save and a load (want " + c[1] + ")");
            }
            Object cfg = ModUnderTest.config(CONFIG);
            ModUnderTest.set(cfg, "setReplanReactionTicks", fresh);
            inv(cfg, "save");
        }

        private static final String CONFIG = "com.killer560.hub.puzzlesolvers.WaterSolverConfig";

        private static int reaction() {
            return ModUnderTest.getInt(ModUnderTest.config(CONFIG), "getReplanReactionTicks");
        }
    }

    /** What a case checks beside the boards. */
    void setting(List<String> problems) throws ReflectiveOperationException {
    }

    static final String MODEL = "com.killer560.hub.puzzlesolvers.WaterFlowModel";
    static final String PLANNER = "com.killer560.hub.puzzlesolvers.WaterReplanner";
    private static final int W = 25;
    private static final int H = 26;
    private static final int[][] LEVER_XZ = {{20, 10}, {20, 15}, {20, 20}, {10, 20}, {10, 15}, {10, 10}, {15, 5}};
    static final int[] OUTLETS = {20, 16, 11, 6, 2};
    /** The feature's search time for running water, and its longer ones after a search that found nothing. */
    private static final int[] BUDGETS_MS = {400, 800, 1200, 1600};

    record Dump(int plan, long tick, int shut, String[] rows, String pending) {
    }

    static Object inv(Object target, String name, Object... args) throws ReflectiveOperationException {
        for (Method m : target.getClass().getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == args.length) return m.invoke(target, args);
        }
        throw new NoSuchMethodException(target.getClass().getName() + "." + name + "/" + args.length);
    }

    /** What {@code plans} return, in their order, made side by side: each has a planner and a model of its own. */
    static <T> List<T> sideBySide(List<Callable<T>> plans) throws Exception {
        List<T> out = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(Math.clamp(Runtime.getRuntime().availableProcessors() / 4, 1, 8))) {
            for (Future<T> plan : pool.invokeAll(plans)) out.add(plan.get());
        }
        return out;
    }

    /** The model the solver builds from a board read ({@code WaterPlane.model}), from its logged dump. */
    static Object model(Dump d, int[][] gates) throws ReflectiveOperationException {
        Object plane = WaterBoards1223LogicTests.plane(new int[]{5, 4}, gates);
        WaterBoards1223LogicTests.show(plane, 100, d.rows(), true);
        Object m = WaterBoards1223LogicTests.model(plane).model;
        if (d.pending().isEmpty()) return m;
        List<int[]> recent = new ArrayList<>(); // {cell, ticks since it changed}: the water in and around it runs 5 after that
        for (String tok : d.pending().split(" ")) {
            String[] a = (tok.endsWith("g") ? tok.substring(0, tok.length() - 1) : tok).split("[,:]");
            recent.add(new int[]{Integer.parseInt(a[1]) * W + Integer.parseInt(a[0]), Integer.parseInt(a[2])});
        }
        recent.sort((p, q) -> Integer.compare(q[1], p[1]));
        for (int[] r : recent) {
            for (String wake : new String[]{"wake", "wakeAround"}) {
                if (r[1] <= 5) WaterBoards1223LogicTests.method("WaterFlowModel", wake, int.class, int.class).invoke(m, r[0], Math.max(0, 4 - r[1]));
            }
        }
        return m;
    }

    /** The board reads of a fixture file, and into {@code gates} the cells of each lever's gates. */
    static List<Dump> read(String file, int[][] gates) throws java.io.IOException {
        List<Dump> dumps = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                WaterOneFlow1222LogicTests.class.getResourceAsStream("/testkit-logic/" + file), StandardCharsets.UTF_8))) {
            for (String l = in.readLine(); l != null; l = in.readLine()) lines.add(l);
        }
        for (int n = 0; n < lines.size(); n++) {
            String[] p = lines.get(n).split(" ");
            if (p[0].equals("GATES")) {
                int[] cells = new int[p.length - 2];
                for (int k = 2; k < p.length; k++) {
                    String[] xy = p[k].split(",");
                    cells[k - 2] = Integer.parseInt(xy[1]) * W + Integer.parseInt(xy[0]);
                }
                gates[Integer.parseInt(p[1])] = cells;
            } else if (p[0].equals("PLAN")) {
                String[] rows = new String[H];
                for (int k = 0; k < H; k++) rows[k] = lines.get(n + 1 + k);
                dumps.add(new Dump(Integer.parseInt(p[1]), Long.parseLong(p[2]), Integer.parseInt(p[3]), rows,
                        lines.get(n + 1 + H).substring("pending".length()).trim()));
                n += H + 1;
            }
        }
        return dumps;
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        try {
            int[][] gap = new int[7][7];
            for (int a = 0; a < 7; a++) {
                for (int b = 0; b < 7; b++) {
                    double dist = Math.hypot(LEVER_XZ[a][0] - LEVER_XZ[b][0], LEVER_XZ[a][1] - LEVER_XZ[b][1]);
                    gap[a][b] = 10 + 3 * (int) Math.ceil(Math.max(0, dist - 4));
                }
            }
            Class<?> cls = Class.forName(PLANNER);
            Method planMethod = null;
            for (Method m : cls.getMethods()) if (m.getName().equals("plan")) planMethod = m;
            if (planMethod == null) throw new NoSuchMethodException("WaterReplanner.plan");
            for (long lead : leads) {
                for (String file : new String[]{"water-hisboard3-1222.txt", "water-simboard0-1222.txt"}) {
                    plans(file, file.contains("his") ? 39 : 26, lead, cls, planMethod, gap, problems);
                }
            }
            setting(problems);
        } catch (Throwable t) {
            problems.add("threw: " + t + (t.getCause() == null ? "" : " / " + t.getCause()));
        }
        for (String p : problems) {
            System.out.println("[" + name + "] FAIL: " + p);
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("; ", problems));
        }
        System.out.println("[" + name + "] PASS");
    }

    /** A board read and its plan, with the search it took: 0 for the first. */
    private record Made(Dump d, Object model, boolean running, Object planner, Object plan, int rung) {
    }

    /** Plans every board read of {@code file} ({@code want} of them) with no click before {@code lead} and notes what is wrong with its clicks. */
    private void plans(String file, int want, long lead, Class<?> cls, Method planMethod, int[][] gap, List<String> problems) throws Exception {
        int[][] gates = new int[7][];
        List<Dump> dumps = read(file, gates);
        int planned = 0;
        int first = 0;
        int byItself = 0;
        int[] margins = new int[9];
        List<Callable<Made>> searches = new ArrayList<>();
        for (Dump d : dumps) {
            Object m = model(d, gates);
            searches.add(() -> {
                boolean running = (Boolean) inv(m, "busy");
                for (int rung = 0; ; rung++) {
                    Object planner = cls.getConstructor(int[].class, int[][].class, long.class)
                            .newInstance(OUTLETS, gap, System.nanoTime() + BUDGETS_MS[rung] * 1_000_000L);
                    Object plan = planMethod.invoke(planner, m, d.shut(), lead, List.of());
                    if (rung == BUDGETS_MS.length - 1 || (Boolean) inv(plan, "ok")) return new Made(d, m, running, planner, plan, rung);
                }
            });
        }
        for (Made made : sideBySide(searches)) {
            Dump d = made.d();
            Object m = made.model();
            boolean running = made.running();
            Object planner = made.planner();
            Object plan = made.plan();
            String where = file.substring(6, file.indexOf('-', 6)) + " lead " + lead + " plan " + d.plan() + " (tick " + d.tick() + ", doors shut " + d.shut() + ", water " + (running ? "running" : "at rest") + ")";
            List<?> clicks = (List<?>) inv(plan, "clicks");
            if (!(Boolean) inv(plan, "ok")) {
                problems.add(where + ": no whole plan (" + clicks.size() + " clicks, done in " + inv(plan, "done") + " ticks)");
                continue;
            }
            if (clicks.isEmpty()) {
                byItself++;
                continue;
            }
            planned++;
            if (made.rung() == 0) first++;
            margins[(Integer) inv(plan, "margin")]++;
            if ((Long) cls.getMethod("done", Class.forName(MODEL), int.class, List.class).invoke(planner, m, d.shut(), clicks) < 0) {
                problems.add(where + ": its clicks do not finish the board in the water model: " + clicks);
            }
            long prev = Long.MIN_VALUE;
            for (Object c : clicks) {
                long tick = (Long) inv(c, "tick");
                if (tick < prev) problems.add(where + ": its clicks are out of order: " + clicks);
                prev = tick;
            }
            if (!running) continue;
            long firstTick = (Long) inv(clicks.get(0), "tick");
            if (firstTick < lead) problems.add(where + ": the first click is " + firstTick + " ticks after the read (lead " + lead + ")");
            if ((Integer) inv(plan, "timedFrom") != 0) problems.add(where + ": not every click has a time (timed from click " + inv(plan, "timedFrom") + ")");
        }
        System.out.println("[" + name + "] " + file + ", lead " + lead + ": " + dumps.size() + " boards, " + planned + " whole plans (" + first + " in the first "
                + BUDGETS_MS[0] + " ms; margin 8: " + margins[8] + ", 6: " + margins[6] + ", 4: " + margins[4] + ", 2: " + margins[2] + ", 0: " + margins[0]
                + "), " + byItself + " the water finishes by itself");
        if (dumps.size() != want) problems.add(file + ": " + dumps.size() + " boards read (want " + want + ")");
        if (planned + byItself < want && problems.isEmpty()) problems.add(file + ": only " + planned + " boards got clicks");
    }
}
