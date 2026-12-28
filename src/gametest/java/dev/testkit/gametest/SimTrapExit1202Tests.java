package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * trapexit-run-1202 (killer560 12-02: "for trap it does not need to align as it leaves the trap it can just run straight
 * out of the room"). A trap path pair followed only by walk nodes leads out of the room, so it ends where its walk plan
 * ends and the walk node after it fires from there: Old Trap's bundled #4 -> #5 (WALK #6), and New Trap with his own
 * exit, PATH #7 -> #8 plus WALK #9 on #8's tile. Four rotations each: no align on the exit pair, he left the room.
 * Fails on a jar that aligns onto the pair's second node (63146cb52).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapExit1202Tests implements FabricClientGameTest {

    static final String NAME = "1202-sim-trap-exit-run";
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
        dev.testkit.harness.PearlSpread.set(true);
        try {
            for (int rot = 0; rot < 360; rot += 90) {
                exitRun(ctx, failures, "Old Trap", rot, "Path #4 -> #5");
            }
            String own = ctx.computeOnClient(mc -> installExitRoute());
            System.out.println("[" + NAME + "] New Trap with a PATH exit: " + own);
            if (!own.startsWith("ok")) {
                failures.add("could not install the New Trap PATH-exit route (" + own + ")");
            } else {
                for (int rot = 0; rot < 360; rot += 90) {
                    exitRun(ctx, failures, "New Trap", rot, "Path #7 -> #8");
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

    private static void exitRun(ClientGameTestContext ctx, List<String> failures, String trap, int rot, String pair) {
        long mark = LogTap.mark();
        int before = failures.size();
        SimTrapRoutes1121Tests.oneFloor(ctx, failures, trap, rot, SimTrapRoutes1121Tests::body);
        List<String> lines = LogTap.since(mark);
        String tag = trap + " r" + rot;
        long walked = lines.stream().filter(l -> l.contains("[TrapWalk] " + pair + " in " + trap + ": walk ends")).count();
        long aligned = lines.stream().filter(l -> l.contains("[TrapWalk] " + pair + " in " + trap)
                && l.contains("align") && !l.contains("no align") && !l.contains("saved walk's start")).count();
        long ranOut = lines.stream().filter(l -> l.contains("[TrapWalk] " + pair + " in " + trap) && l.contains("no align")).count();
        long exitFired = lines.stream().filter(l -> l.contains("[AutoRoutes] trap exit: ran on out")).count();
        // Or the pair's own walk had him out of the room, and Auto Trap ended the route there: nothing is left to run on
        long outInPair = lines.stream().filter(l -> l.contains("[TrapWalk] " + pair + " in " + trap + ": walk stopped")
                && l.contains("(left the trap room)")).count();
        boolean left = lines.stream().anyMatch(l -> l.contains("[AutoTrap] left " + trap));
        // Old Trap's last node is a walk out of the room; New Trap's bundled route ends at the doorway tile (1121 judges it by its whole run)
        boolean wantLeft = trap.equals("Old Trap");
        String res = tag + " exit pair " + pair + ": walk ends " + walked + ", align lines " + aligned + ", ran on out "
                + ranOut + ", exit node fired " + exitFired + ", out within the pair " + outInPair + ", left the room " + left;
        System.out.println("[" + NAME + "] " + res);
        if (failures.size() == before && (aligned != 0 || wantLeft && !left
                || !(walked == 1 && ranOut == 1 && exitFired == 1 && outInPair == 0 || walked == 0 && ranOut == 0 && outInPair == 1 && left))) {
            failures.add(res);
        }
    }

    /** Bundled New Trap with #7 and #8 as a PATH pair and a WALK #9 on #8's tile (his own route's shape); "ok ..." or why not. */
    static String installExitRoute() {
        Object bundled = ModUnderTest.staticCall(AUTO_TRAP, "routeFor", new Class<?>[]{String.class}, new Object[]{"New Trap"});
        if (bundled == null) {
            return "no bundled New Trap route";
        }
        JsonObject json = (JsonObject) ModUnderTest.staticCall(STORE, "routeToJson", new Class<?>[]{bundled.getClass()},
                new Object[]{bundled});
        JsonArray nodes = json.getAsJsonArray("nodes");
        if (nodes == null || nodes.size() != 8) {
            return "bundled route has " + (nodes == null ? 0 : nodes.size()) + " node(s)";
        }
        JsonObject n7 = nodes.get(6).getAsJsonObject();
        JsonObject n8 = nodes.get(7).getAsJsonObject();
        if (n8.get("z").getAsDouble() > 31.5 || n8.get("z").getAsDouble() < -0.5) {
            // the bundled exit is a way out past the door: this case is about an exit pair that ends on a tile in the room
            n7.addProperty("x", 27.5);
            n7.addProperty("z", 14.5);
            n7.addProperty("yaw", 153.220703);
            n8.addProperty("x", 24.5);
            n8.addProperty("z", 7.5);
            n8.addProperty("yaw", 122.223145);
            n8.remove("box");
            n8.remove("width");
            n8.remove("length");
        }
        JsonObject n9 = n8.deepCopy();
        n9.addProperty("type", "WALK");
        n7.addProperty("type", "PATH");
        n8.addProperty("type", "PATH");
        nodes.add(n9);
        Object route = ModUnderTest.staticCall(STORE, "routeFromJson", new Class<?>[]{String.class, JsonObject.class},
                new Object[]{"New Trap", json});
        Object store = ModUnderTest.staticCall(STORE, "getInstance");
        ModUnderTest.call(store, "put", new Class<?>[]{bundled.getClass()}, new Object[]{route});
        Object back = ModUnderTest.call(store, "ownRoute", new Class<?>[]{String.class}, new Object[]{"New Trap"});
        return back == null ? "ownRoute is still empty" : "ok, #7 and #8 PATH, #9 WALK";
    }
}
