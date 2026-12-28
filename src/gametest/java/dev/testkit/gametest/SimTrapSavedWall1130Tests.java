package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * 1130-sim-trap-savedwall (trap-runs-1130): killer560's New Trap of 2026-11-30 07:13:23. His route's saved 23-tick walk
 * from #7 to #8 no longer fit (it pinned him on the stairs at x -65.3), was played to its end anyway, ran out 5.3 from
 * the node and took 89 ticks with two overshooting re-plans.
 *
 * <p>The bundled Old Trap route goes in as his own with #2's saved walk turned round (every step's yaw +180, so it walks
 * into the door wall instead of to #3), and 1121-sim-trap-routes' Old Trap body plays it at all four rotations. Asserted
 * per rotation: the saved walk is taken up, the walk from #2 ends on #3 in under {@value #MAX_WALK_TICKS} ticks (the
 * turned walk is {@value #TURNED_TICKS} ticks into the wall, so it was not played out), and the route body reaches its
 * nodes.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapSavedWall1130Tests implements FabricClientGameTest {

    private static final String NAME = "1130-sim-trap-savedwall";
    private static final String AUTO_TRAP = "com.killer560.hub.autotrap.AutoTrap";
    private static final String STORE = "com.killer560.hub.autoroutes.RouteStore";
    private static final int TURNED_TICKS = 60;
    private static final int MAX_WALK_TICKS = 45;
    private static final Pattern WALK_END = Pattern.compile("Path #2 -> #3 in Old Trap: walk ends at .* after (\\d+) tick");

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
        dev.testkit.harness.PearlSpread.set(true);
        // trap-preplan-1130: the bundled per-speed walks would win over his turned saved walk; this case is about that one
        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("com.killer560.hub.autotrap.TrapPrePlans", "testOff", true));
        try {
            String own = ctx.computeOnClient(mc -> installOwnRoute());
            System.out.println("[" + NAME + "] his own route: " + own);
            if (!own.startsWith("ok")) {
                failures.add("could not install the Old Trap route (" + own + ")");
            } else {
                for (int rot = 0; rot < 360; rot += 90) {
                    SimTrapRoutes1121Tests.oneFloor(ctx, failures, "Old Trap", rot, (c, f, trap, rr, tag, north) -> {
                        long mark = LogTap.mark();
                        List<String> bodyFails = new ArrayList<>();
                        SimTrapRoutes1121Tests.body(c, bodyFails, trap, rr, tag, north);
                        check(f, bodyFails, mark, tag);
                    });
                }
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("com.killer560.hub.autotrap.TrapPrePlans", "testOff", false));
            dev.testkit.harness.PearlSpread.set(false);
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.staticCall(STORE, "getInstance"), "remove",
                    new Class<?>[]{String.class}, new Object[]{"Old Trap"}));
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void check(List<String> failures, List<String> bodyFails, long mark, String tag) {
        List<String> walk = SimTrapRoutes1121Tests.grep(mark, "[TrapWalk]");
        boolean usedBad = walk.stream().anyMatch(l -> l.contains("using the saved " + TURNED_TICKS + "-tick walk"));
        int ticks = walk.stream().map(WALK_END::matcher).filter(Matcher::find).mapToInt(m -> Integer.parseInt(m.group(1)))
                .findFirst().orElse(-1);
        String res = String.format("took up the saved walk %s, #2 -> #3 ended after %d tick(s), route body %s", usedBad,
                ticks, bodyFails.isEmpty() ? "ok" : String.join(" | ", bodyFails));
        System.out.println("[" + NAME + "] " + tag + ": " + res);
        for (String l : walk) {
            System.out.println("[" + NAME + "] " + tag + ":   " + l);
        }
        if (!usedBad || ticks < 0 || ticks >= MAX_WALK_TICKS) {
            failures.add(tag + ": the turned-round saved walk was not steered back to #3 in time (" + res + ")");
        }
        failures.addAll(bodyFails);
    }

    /** The bundled Old Trap route with #2's saved walk turned round, put in Auto Routes as his own; "ok ..." or why not. */
    private static String installOwnRoute() {
        Object bundled = ModUnderTest.staticCall(AUTO_TRAP, "routeFor", new Class<?>[]{String.class}, new Object[]{"Old Trap"});
        if (bundled == null) {
            return "no bundled Old Trap route";
        }
        JsonObject json = (JsonObject) ModUnderTest.staticCall(STORE, "routeToJson", new Class<?>[]{bundled.getClass()},
                new Object[]{bundled});
        JsonArray nodes = json.getAsJsonArray("nodes");
        if (nodes == null || nodes.size() < 3) {
            return "bundled route has " + (nodes == null ? 0 : nodes.size()) + " node(s)";
        }
        JsonObject n2 = nodes.get(1).getAsJsonObject();
        if (!n2.has("walk")) {
            return "#2 has no saved walk";
        }
        StringBuilder turned = new StringBuilder();
        // played twelve times over, so it keeps pushing on the wall long enough to pin him (the real walk is 5 ticks)
        for (String step : (n2.get("walk").getAsString() + ";").repeat(12).split(";")) {
            if (step.isBlank()) {
                continue;
            }
            String[] p = step.trim().split(" ");
            if (p.length != 6) {
                return "unexpected walk step '" + step + "'";
            }
            p[3] = String.format(java.util.Locale.US, "%.6f", Float.parseFloat(p[3]) + 180f);
            turned.append(turned.length() == 0 ? "" : ";").append(String.join(" ", p));
        }
        n2.addProperty("walk", turned.toString());
        Object route = ModUnderTest.staticCall(STORE, "routeFromJson", new Class<?>[]{String.class, JsonObject.class},
                new Object[]{"Old Trap", json});
        Object store = ModUnderTest.staticCall(STORE, "getInstance");
        ModUnderTest.call(store, "put", new Class<?>[]{bundled.getClass()}, new Object[]{route});
        Object back = ModUnderTest.call(store, "ownRoute", new Class<?>[]{String.class}, new Object[]{"Old Trap"});
        return back == null ? "ownRoute is still empty" : "ok, #2's saved walk turned round: " + turned;
    }
}
