package dev.testkit.gametest;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * 1130-sim-trap-pitrepin (trap-preplan-1130, coordinator 11-30: a pinned walk in New Trap's pit re-plans live, and one
 * search from the pit floor cannot plan the way out). The bundled New Trap route is played (1121-sim-trap-routes' body) at
 * rotations 0 and 180 with a one-high stone row on the pit floor across the whole foot of the pit stairs (rel x 24..27,
 * y 65, z 13), so the bundled walk out of the pit is pinned at it and only a jump gets over it (a row on the first step
 * left the x 24 column open, and the walks to the north door slid through it without a re-plan in the pit). Asserted per rotation: the pit exit started from its bundled walk, a live plan
 * was made from below the stairs top ("below the crossing ... planning through it"), and he left the room. On a jar
 * without the crossing the re-plan in the pit never finds the way out and he never leaves.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapPitRepin1130Tests implements FabricClientGameTest {

    private static final String NAME = "1130-sim-trap-pitrepin";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String ROUTE_COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final int[][] WALL = {{24, 65, 13}, {25, 65, 13}, {26, 65, 13}, {27, 65, 13}};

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
            for (int rot = 0; rot < 360; rot += 180) {
                SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", rot, (c, f, trap, rr, tag, north) -> {
                    String wall = wall(c, trap);
                    System.out.println("[" + NAME + "] " + tag + ": " + wall);
                    if (!wall.startsWith("ok")) {
                        f.add(tag + ": " + wall);
                        return;
                    }
                    // speed 400: a speed the bundled table holds (the test player's own 100 is in it too, but a
                    // short table made for this case may hold only 400)
                    SimTrapPrePlan1130Tests.setSpeed(c, 400);
                    try {
                        long mark = LogTap.mark();
                        List<String> bodyFails = new ArrayList<>();
                        SimTrapRoutes1121Tests.body(c, bodyFails, trap, rr, tag, north);
                        check(f, bodyFails, mark, tag);
                    } finally {
                        SimTrapPrePlan1130Tests.setSpeed(c, 100);
                    }
                });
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

    /** The stone row at the foot of the pit stairs, on the server and the client; "ok ..." or why not. */
    private static String wall(ClientGameTestContext ctx, String trap) {
        SimTrapRoutes1121Tests.standOnTile(ctx, SimTrapRoutes1121Tests.NX, SimTrapRoutes1121Tests.NZ, 0, 0);
        for (int i = 0; i < 300 && ctx.computeOnClient(mc -> SimTrapRoutes1121Tests.roomNamed(
                ModUnderTest.staticCall(LAYOUT, "capture"), trap)) < 0; i++) {
            ctx.waitTicks(1);
        }
        String r = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int room = SimTrapRoutes1121Tests.roomNamed(layout, trap);
            int[] cr = room < 0 ? null : (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class},
                    new Object[]{room});
            if (cr == null || mc.getSingleplayerServer() == null) {
                return "no room or server to wall";
            }
            Object frame = SimTrapRoutes1121Tests.newFrame(trap, cr);
            List<BlockPos> at = new ArrayList<>();
            for (int[] b : WALL) {
                Vec3 real = (Vec3) ModUnderTest.staticCall(ROUTE_COORDS, "toReal", new Class<?>[]{frame.getClass(), Vec3.class},
                        new Object[]{frame, new Vec3(b[0] + 0.5, b[1] + 0.5, b[2] + 0.5)});
                at.add(BlockPos.containing(real));
            }
            for (BlockPos b : at) {
                if (!mc.level.getBlockState(b).isAir()) {
                    return "the wall spot " + b + " is not air (" + mc.level.getBlockState(b) + ")";
                }
            }
            var server = mc.getSingleplayerServer();
            server.execute(() -> at.forEach(b -> server.overworld().setBlock(b, Blocks.STONE.defaultBlockState(), 3)));
            at.forEach(b -> mc.level.setBlock(b, Blocks.STONE.defaultBlockState(), 3));
            return "ok, wall at " + at;
        });
        ctx.waitTicks(5);
        return r;
    }

    private static void check(List<String> failures, List<String> bodyFails, long mark, String tag) {
        List<String> walk = SimTrapRoutes1121Tests.grep(mark, "[TrapWalk]", "pre-planned walk", "[AutoTrap] left");
        boolean bundled = walk.stream().anyMatch(l -> l.contains("Path #7 -> #8") && l.contains("pre-planned walk for speed"));
        boolean via = walk.stream().anyMatch(l -> l.contains("below the crossing") && l.contains("planning through it"));
        boolean left = walk.stream().anyMatch(l -> l.contains("[AutoTrap] left New Trap"));
        String res = String.format("bundled pit exit %s, planned through the stairs top from the pit %s, left the room %s, "
                + "route body %s", bundled, via, left, bodyFails.isEmpty() ? "ok" : String.join(" | ", bodyFails));
        System.out.println("[" + NAME + "] " + tag + ": " + res);
        for (String l : walk) {
            System.out.println("[" + NAME + "] " + tag + ":   " + l);
        }
        if (!bundled || !via || !left) {
            failures.add(tag + ": the walk out of the pit past the post did not re-plan through the stairs top and leave (" + res + ")");
        }
        // going round the post is slower than the bundled walk: its time is reported, not bounded here
        // and by the time he is out, the broken block under breaker #6 has grown back (his drop through it is still checked)
        bodyFails.removeIf(s -> s.contains("the pit exit took") || s.contains("did not break the block under its spot"));
        failures.addAll(bodyFails);
    }
}
