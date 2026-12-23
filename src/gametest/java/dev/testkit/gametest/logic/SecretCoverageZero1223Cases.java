package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.List;

/**
 * 1223-logic-secret-coverage-zero: a route that ended with no secret counted (on Hypixel his Basement route did, one node and
 * gone before its essence registered) never makes a room worth nothing where the room data cannot decide: the Autopilot
 * drops a room without gain, so its route never ran again and the figure stayed 0. One secret is left to go for, and the
 * next runs correct it.
 */
final class SecretCoverageZero1223Cases {

    private static final String COV = "autoroutes.SecretCoverage";

    private SecretCoverageZero1223Cases() {
    }

    static void zero(LogicCase c) throws Exception {
        String room = "ZzZero" + System.nanoTime();
        Object route = route(room);
        c.eq("before any run every secret counts", 3, covered(room, route));
        learn(room, route, 0);
        c.eq("the run is on record", 1, Mod.call(Mod.field(COV, "LEARNED"), "count", room));
        c.eq("a run that counted none leaves one secret to go for", 1, covered(room, route));
        c.eq("of two unfound ones too", 1, Mod.staticCall(COV, "reachable", room, route, 3, 2));
        c.eq("none unfound stays none", 0, Mod.staticCall(COV, "reachable", room, route, 3, 0));
        learn(room, route, 2);
        learn(room, route, 2);
        c.eq("two better runs correct it", 2, covered(room, route));
    }

    private static int covered(String room, Object route) {
        return (Integer) Mod.staticCall(COV, "covered", room, route, 3);
    }

    private static void learn(String room, Object route, int counted) {
        Mod.staticCall(COV, "learn", room, route, 3, counted);
    }

    /** A one-node route in a room no data knows. */
    @SuppressWarnings("unchecked")
    private static Object route(String room) throws ReflectiveOperationException {
        Object r = Mod.cls("autoroutes.Route").getConstructor(String.class).newInstance(room);
        ((List<Object>) Mod.call(r, "nodes")).add(Mod.cls("autoroutes.RouteNode").getConstructor().newInstance());
        return r;
    }
}
