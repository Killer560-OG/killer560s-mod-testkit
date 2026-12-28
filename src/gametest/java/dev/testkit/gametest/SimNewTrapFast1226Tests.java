package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * New Trap from the entry warp to the secret: the warp lands a step up the stairs and the pearl goes from lower down, so
 * ticks from "Start-node warp landed" to the dig after the secret (#6) stay under a bound, at his speed and at 100, in all
 * four rotations, on the bundled route and on his own (which is never rewritten).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimNewTrapFast1226Tests implements FabricClientGameTest {

    static final String NAME = "1226-sim-trap-newfast";
    /** Most ticks landed -> #6 begins, at sim speed 311 and 100. */
    static final int MAX_FAST = Integer.getInteger("tk.newfast.max311", 72);
    static final int MAX_SLOW = Integer.getInteger("tk.newfast.max100", 97);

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
            for (boolean own : new boolean[]{false, true}) {
                if (own) {
                    String installed = ctx.computeOnClient(mc -> SimNewTrapHisRoute1205Tests.install());
                    if (!installed.startsWith("ok")) {
                        failures.add("his route: " + installed);
                        break;
                    }
                }
                for (int speed : new int[]{311, 100}) {
                    speed(ctx, speed);
                    for (int rot = 0; rot < 360; rot += own || speed == 100 ? 180 : 90) {
                        String who = (own ? "his route" : "bundled") + " speed " + speed;
                        int max = speed == 100 ? MAX_SLOW : MAX_FAST;
                        SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", rot + (own ? 90 : 0),
                                (c, f, trap, r, tag, north) -> run(c, f, trap, tag + " " + who, max));
                    }
                }
                if (own) {
                    String kept = ctx.computeOnClient(mc -> {
                        Object store = ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "getInstance");
                        Object route = ModUnderTest.call(store, "ownRoute", new Class<?>[]{String.class}, new Object[]{"New Trap"});
                        Object start = ModUnderTest.call(route, "startNode", new Class<?>[]{}, new Object[]{});
                        Vec3 at = (Vec3) ModUnderTest.call(start, "relativePos", new Class<?>[]{}, new Object[]{});
                        return at.x + " " + at.y;
                    });
                    if (!kept.equals("16.5 69.0")) {
                        failures.add("his saved route was rewritten: start node at " + kept);
                    }
                }
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.PearlSpread.set(false);
            speed(ctx, 100);
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "getInstance"),
                    "remove", new Class<?>[]{String.class}, new Object[]{"New Trap"}));
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void speed(ClientGameTestContext ctx, int hypixelSpeed) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimSpeed", "remember",
                new Class<?>[]{int.class}, new Object[]{hypixelSpeed}));
    }

    /** One entry: the real start-node warp, then the route up to #6. */
    private static void run(ClientGameTestContext ctx, List<String> failures, String trap, String tag, int max) {
        SimTrapRoutes1121Tests.standOnTile(ctx, SimTrapRoutes1121Tests.NX, SimTrapRoutes1121Tests.NZ, 0, 0);
        long mark = LogTap.mark();
        boolean warping = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
            return (Boolean) ModUnderTest.staticCall("com.killer560.hub.autoroutes.AutoRoutesFeature", "warpToStartNode",
                    new Class<?>[]{SimTrapRoutes1121Tests.layoutClass(), int.class},
                    new Object[]{layout, SimTrapRoutes1121Tests.roomNamed(layout, trap)});
        });
        if (!warping) {
            failures.add(tag + ": warpToStartNode refused");
            return;
        }
        String[] marks = {"Start-node warp landed", "Node #2 ", "Node #3 ", "Node #4 ", "Node #6 "};
        int[] at = {-1, -1, -1, -1, -1};
        for (int t = 0; t < 900 && at[4] < 0; t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(mark)) {
                for (int i = 0; i < marks.length; i++) {
                    if (at[i] < 0 && l.contains(marks[i]) && (i == 0 || l.contains(" begins: player ("))) {
                        at[i] = t;
                        System.out.println("[" + NAME + "] " + tag + " t" + t + " " + l);
                    }
                }
            }
        }
        int took = at[0] < 0 || at[4] < 0 ? -1 : at[4] - at[0];
        String res = tag + ": landed -> #2 " + (at[1] - at[0]) + ", #3 " + (at[2] - at[0]) + ", #4 (pearl landed) " + (at[3] - at[0])
                + ", #6 (secret) " + took + " ticks";
        System.out.println("[" + NAME + "] " + res);
        if (took < 0 || took > max) {
            failures.add(res + " (at most " + max + ")");
        }
    }
}
