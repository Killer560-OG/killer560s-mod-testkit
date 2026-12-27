package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;

/**
 * ap-adaptive-estimates-1129 (killer560 11-29: "if i change my auto routes it should auto know that a rooms time will
 * change and be able to guess how long it now takes ... in case someone isnt using my designated routes"). Dungeons
 * Autopilot prices a route by its own whole runs and, until it has one, by its nodes (autoroutes.RouteTimes: each node
 * kind's cost learned from every timed route). Pure estimator, no world:
 * <ul>
 *   <li>1129-logic-apestimate-routeedit: three slow whole runs raise a route's price; the same route edited in place (a node
 *       removed, a path re-planned with more warps, as he did to Cages at 21:54) is priced at once by its new nodes, and the
 *       same content read back from its saved form is still the old route's.</li>
 *   <li>1223-logic-ap-roomtimes (his 12-23 runs): nine whole runs of a room's route, each decided while the room's clear is
 *       weighed too, price it at the time they took. An origin jar learns them under the clear's tag and factor and stays
 *       over half a second off. A route left early teaches nothing; origin took its short time for the whole route's.</li>
 *   <li>1129-logic-apestimate-untimed: his 159 whole Autopilot route runs of 11-29 (testkit-logic/adaptest1129-routes.tsv,
 *       made by killer560s-mod-logs/adaptest-1129/fixture.py). The rooms are split in two by name; one half's runs are fed
 *       through the Auto Routes hooks (began / completed, as RouteExecutor calls them) and the other half, never timed, is
 *       priced from its nodes; then the other way round. Measured offline the same way: mean abs error 0.86 s, median
 *       relative error 23.9%, sum of estimates 1.02x the real sum; the old 1 s + 0.26 s a node with no factor: 1.11 s,
 *       35.3%, 1.14x, and the estimates the mod logged that night (factors learned): 1.03 s, 26.3%, 1.10x. Bounds: median
 *       relative error 30%, mean abs 1.0 s, sum 0.85..1.2x.</li>
 * </ul>
 */
final class AdaptiveEst1129Cases {
    private static final String EST = "autosecret.AutopilotEstimates";
    private static final String TIMES = "autoroutes.RouteTimes";
    private static final String P = "autosecret.AutopilotPlanner";

    private AdaptiveEst1129Cases() {
    }

    /** A jar that times whole runs of a route; an older one keeps a factor per room on the whole action. */
    private static boolean timesRuns() {
        for (Method m : Mod.cls(TIMES).getDeclaredMethods()) {
            if (m.getName().equals("ranWhole")) {
                return true;
            }
        }
        return false;
    }

    /** A node of {@code type} at a place of its own; {@code await} waits for a secret; {@code warps} saved warps. */
    private static Object node(String type, boolean await, int warps, int place) throws Exception {
        Class<?> nc = Mod.cls("autoroutes.RouteNode");
        Object n = nc.getConstructor(Mod.cls("autoroutes.RouteNode$Type"), double.class, double.class, double.class,
                float.class, float.class, int.class).newInstance(Mod.enumValue("autoroutes.RouteNode$Type", type),
                place + 0.5, 70.0, place * 2 + 0.5, 0f, 0f, 0);
        nc.getField("awaitEnabled").setBoolean(n, await);
        @SuppressWarnings("unchecked")
        List<Object> hops = (List<Object>) nc.getField("pathHops").get(n);
        Class<?> hc = Mod.cls("autoroutes.RouteNode$PathHop");
        for (int i = 0; i < warps; i++) {
            hops.add(hc.getConstructor(double.class, double.class, double.class, float.class, float.class,
                    net.minecraft.core.BlockPos.class, double.class, double.class, double.class)
                    .newInstance(0.0, 0.0, 0.0, 0f, 0f, new net.minecraft.core.BlockPos(place, 69, i), 0.0, 0.0, 0.0));
        }
        return n;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> nodes(Object route) {
        return (List<Object>) Mod.call(route, "nodes");
    }

    private static Object route(String room) throws Exception {
        return Mod.cls("autoroutes.Route").getConstructor(String.class).newInstance(room);
    }

    private static Object cand(String kind, String room, double seconds) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", kind), room, 1.0, seconds, false, -1);
    }

    private static double seconds(Object route) {
        return (Double) Mod.staticCall(TIMES, "seconds", route);
    }

    /** {@code room}'s SECRET candidate as a decision prices it from the room's door, its clear weighed right after it. */
    private static Object decided(String room, Object route) throws Exception {
        double work = timesRuns() ? (Double) Mod.staticCall(EST, "routeWork", route, -1.0)
                : (Double) Mod.staticCall(EST, "routeWork", room, route, -1.0);
        Object secret = Mod.staticCall(EST, "corrected", cand("SECRET", room, work), 0.0);
        Mod.staticCall(EST, "corrected", cand("CLEAR", room, 1.0), 0.0);
        return secret;
    }

    private static double price(String room, Object route) throws Exception {
        return (Double) Mod.call(decided(room, route), "seconds");
    }

    /** One action, decided, begun and closed as Autopilot does it: its route run whole in {@code ticks}, or left at that tick. */
    private static void act(String room, Object route, long ticks, boolean whole) throws Exception {
        Object c = decided(room, route);
        if (!timesRuns()) {
            Mod.staticCall(EST, "began", c);
        }
        List<Object> n = nodes(route);
        for (int i = 0; i < (whole ? n.size() : 1); i++) {
            Mod.staticCall(TIMES, "began", route, n.get(i), ticks * i / n.size());
        }
        if (whole) {
            Mod.staticCall(TIMES, "completed", route, ticks);
        }
        if (whole && timesRuns()) {
            Mod.staticCall(TIMES, "ranWhole", route, ticks);
        }
        if (!timesRuns()) {
            Mod.staticCall(EST, "learnStarted", "SECRET:" + room, ticks / 20.0, (Double) Mod.call(c, "seconds"), 0.0);
        }
    }

    static void roomTimes(LogicCase c) throws Exception {
        Mod.staticCall(EST, "resetForTest");
        Mod.staticCall(TIMES, "resetForTest");
        String room = "ZzRoomTimes" + System.nanoTime();
        Object r = cages(room);
        double nodes = price(room, r);
        c.check("its nodes price it well under what it takes", nodes > 0.5 && nodes < 3.5, "nodes " + nodes);
        for (int i = 0; i < 9; i++) {
            act(room, r, 100, true);
        }
        double whole = price(room, r);
        c.check("nine whole runs of 5.0 s price the room at 5.0 s", Math.abs(whole - 5.0) <= 0.5,
                String.format(Locale.US, "priced %.2f s (its nodes said %.2f s)", whole, nodes));
        for (int i = 0; i < 9; i++) {
            act(room, r, 10, false);
        }
        c.near("nine runs left after half a second change nothing", whole, price(room, r), 1e-9);
        c.near("a go-back for every node costs the whole run", seconds(r), (Double) Mod.staticCall(TIMES, "seconds", r, nodes(r)), 1e-9);
        if (timesRuns()) {
            double one = (Double) Mod.staticCall(TIMES, "seconds", r, List.of(nodes(r).get(3)));
            c.check("a go-back for one node costs that node", one < 2.0, "one node " + one);
            Object trap = cages("New Trap");
            double before = (Double) Mod.staticCall(EST, "trapRouteWork", "New Trap", true, trap, -1.0);
            c.near("New Trap's Just Cleared route starts at its measured time", 8.2, before, 1e-9);
            for (int i = 0; i < 9; i++) {
                Mod.staticCall(TIMES, "ranWhole", trap, 120L);
            }
            double after = (Double) Mod.staticCall(EST, "trapRouteWork", "New Trap", true, trap, -1.0);
            c.check("and is priced by its own runs once it has them", Math.abs(after - 6.0) <= 0.5, "nine runs of 6.0 s: " + after);
        }
        Mod.staticCall(EST, "resetForTest");
        Mod.staticCall(TIMES, "resetForTest");
    }

    /** Cages before his 21:54 edit: path (waits a secret, 3 warps) > arrival, path (waits, 3 warps) > breaker > arrival. */
    private static Object cages(String room) throws Exception {
        Object r = route(room);
        nodes(r).addAll(List.of(node("PATH", true, 3, 1), node("PATH", false, 0, 2), node("PATH", true, 3, 3),
                node("DUNGEON_BREAKER", false, 0, 4), node("PATH", false, 0, 5)));
        return r;
    }

    static void routeEdit(LogicCase c) throws Exception {
        String room = "ZzAdaptiveCages" + System.nanoTime();
        Mod.staticCall(TIMES, "resetForTest");
        Object r = cages(room);
        double own = seconds(r);
        c.near("an untimed route is its nodes plus the warp onto its start node", own + 0.3,
                (Double) Mod.staticCall(EST, "routeWork", r, 2.0), 1e-9);
        c.check("its nodes cost something", own > 0.5 && own < 5.0, "nodes " + own);
        for (int i = 0; i < 3; i++) {
            Mod.staticCall(TIMES, "ranWhole", r, Math.round(own * 60));
        }
        double learned = seconds(r);
        c.check("three runs at 3x its nodes' price raise it", learned > own * 2.0,
                String.format(Locale.US, "nodes %.2f s, after three slow runs %.2f s", own, learned));
        String before = (String) Mod.staticCall(TIMES, "hash", r);
        Object back = Mod.staticCall("autoroutes.RouteStore", "routeFromJson", room,
                Mod.staticCall("autoroutes.RouteStore", "routeToJson", r));
        c.eq("the route read back from its saved form has the same content tag", before,
                Mod.staticCall(TIMES, "hash", back));
        c.near("and still carries its time", learned, seconds(back), 1e-9);

        // His edit, on the same route object: the breaker and its arrival go, the second path re-planned to 5 warps.
        List<Object> n = nodes(r);
        n.remove(4);
        n.remove(3);
        n.add(node("PATH", false, 0, 6));
        @SuppressWarnings("unchecked")
        List<Object> hops = (List<Object>) Mod.field(n.get(2), "pathHops");
        hops.add(hops.get(0));
        hops.add(hops.get(1));
        c.check("the edit gives a new content tag", !before.equals(Mod.staticCall(TIMES, "hash", r)), before);
        double edited = (Double) Mod.staticCall(TIMES, "nodeSeconds", r, n);
        c.near("the edited route is priced at once by its new nodes", edited, seconds(r), 1e-9);
        c.check("and not at the old route's time", edited < learned / 1.5,
                String.format(Locale.US, "old route %.2f s, edited %.2f s", learned, edited));

        // The store keeps the tag over a reload (what a restart does): the edited route stays at its nodes, the old content keeps its time.
        Mod.call(Mod.field(TIMES, "RUNS"), "reloadForTest");
        c.near("after a reload the edited route is still its nodes", edited, seconds(r), 1e-9);
        c.near("after a reload the old content still has its time", learned, seconds(cages(room)), 0.01);

        // One run of the edited route: its own time starts, and the old content's is gone.
        Mod.staticCall(TIMES, "ranWhole", r, 200L);
        c.near("a run of the edited route counts as much as its nodes", (10.0 + edited) / 2, seconds(r), 1e-9);
        c.near("the old content is back at its nodes", own, seconds(cages(room)), 1e-9);
        Mod.staticCall(TIMES, "resetForTest");
    }

    private record Act(String room, double took, double travel, double logged, long ticks, List<String[]> nodes) {
    }

    private static List<Act> fixture() throws Exception {
        List<Act> out = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(AdaptiveEst1129Cases.class
                .getResourceAsStream("/testkit-logic/adaptest1129-routes.tsv"), StandardCharsets.UTF_8))) {
            String l = in.readLine();
            while ((l = in.readLine()) != null) {
                String[] p = l.split("\t");
                List<String[]> ns = new ArrayList<>();
                for (String s : p[5].split(";")) {
                    ns.add(s.split(":"));
                }
                out.add(new Act(p[0], Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3]),
                        Long.parseLong(p[4]), ns));
            }
        }
        return out;
    }

    private static int fold(String room) {
        CRC32 crc = new CRC32();
        crc.update(room.getBytes(StandardCharsets.UTF_8));
        return (int) (crc.getValue() % 2);
    }

    static void untimed(LogicCase c) throws Exception {
        List<Act> acts = fixture();
        c.check("the fixture holds his 11-29 route runs", acts.size() >= 150, acts.size() + " runs");
        Mod.staticCall(EST, "resetForTest");
        Mod.staticCall(TIMES, "resetForTest");
        List<double[]> pairs = new ArrayList<>();   // {estimate, real, logged}
        double sumEst = 0;
        double sumReal = 0;
        double sumLogged = 0;
        for (int f = 0; f < 2; f++) {
            // Learn from the other half's runs through the hooks Auto Routes calls, in the order the nodes fired.
            for (Act a : acts) {
                if (fold(a.room) == f) {
                    continue;
                }
                Object r = build(a);
                List<Object> n = nodes(r);
                List<Integer> order = new ArrayList<>();
                for (int i = 0; i < n.size(); i++) {
                    order.add(i);
                }
                order.sort((x, y) -> Integer.compare(Integer.parseInt(a.nodes.get(x)[4]), Integer.parseInt(a.nodes.get(y)[4])));
                for (int i : order) {
                    Mod.staticCall(TIMES, "began", r, n.get(i), Long.parseLong(a.nodes.get(i)[3]));
                }
                Mod.staticCall(TIMES, "completed", r, a.ticks);
            }
            for (Act a : acts) {
                if (fold(a.room) != f) {
                    continue;
                }
                Object r = build(a);
                double work = (Double) Mod.staticCall(EST, "routeWork", r, a.travel == 0 ? 2.0 : -1.0);
                double est = a.travel + work;
                pairs.add(new double[]{est, a.took, a.logged});
                sumEst += est;
                sumReal += a.took;
                sumLogged += a.logged;
            }
            Mod.staticCall(TIMES, "resetForTest");
        }
        double abs = 0;
        double absLogged = 0;
        List<Double> rel = new ArrayList<>();
        for (double[] p : pairs) {
            abs += Math.abs(p[0] - p[1]);
            absLogged += Math.abs(p[2] - p[1]);
            rel.add(Math.abs(p[0] - p[1]) / p[1]);
        }
        Collections.sort(rel);
        double med = rel.size() % 2 == 1 ? rel.get(rel.size() / 2) : (rel.get(rel.size() / 2 - 1) + rel.get(rel.size() / 2)) / 2;
        abs /= pairs.size();
        absLogged /= pairs.size();
        System.out.println(String.format(Locale.US, "[1129-logic-apestimate-untimed] %d untimed routes: mean abs error %.2f s,"
                        + " median relative error %.1f%%, sum %.2fx real (as logged that night: %.2f s, %.2fx)", pairs.size(), abs,
                med * 100, sumEst / sumReal, absLogged, sumLogged / sumReal));
        c.check("median relative error within 30%", med <= 0.30, String.format(Locale.US, "%.1f%%", med * 100));
        c.check("mean abs error within 1.0 s", abs <= 1.0, String.format(Locale.US, "%.2f s", abs));
        double ratio = sumEst / sumReal;
        c.check("the estimates sum to 0.85..1.2x the real time", ratio >= 0.85 && ratio <= 1.2,
                String.format(Locale.US, "%.2fx", ratio));
    }

    private static Object build(Act a) throws Exception {
        Object r = route("Zz" + a.room);
        List<Object> n = nodes(r);
        int i = 0;
        for (String[] s : a.nodes) {
            n.add(node(s[0], "a".equals(s[1]), Integer.parseInt(s[2]), i++));
        }
        return r;
    }
}
