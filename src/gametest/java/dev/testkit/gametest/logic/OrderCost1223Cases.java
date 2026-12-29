package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.BooleanSupplier;

/**
 * 1223-logic-ap-order-cost (mod ap-decide-hitch-1223): in killer560's Auto Clear runs of 12-21 to 12-23 each of Dungeons
 * Autopilot's decisions with 13 or more rooms left held the client thread for 16 to 131 ms (91 of 330), one with up to 12
 * rooms for 4. Past 12 rooms the order is searched: every move added the whole way up again, five times the nodes it was
 * meant to have were looked at, and each search cleared a 16 MB table. The same decision now takes a tenth of the time and
 * no such table. Measured against the exact answer for 12 rooms on the same thread, so a busy PC does not change the
 * outcome. The orders stay the ones the slow search found.
 */
final class OrderCost1223Cases {
    private static final String P = "autosecret.AutopilotPlanner";
    /** The orders of {@link #floor} 13 to 17 as the search gave them before. */
    private static final String[] BEFORE = {
            "2 5 1 6 7 10 12 0 9 4 8 3 11", "13 6 8 5 12 7 1 11 0 3 10 4 2 9",
            "6 10 7 13 9 4 3 8 12 5 0 1 11 2 14", "3 10 5 14 2 9 4 7 15 0 1 11 8 12 6 13",
            "13 3 5 9 11 2 1 7 16 14 4 0 12 6 8 10 15"};

    private OrderCost1223Cases() {
    }

    /** Made-up floor of {@code n} rooms on a 6 x 6 map, he stands at the last row's place: seconds by map tiles, some trips longer one way. */
    private static double[][] floor(int n) {
        Random r = new Random(1223 + n);
        int[][] at = new int[n + 1][2];
        for (int[] p : at) {
            p[0] = r.nextInt(6);
            p[1] = r.nextInt(6);
        }
        double[][] t = new double[n + 1][n];
        for (int i = 0; i <= n; i++) {
            for (int j = 0; j < n; j++) {
                int tiles = Math.abs(at[i][0] - at[j][0]) + Math.abs(at[i][1] - at[j][1]);
                t[i][j] = i == j ? 0 : 0.9 + 0.35 * tiles + (r.nextInt(6) == 0 ? 1.5 : 0);
            }
        }
        return t;
    }

    /** One Solo 300 decision with every room of {@code t} still to clear: the rooms in the order it wants them. */
    private static String decide(double[][] t) throws Exception {
        int n = t.length - 1;
        List<Object> all = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            all.add(Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                    boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", "CLEAR"), "R" + i, 1.0, 4 + t[n][i], false, -1));
        }
        Object travel = java.lang.reflect.Proxy.newProxyInstance(OrderCost1223Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$Travel")}, (proxy, m, a) -> m.getName().equals("fromHere") ? t[n][room(a[0])]
                        : t[room(a[0])][room(a[1])]);
        Object choice = Mod.cls(P).getMethod("chooseFastest", boolean.class, List.class, Mod.cls(P + "$Travel"), double.class,
                boolean.class, long.class).invoke(null, false, all, travel, 0.0, false, 3_000_000L);
        StringBuilder out = new StringBuilder();
        for (Object k : (List<?>) Mod.call(choice, "tour")) {
            out.append(out.isEmpty() ? "" : " ").append(((String) Mod.call(k, "room")).substring(1));
        }
        return out.toString();
    }

    private static int room(Object key) {
        return Integer.parseInt(((String) key).substring(1));
    }

    static void cost(LogicCase c) throws Exception {
        var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        double[][] twelve = floor(12);
        double[][] between = java.util.Arrays.copyOf(twelve, 12);
        var solve = Mod.cls("autosecret.LeastWarpSearch").getMethod("solve", double[].class, double[][].class, BooleanSupplier.class);
        for (int k = 0; k < 100; k++) {
            solve.invoke(null, twelve[12], between, null);
        }
        for (int n = 13; n <= 17; n++) {
            double[][] t = floor(n);
            String order = decide(t);
            c.check(n + " rooms: the order is the one the slow search gave", order.equals(BEFORE[n - 13]), order);
            for (int k = 0; k < 10; k++) {
                decide(t);
            }
            long bytes = threads.getCurrentThreadAllocatedBytes();
            decide(t);
            bytes = threads.getCurrentThreadAllocatedBytes() - bytes;
            c.check(n + " rooms: a decision makes less than 2 MB of garbage", bytes < 2_000_000, bytes / 1000 + " KB");
            // Processor time comes in steps of 15.6 ms: 40 decisions against 300 exact answers for 12 rooms, in turn.
            long mine = 0;
            long exact = 0;
            for (int turn = 0; turn < 4; turn++) {
                long a = threads.getCurrentThreadCpuTime();
                for (int k = 0; k < 10; k++) {
                    decide(t);
                }
                long b = threads.getCurrentThreadCpuTime();
                for (int k = 0; k < 75; k++) {
                    solve.invoke(null, twelve[12], between, null);
                }
                mine += b - a;
                exact += threads.getCurrentThreadCpuTime() - b;
            }
            double one = mine / 40e6;
            double ref = exact / 300e6;
            c.note(String.format(Locale.US, "%d rooms: %d KB, %.2f ms of processor time; 12 rooms exactly: %.2f ms", n, bytes / 1000, one, ref));
            c.check(n + " rooms: a decision takes no longer than 8 exact answers for 12 rooms", one < 8 * ref,
                    String.format(Locale.US, "%.2f ms against %.2f ms", one, ref));
        }
    }
}
