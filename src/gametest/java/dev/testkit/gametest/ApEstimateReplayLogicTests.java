package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1129-logic-apestimate-replay (mod branch ac-estimate-1129, killer560 2026-11-29: "the estimated time is really far off").
 * Replays the 370 finished Dungeons Autopilot actions of his 11-29 F7 Solo runs (kind, room, real seconds, the trip's
 * estimate, a route's node count; {@code testkit-logic/acest1129-actions.tsv}, made from his log by
 * {@code killer560s-mod-logs/acest1129/measure.py}) through the mod's estimator in the order they happened: each action is
 * estimated before the estimator learns from it. The estimates the mod logged that night are in the same file: mean
 * absolute error 3.24 s on actions of 3.4 s (clears 1.3, routes 3.3, puzzles 11.5; sum of estimates 1.78x the real sum).
 * Measured offline with the new estimator: 1.15 s (0.83 / 1.27 / 2.01; 1.12x) on the first pass and 0.76 s once the
 * per-room factors are known. The bounds are about 1.3x those measurements and under half the old error.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ApEstimateReplayLogicTests implements FabricClientGameTest {
    private static final String NAME = "1129-logic-apestimate-replay";
    private static final String EST = "com.killer560.hub.autosecret.AutopilotEstimates";
    private static final String PILOT = "com.killer560.hub.autosecret.Autopilot";
    private static final String[] KINDS = {"CLEAR", "SECRET", "PUZZLE"};
    private static final double[] BOUND = {1.1, 1.7, 3.0};

    private record Action(String kind, String room, double took, double logged, double travel, int nodes) {
    }

    private static double call(String cls, String method, Class<?>[] types, Object... args) {
        return (Double) ModUnderTest.staticCall(cls, method, types, args);
    }

    private static double field(String name) throws ReflectiveOperationException {
        var f = Class.forName(EST).getDeclaredField(name);
        f.setAccessible(true);
        return f.getDouble(null);
    }

    /** One pass over the night, as Autopilot.candidates / closeCurrent do it; returns {mae all, clear, secret, puzzle, sum est / sum real}. */
    private static double[] replay(List<Action> actions) throws ReflectiveOperationException {
        double floor = field("WORK_FLOOR");
        double clear = field("CLEAR_SECONDS_START");
        double perNode = field("ROUTE_SECONDS_PER_NODE_START");
        int clears = 0;
        double[] err = new double[3];
        int[] n = new int[3];
        double sumEst = 0;
        double sumReal = 0;
        for (Action a : actions) {
            int k = a.kind.equals("CLEAR") ? 0 : a.kind.equals("SECRET") ? 1 : 2;
            double work = k == 0 ? call("com.killer560.hub.autoclear.RoomClearTable", "scaled",
                    new Class<?>[]{String.class, double.class}, a.room, clear)
                    : k == 1 ? call(EST, "trapRouteSeconds", new Class<?>[]{String.class, int.class, double.class}, a.room,
                    Math.max(0, a.nodes), perNode)   // New Trap's measured route (newtrap-corner-1129), else base + perNode * nodes
                    : call(EST, "puzzleSeconds", new Class<?>[]{String.class}, a.room);
            String key = "Zz" + a.kind + ":" + a.room;   // never a real room's key: the client's other cases keep theirs
            double est = call(EST, "corrected", new Class<?>[]{String.class, double.class, double.class}, key,
                    a.travel + work, a.travel);
            err[k] += Math.abs(est - a.took);
            n[k]++;
            sumEst += est;
            sumReal += a.took;
            double real = Math.max(floor, a.took - a.travel);
            if (k == 0) {
                clear = call(PILOT, "learnClear", new Class<?>[]{double.class, int.class, double.class}, clear, clears++, real);
            } else if (k == 1 && a.nodes > 0) {
                perNode = call(EST, "learnRoute", new Class<?>[]{double.class, int.class}, real, a.nodes);
            }
            if (k != 1 || a.nodes > 0) {
                ModUnderTest.staticCall(EST, "learn", new Class<?>[]{String.class, double.class, double.class, double.class},
                        new Object[]{key, a.took, est, a.travel});
            }
        }
        return new double[]{(err[0] + err[1] + err[2]) / actions.size(), err[0] / n[0], err[1] / n[1], err[2] / n[2],
            sumEst / sumReal};
    }

    private static String line(String what, double[] r) {
        return String.format(Locale.US, "[%s] %s: mean abs error %.2f s (CLEAR %.2f, SECRET %.2f, PUZZLE %.2f), sum est / sum real %.2f",
                NAME, what, r[0], r[1], r[2], r[3], r[4]);
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        ctx.runOnClient(mc -> {
            try {
                List<Action> actions = new ArrayList<>();
                double[] logged = new double[5];
                int[] n = new int[3];
                double sumEst = 0;
                double sumReal = 0;
                try (BufferedReader in = new BufferedReader(new InputStreamReader(
                        ApEstimateReplayLogicTests.class.getResourceAsStream("/testkit-logic/acest1129-actions.tsv"),
                        StandardCharsets.UTF_8))) {
                    String l = in.readLine();   // header
                    while ((l = in.readLine()) != null) {
                        String[] p = l.split("\t");
                        Action a = new Action(p[2], p[3], Double.parseDouble(p[4]), Double.parseDouble(p[5]),
                                Double.parseDouble(p[6]), Integer.parseInt(p[9]));
                        actions.add(a);
                        int k = a.kind.equals("CLEAR") ? 0 : a.kind.equals("SECRET") ? 1 : 2;
                        logged[0] += Math.abs(a.logged - a.took);
                        logged[k + 1] += Math.abs(a.logged - a.took);
                        n[k]++;
                        sumEst += a.logged;
                        sumReal += a.took;
                    }
                }
                if (actions.size() < 300) {
                    problems.add("only " + actions.size() + " actions read from the fixture");
                    return;
                }
                logged[0] /= actions.size();
                for (int k = 0; k < 3; k++) {
                    logged[k + 1] /= n[k];
                }
                logged[4] = sumEst / sumReal;
                System.out.println(line("as the mod logged that night (" + actions.size() + " actions)", logged));

                ModUnderTest.staticCall(EST, "resetForTest", new Class<?>[0], new Object[0]);
                double[] first = replay(actions);
                System.out.println(line("replayed, nothing known at the start", first));
                if (first[0] >= 1.5) {
                    problems.add(String.format(Locale.US, "mean abs error %.2f s (bound 1.5; the old estimates: %.2f)", first[0], logged[0]));
                }
                for (int k = 0; k < 3; k++) {
                    if (first[k + 1] >= BOUND[k]) {
                        problems.add(String.format(Locale.US, "%s mean abs error %.2f s (bound %.1f)", KINDS[k], first[k + 1], BOUND[k]));
                    }
                }
                if (first[4] < 0.9 || first[4] > 1.3) {
                    problems.add(String.format(Locale.US, "the estimates sum to %.2fx the real time (bound 0.9..1.3)", first[4]));
                }

                // The estimator acted: rooms learned a factor, and it is what the shared store holds after a restart.
                Class<?>[] s = {String.class};
                double pit = call(EST, "factor", s, "ZzCLEAR:Layers");
                double boulder = call(EST, "factor", s, "ZzPUZZLE:Boulder");
                if (pit == 1.0 || boulder == 1.0) {
                    problems.add("no factor was learned (CLEAR Layers " + pit + ", PUZZLE Boulder " + boulder + ")");
                }
                if (call(EST, "factor", s, "ZzCLEAR:No Such Room") != 1.0) {
                    problems.add("a room never done has a factor");
                }
                ModUnderTest.staticCall(EST, "resetForTest", new Class<?>[0], new Object[0]);
                double kept = call(EST, "factor", s, "ZzCLEAR:Layers");
                if (Math.abs(kept - pit) > 0.02) {
                    problems.add("CLEAR Layers' factor was " + pit + " and reads " + kept + " after a reload from the store");
                }
                double[] second = replay(actions);
                System.out.println(line("replayed again with the stored factors", second));
                if (second[0] >= 1.0) {
                    problems.add(String.format(Locale.US, "with the stored factors: mean abs error %.2f s (bound 1.0)", second[0]));
                }
                // The estimate of one slow 1-node route no longer moves every route (the old average went to 4.98 s a node).
                ModUnderTest.staticCall(EST, "resetForTest", new Class<?>[0], new Object[0]);
                double node = call(EST, "learnRoute", new Class<?>[]{double.class, int.class}, 13.0, 1);
                if (node > 0.7) {
                    problems.add("one 13 s 1-node route took the seconds a node to " + node);
                }
            } catch (Throwable t) {
                problems.add("threw: " + t + (t.getCause() == null ? "" : " / " + t.getCause()));
            }
        });
        for (String p : problems) {
            System.out.println("[" + NAME + "] FAIL: " + p);
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
