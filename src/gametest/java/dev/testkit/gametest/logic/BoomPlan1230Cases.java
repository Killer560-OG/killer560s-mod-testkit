package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 1230-logic-boomplan: what a route gives without some of its Superbooms, and which rooms get the few there are.
 */
final class BoomPlan1230Cases {

    private static final String PLAN = "com.killer560.hub.autosecret.BoomPlan";

    private BoomPlan1230Cases() {
    }

    static void run(LogicCase c) throws Exception {
        // Boom the way, warp through it, wait for 2 secrets, boom a tomb, kill, warp away the other way.
        Object route = Mod.cls("autoroutes.Route").getConstructor(String.class).newInstance("Boom Plan Test");
        Object way = add(route, "BOOM", 0, 0f, 0);
        put(way, "start", true);
        add(route, "ETHERWARP", 0, 0f, 0);
        Object waits = add(route, "ETHERWARP", 5, 180f, 2);
        Object tomb = add(route, "BOOM", 9, 0f, 0);
        Object crypt = add(route, "CRYPT", 9, 0f, 0);
        Object last = add(route, "ETHERWARP", 9, 180f, 1);
        Object booms = Mod.cls("autoroutes.RouteBooms").getConstructor(route.getClass(), Mod.cls("autoroutes.RouteCoords$Frame"))
                .newInstance(route, null);
        List<?> nodes = (List<?>) Mod.call(route, "nodes");
        c.check("both booms are still to blow", ((List<?>) Mod.field(booms, "booms")).size() == 2, String.valueOf(Mod.field(booms, "booms")));

        Object all = Mod.call(booms, "without", Set.of());
        c.check("with every boom the whole route runs for all it is worth", kept(all, nodes).size() == 6 && worth(all, 3, nodes) == 3,
                kept(all, nodes).size() + " nodes, " + worth(all, 3, nodes));
        Object noTomb = Mod.call(booms, "without", Set.of(tomb));
        List<?> k = kept(noTomb, nodes);
        c.check("without the tomb's boom only it and its crypt go", k.size() == 4 && !k.contains(tomb) && !k.contains(crypt) && k.contains(last),
                String.valueOf(k.size()));
        c.check("and the secret awaited behind that wall", worth(noTomb, 3, nodes) == 2, String.valueOf(worth(noTomb, 3, nodes)));
        Object noWay = Mod.call(booms, "without", Set.of(way));
        c.check("without the boom that opens the way nothing is left", kept(noWay, nodes).isEmpty() && worth(noWay, 3, nodes) == 0
                && !kept(noWay, nodes).contains(waits), kept(noWay, nodes).size() + " nodes, " + worth(noWay, 3, nodes));

        // Secrets come at 0.1 score a second elsewhere. A route worth 2 score in 30 s: without it 20 s go on replacing it, less the 30
        // it would have taken, nothing lost. One worth 4 score in 10 s: 30 s lost.
        double slow = price(2, 30, 0, 0);
        double quick = price(4, 10, 0, 0);
        c.check("leaving a slow route costs no time, a quick one 30 s", slow == 0 && Math.abs(quick + 30) < 0.01, slow + ", " + quick);
        c.check("of two parts that lose no time the one with more score", price(2, 30, 2, 30) > slow, price(2, 30, 2, 30) + " " + slow);

        // Three rooms: 1 boom for 1.0, 2 booms for 3.0 (none for one), 1 boom for 1.6.
        double[][] rooms = {{0, 1.0}, {0, 0, 3.0}, {0.5, 1.6}};
        c.check("no Superboom: every route without its booms", spend(rooms, 0).equals(List.of(0, 0, 0)), String.valueOf(spend(rooms, 0)));
        c.check("one: where it adds the most", spend(rooms, 1).equals(List.of(0, 0, 1)), String.valueOf(spend(rooms, 1)));
        c.check("two: both in the room that needs two", spend(rooms, 2).equals(List.of(0, 2, 0)), String.valueOf(spend(rooms, 2)));
        c.check("three", spend(rooms, 3).equals(List.of(0, 2, 1)), String.valueOf(spend(rooms, 3)));
        c.check("enough: all of them", spend(rooms, 9).equals(List.of(1, 2, 1)), String.valueOf(spend(rooms, 9)));
        double[][] idle = {{1.0, 1.0}};
        c.check("a boom that buys nothing is kept", spend(idle, 5).equals(List.of(0)), String.valueOf(spend(idle, 5)));
    }

    private static double price(double whole, double wholeSeconds, double gain, double seconds) throws Exception {
        var value = Class.forName(PLAN).getDeclaredMethod("value", double.class, double.class, double.class, double.class, double.class);
        value.setAccessible(true);
        return (Double) value.invoke(null, whole, wholeSeconds, gain, seconds, 0.1);
    }

    private static Object add(Object route, String type, double x, float yaw, int await) throws Exception {
        Object n = Mod.cls("autoroutes.RouteNode").getConstructor().newInstance();
        put(n, "type", Mod.enumValue("autoroutes.RouteNode$Type", type));
        put(n, "x", x + 0.5);
        put(n, "y", 70.0);
        put(n, "z", 0.5);
        put(n, "yaw", yaw);
        put(n, "awaitEnabled", await > 0);
        put(n, "awaitAmount", Math.max(1, await));
        @SuppressWarnings("unchecked")
        List<Object> nodes = (List<Object>) Mod.call(route, "nodes");
        nodes.add(n);
        return n;
    }

    private static void put(Object node, String field, Object value) throws Exception {
        node.getClass().getField(field).set(node, value);
    }

    private static List<?> kept(Object part, List<?> nodes) {
        return (List<?>) Mod.call(part, "kept", nodes);
    }

    private static int worth(Object part, int secrets, List<?> nodes) {
        return (Integer) Mod.call(part, "worth", secrets, nodes);
    }

    /** The booms each room gets; {@code rooms}: its gain with 0, 1, 2 booms. */
    private static List<Integer> spend(double[][] rooms, int stock) throws Exception {
        Constructor<?> make = Class.forName(PLAN + "$Option").getDeclaredConstructor(int.class, double.class, Runnable.class);
        make.setAccessible(true);
        Integer[] got = new Integer[rooms.length];
        List<List<Object>> groups = new ArrayList<>();
        for (int r = 0; r < rooms.length; r++) {
            int room = r;
            List<Object> ways = new ArrayList<>();
            for (int n = 0; n < rooms[r].length; n++) {
                int booms = n;
                ways.add(make.newInstance(n, rooms[r][n], (Runnable) () -> got[room] = booms));
            }
            groups.add(ways);
        }
        var spend = Class.forName(PLAN).getDeclaredMethod("spend", List.class, int.class);
        spend.setAccessible(true);
        for (Object o : (List<?>) spend.invoke(null, groups, stock)) {
            var take = o.getClass().getDeclaredMethod("take");
            take.setAccessible(true);
            ((Runnable) take.invoke(o)).run();
        }
        return List.of(got);
    }
}
