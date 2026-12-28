package dev.testkit.gametest;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * 1130-sim-trap-preplan (trap-preplan-1130, killer560 2026-11-30: "pre-plan them for speeds from 100 to 700 at each
 * increments that way if anyone falls on it they never have to load a route"). Both bundled trap routes are played
 * (1121-sim-trap-routes' body) at speeds 100, 250, 400, 550, 679 and the odd 333 and 617, each on a different rotation.
 * Asserted per run: every PATH pair of the route took its bundled walk for exactly that speed ("pre-planned walk for
 * speed N", one per pair: 2 in each trap), and no trap walk search ran at all (no first plan, re-plan or plan made ahead)
 * - the walks were played, not planned. On a jar without the table the "pre-planned" lines are missing and it fails.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapPrePlan1130Tests implements FabricClientGameTest {

    private static final String NAME = "1130-sim-trap-preplan";
    private static final int[] SPEEDS = {100, 250, 400, 550, 679, 333, 617};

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
        String only = System.getenv("TESTKIT_PREPLAN_ONLY"); // e.g. "New Trap:400"
        try {
            for (String trap : new String[]{"New Trap", "Old Trap"}) {
                for (int i = 0; i < SPEEDS.length; i++) {
                    int speed = SPEEDS[i];
                    int rot = (i * 90) % 360;
                    if (only != null && !only.equals(trap + ":" + speed)) {
                        continue;
                    }
                    SimTrapRoutes1121Tests.oneFloor(ctx, failures, trap, rot, (c, f, t, rr, tag, north) -> {
                        String tg = tag + " speed " + speed;
                        setSpeed(c, speed);
                        long mark = LogTap.mark();
                        List<String> bodyFails = new ArrayList<>();
                        SimTrapRoutes1121Tests.body(c, bodyFails, t, rr, tg, north);
                        check(f, bodyFails, mark, tg, speed);
                    });
                }
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.PearlSpread.set(false);
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    static void setSpeed(ClientGameTestContext ctx, int speed) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                var attr = sp == null ? null : sp.getAttribute(Attributes.MOVEMENT_SPEED);
                if (attr != null) {
                    attr.setBaseValue(speed / 1000.0);
                }
            });
        });
        ctx.waitTicks(5);
    }

    private static void check(List<String> failures, List<String> bodyFails, long mark, String tag, int speed) {
        List<String> pre = SimTrapRoutes1121Tests.grep(mark, "pre-planned walk for speed");
        List<String> planned = SimTrapRoutes1121Tests.grep(mark, "first plan:", "re-plan:", "planned ahead", "planning it ahead");
        long right = pre.stream().filter(l -> l.contains("for speed " + speed + " ")).count();
        String res = String.format("pre-planned walks %d (at speed %d: %d), searches %d, route body %s", pre.size(), speed,
                right, planned.size(), bodyFails.isEmpty() ? "ok" : String.join(" | ", bodyFails));
        System.out.println("[" + NAME + "] " + tag + ": " + res);
        for (String l : pre) {
            System.out.println("[" + NAME + "] " + tag + ":   " + l.substring(Math.max(0, l.indexOf("[AutoRoutes]"))));
        }
        for (String l : planned) {
            System.out.println("[" + NAME + "] " + tag + ":   SEARCH " + l.substring(Math.max(0, l.indexOf("[TrapWalk]"))));
        }
        // Old Trap's second pair goes straight out by the door, from no table (oldtrap-exit-1225).
        int want = tag.contains("Old Trap") ? 1 : 2;
        if (right != want || pre.size() != want) {
            failures.add(tag + ": expected the bundled walk for speed " + speed + " on " + want + " PATH pair(s) (" + res + ")");
        }
        if (!planned.isEmpty()) {
            failures.add(tag + ": a trap walk was searched at run time on a pre-planned pair (" + res + ")");
        }
        failures.addAll(bodyFails);
    }
}
