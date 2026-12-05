package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * trap-beams-again-1129 (killer560 11-29: "the walk in trap still aligns by the chest instead of just running into the
 * corner"). His 26.3 plays his OWN Auto Routes route for New Trap, not the bundled one (Auto Trap hands the bundled route
 * over only while he has none): its #6 sits at 27.5/14.5, 0.2 short of the pocket's north wall, and #5 walks at yaw
 * -174.9 (the bundled route moved both in newtrap-corner-1129). This case installs the bundled route with HIS two values
 * as his own route and runs 1121-sim-trap-routes' New Trap body at all four rotations, so the same corner check applies:
 * #6 fires where the wall stops the walk (z 14.3, over the hole) with no align onto #6. Fails on newtrap-corner-1129's
 * jar, whose wall probe looked only 0.05 past the node point and aligned there.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapOwnRoute1129Tests implements FabricClientGameTest {

    static final String NAME = "1129-sim-trap-ownroute";
    private static final String AUTO_TRAP = "com.killer560.hub.autotrap.AutoTrap";
    private static final String STORE = "com.killer560.hub.autoroutes.RouteStore";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (Scenario.legitSkip(NAME)) {
            return;
        }
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, NAME);
        if (renderBefore == null) {
            return;
        }
        List<String> failures = new ArrayList<>();
        dev.testkit.harness.PearlSpread.set(true);   // the pearl is 1129-sim-trap-pearl-spread's subject
        try {
            String own = ctx.computeOnClient(mc -> installOwnRoute());
            System.out.println("[" + NAME + "] his own route: " + own);
            if (!own.startsWith("ok")) {
                failures.add("could not install his own New Trap route (" + own + ")");
            } else {
                for (int rot = 0; rot < 360; rot += 90) {
                    SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", rot, SimTrapRoutes1121Tests::body);
                }
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.PearlSpread.set(false);
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.staticCall(STORE, "getInstance"), "remove",
                    new Class<?>[]{String.class}, new Object[]{"New Trap"}));
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    /** The bundled New Trap route with his #5 yaw and #6 point, put in Auto Routes as his own; "ok ..." or why not. */
    private static String installOwnRoute() {
        Object bundled = ModUnderTest.staticCall(AUTO_TRAP, "routeFor", new Class<?>[]{String.class}, new Object[]{"New Trap"});
        if (bundled == null) {
            return "no bundled New Trap route";
        }
        JsonObject json = (JsonObject) ModUnderTest.staticCall(STORE, "routeToJson", new Class<?>[]{bundled.getClass()},
                new Object[]{bundled});
        JsonArray nodes = json.getAsJsonArray("nodes");
        if (nodes == null || nodes.size() < 6) {
            return "bundled route has " + (nodes == null ? 0 : nodes.size()) + " node(s)";
        }
        JsonObject n5 = nodes.get(4).getAsJsonObject();
        JsonObject n6 = nodes.get(5).getAsJsonObject();
        if (!"WALK".equals(n5.get("type").getAsString()) || !"DUNGEON_BREAKER".equals(n6.get("type").getAsString())) {
            return "unexpected nodes #5 " + n5.get("type") + " #6 " + n6.get("type");
        }
        n5.addProperty("yaw", -174.900879);
        n6.addProperty("z", 14.5);
        Object route = ModUnderTest.staticCall(STORE, "routeFromJson", new Class<?>[]{String.class, JsonObject.class},
                new Object[]{"New Trap", json});
        Object store = ModUnderTest.staticCall(STORE, "getInstance");
        ModUnderTest.call(store, "put", new Class<?>[]{bundled.getClass()}, new Object[]{route});
        Object back = ModUnderTest.call(store, "ownRoute", new Class<?>[]{String.class}, new Object[]{"New Trap"});
        return back == null ? "ownRoute is still empty" : "ok, #6 at 27.5/14.5, #5 yaw -174.9";
    }
}
