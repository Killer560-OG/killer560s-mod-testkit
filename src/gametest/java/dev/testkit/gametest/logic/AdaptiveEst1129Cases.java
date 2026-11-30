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
 * Autopilot prices a route by its own nodes (autoroutes.RouteTimes: each node kind's cost learned from every timed route),
 * and a route's correction factor is tagged with the route's content, so an edit starts over. Pure estimator, no world:
 * <ul>
 *   <li>1129-logic-apestimate-routeedit: a route learns a factor from three slow runs; the same route edited in place (a
 *       node removed, a path re-planned with more warps, as he did to Cages at 21:54) is priced at once by its new nodes
 *       with no factor, and the same content read back from its saved form is still the old route's. On an origin jar
 *       (one room factor for every version of the route) the edited route keeps the old factor and this fails.</li>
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

    private static boolean has(String cls, String method) {
        for (Method m : Mod.cls(cls).getDeclaredMethods()) {
            if (m.getName().equals(method)) {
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

    private static Object cand(String room, double seconds) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", "SECRET"), room, 1.0, seconds, false, -1);
    }

    /** Autopilot's estimate of {@code route} for {@code room} as candidates() makes it, in the room off its start node. */
    private static double estimate(String room, Object route) throws Exception {
        double work = (Double) Mod.staticCall(EST, "routeWork", room, route, 2.0);
        return (Double) Mod.call(Mod.staticCall(EST, "corrected", cand(room, work), 0.0), "seconds");
    }

    /** One run of {@code route} taken and ended after {@code took} seconds, as begin() and closeCurrent() do it. */
    private static void ran(String room, Object route, double took) throws Exception {
        double work = (Double) Mod.staticCall(EST, "routeWork", room, route, 2.0);
        Object c = Mod.staticCall(EST, "corrected", cand(room, work), 0.0);
        Mod.staticCall(EST, "began", c);
        Mod.staticCall(EST, "learnStarted", "SECRET:" + room, took, (Double) Mod.call(c, "seconds"), 0.0);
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
        if (!has(EST, "routeWork")) {
            // An origin jar: a route is 1 s + its seconds a node, corrected by one factor for the room and kind.
            double perNode = ((Number) Mod.field(EST, "ROUTE_SECONDS_PER_NODE_START")).doubleValue();
            String key = "SECRET:" + room;
            for (int i = 0; i < 3; i++) {
                double est = (Double) Mod.staticCall(EST, "corrected", key, 1.0 + perNode * 5, 0.0);
                Mod.staticCall(EST, "learn", key, 3.0 * (1.0 + perNode * 5), est, 0.0);
            }
            double edited = 1.0 + perNode * 4;
            double priced = (Double) Mod.staticCall(EST, "corrected", key, edited, 0.0);
            c.check("the edited route is priced by its own nodes, not the old route's factor",
                    Math.abs(priced - edited) < 1e-6, String.format(Locale.US,
                            "its nodes say %.2f s, the estimate carries the old route's factor: %.2f s", edited, priced));
            return;
        }
        Mod.staticCall(EST, "resetForTest");
        Object r = cages(room);
        double fresh = estimate(room, r);
        double own = (Double) Mod.staticCall(TIMES, "seconds", r);
        c.near("an untimed route is its nodes plus the warp onto its start node", own + 0.3, fresh, 1e-9);
        c.check("its nodes cost something", own > 0.5 && own < 5.0, "nodes " + own);
        for (int i = 0; i < 3; i++) {
            ran(room, r, fresh * 3);
        }
        double learned = estimate(room, r);
        c.check("three runs at 3x the estimate raise it (the factor acted)", learned > fresh * 2.0,
                String.format(Locale.US, "fresh %.2f s, after three slow runs %.2f s", fresh, learned));
        String before = (String) Mod.staticCall(TIMES, "hash", r);
        Object back = Mod.staticCall("autoroutes.RouteStore", "routeFromJson", room,
                Mod.staticCall("autoroutes.RouteStore", "routeToJson", r));
        c.eq("the route read back from its saved form has the same content tag", before,
                Mod.staticCall(TIMES, "hash", back));
        c.near("and still carries its factor", learned, estimate(room, back), 1e-9);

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
        double edited = estimate(room, r);
        double editedNodes = (Double) Mod.staticCall(TIMES, "seconds", r) + 0.3;
        c.near("the edited route is priced at once by its new nodes, with no factor", editedNodes, edited, 1e-9);
        c.check("and not with the old route's factor", edited < learned / 1.5,
                String.format(Locale.US, "old route %.2f s, edited %.2f s", learned, edited));

        // The store keeps the tag over a reload (what a restart does): the edited route stays unfactored, the old content keeps its factor.
        Mod.staticCall(EST, "resetForTest");
        c.near("after a reload the edited route is still its nodes", editedNodes, estimate(room, r), 1e-9);
        c.near("after a reload the old content still has its factor", learned, estimate(room, cages(room)), 1e-6);

        // One run of the edited route at its estimate: its own factor starts (toward 1, by one sample).
        ran(room, r, edited);
        c.near("a run of the edited route at its estimate leaves it there", edited, estimate(room, r), 1e-6);
        c.check("the old content's factor is gone once the edited route is timed",
                Math.abs(estimate(room, cages(room)) - ((Double) Mod.staticCall(TIMES, "seconds", cages(room)) + 0.3)) < 1e-6,
                "old content now " + estimate(room, cages(room)));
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
        if (!Mod.has(TIMES)) {
            c.check("a route is priced by its own nodes (autoroutes.RouteTimes)", false, "not in this jar");
            return;
        }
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
                double work = (Double) Mod.staticCall(EST, "routeWork", "Zz" + a.room, r, a.travel == 0 ? 2.0 : -1.0);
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
