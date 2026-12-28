package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * autotrap-exit-1215: the bundled trap routes leave by the room's one door once the chest is taken. On Hypixel a trap's
 * door is on the room's own north side; New Trap's route starts at the far (south) end, and after the chest and the drop
 * into the pit its exit pair must head for that door, never back through the trap toward the start node. Both traps, four
 * rotations: the secret is counted, he lands, the exit target lies past the door, he never comes back toward the start
 * node (New Trap) and he stands in the neighbor room within the tick limit. Fails on a jar whose New Trap exit is the
 * south wall (15.5, 69, 35).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapExitDoor1215Tests implements FabricClientGameTest {

    static final String NAME = "1215-sim-trap-exit-door";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String AUTO_TRAP = "com.killer560.hub.autotrap.AutoTrap";
    private static final String AR_FEATURE = "com.killer560.hub.autoroutes.AutoRoutesFeature";
    private static final String ROUTE_COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final int GRID = 11;
    /** Most ticks from the landing (New Trap: the pit floor; Old Trap: the secret) to being out of the room. */
    private static final int MAX_NEW = Integer.getInteger("tk.trapdoor.maxNew", 170);
    private static final int MAX_OLD = Integer.getInteger("tk.trapdoor.maxOld", 130);
    private static final Pattern WALK_TO = Pattern.compile("walk starts at \\([^)]*\\) to \\((-?[0-9.]+), (-?[0-9.]+), (-?[0-9.]+)\\)");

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
        String only = System.getenv("TESTKIT_TRAP_ONLY");
        try {
            for (String trap : new String[]{"New Trap", "Old Trap"}) {
                for (int rot = 0; rot < 360; rot += 90) {
                    if (only == null || only.equals(trap + ":" + rot)) {
                        SimTrapRoutes1121Tests.oneFloor(ctx, failures, trap, rot, SimTrapExitDoor1215Tests::body);
                    }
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

    /** Past the server's own edge of the trap's tile (30 across), where abilities work again; the map gives a door's row to one of its rooms. */
    private static boolean outside(Vec3 p) {
        double x0 = -200 + 32 * SimTrapRoutes1121Tests.TRAP_X;
        double z0 = -200 + 32 * SimTrapRoutes1121Tests.TRAP_Z;
        return p.x < x0 || p.x > x0 + 30 || p.z < z0 || p.z > z0 + 30;
    }

    private static double flat(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    static void body(ClientGameTestContext ctx, List<String> failures, String trap, int rot, String tag, String north) {
        boolean newTrap = trap.equals("New Trap");
        SimTrapRoutes1121Tests.standOnTile(ctx, SimTrapRoutes1121Tests.NX, SimTrapRoutes1121Tests.NZ, 0, 0);
        for (int i = 0; i < 300 && ctx.computeOnClient(mc ->
                SimTrapRoutes1121Tests.roomNamed(ModUnderTest.staticCall(LAYOUT, "capture"), trap)) < 0; i++) {
            ctx.waitTicks(1);
        }
        Object[] info = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int room = SimTrapRoutes1121Tests.roomNamed(layout, trap);
            int[] cr = room < 0 ? null : (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{room});
            Object route = ModUnderTest.staticCall(AUTO_TRAP, "routeFor", new Class<?>[]{String.class}, new Object[]{trap});
            if (cr == null || route == null) {
                return null;
            }
            Object frame = SimTrapRoutes1121Tests.newFrame(trap, cr);
            Vec3 start = (Vec3) ModUnderTest.staticCall(ROUTE_COORDS, "toReal", new Class<?>[]{frame.getClass(), Vec3.class},
                    new Object[]{frame, ModUnderTest.call(ModUnderTest.call(route, "startNode", new Class<?>[]{}, new Object[]{}),
                            "relativePos", new Class<?>[]{}, new Object[]{})});
            BlockPos trapC = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                    new Object[]{2 * SimTrapRoutes1121Tests.TRAP_Z * GRID + 2 * SimTrapRoutes1121Tests.TRAP_X});
            BlockPos nextC = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                    new Object[]{2 * SimTrapRoutes1121Tests.NZ * GRID + 2 * SimTrapRoutes1121Tests.NX});
            return new Object[]{room, start, Vec3.atCenterOf(trapC), Vec3.atCenterOf(nextC)};
        });
        if (info == null) {
            failures.add(tag + ": the live map has no " + trap + " with a rotation, or Auto Trap has no route for it");
            return;
        }
        int trapRoom = (Integer) info[0];
        Vec3 start = (Vec3) info[1];
        Vec3 trapCenter = (Vec3) info[2];
        Vec3 nextCenter = (Vec3) info[3];
        long mark = LogTap.mark();
        boolean warping = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AR_FEATURE, "warpToStartNode",
                new Class<?>[]{SimTrapRoutes1121Tests.layoutClass(), int.class},
                new Object[]{ModUnderTest.staticCall(LAYOUT, "capture"), trapRoom}));
        if (!warping) {
            failures.add(tag + ": warpToStartNode refused (" + String.join(" | ", SimTrapRoutes1121Tests.grep(mark, "Start-node warp")) + ")");
            return;
        }
        String awaitTag = "Node #" + (newTrap ? 6 : 4) + " ";
        int awaitAt = -1;
        int secretAt = -1;
        int landedAt = -1;
        int leftAt = -1;
        double ySecret = 0;
        double startAtLanding = -1;
        double nearestStart = Double.MAX_VALUE;
        for (int t = 0; t < 1400; t++) {
            ctx.waitTicks(1);
            Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
            boolean ground = ctx.computeOnClient(mc -> mc.player.onGround());
            List<String> lines = LogTap.since(mark);
            if (awaitAt < 0 && lines.stream().anyMatch(l -> l.contains(awaitTag) && l.contains(" begins: player ("))) {
                awaitAt = t;
            }
            if (awaitAt >= 0 && secretAt < 0 && t >= awaitAt + 10) {
                // the sim's trap places no secret: one is counted through AwaitEvents' own click path (as 1121 does)
                ctx.runOnClient(mc -> {
                    BlockPos lever = mc.player.blockPosition().above(4);
                    mc.level.setBlock(lever, net.minecraft.world.level.block.Blocks.LEVER.defaultBlockState(), 3);
                    ModUnderTest.staticCall("com.killer560.hub.autoroutes.AwaitEvents", "onLocalBlockClick",
                            new Class<?>[]{BlockPos.class}, new Object[]{lever});
                    mc.level.setBlock(lever, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                });
                secretAt = t;
                ySecret = at.y;
            }
            if (secretAt >= 0 && landedAt < 0 && (!newTrap || (ground && at.y < ySecret - 10))) {
                landedAt = t;
                startAtLanding = flat(at, start);
            }
            if (landedAt >= 0) {
                nearestStart = Math.min(nearestStart, flat(at, start));
            }
            if (leftAt < 0 && lines.stream().anyMatch(l -> l.contains("[AutoTrap] left " + trap))) {
                leftAt = t;
            }
            if (leftAt >= 0 && t >= leftAt + 10 || landedAt >= 0 && t > landedAt + 400) {
                break;
            }
        }
        List<String> lines = LogTap.since(mark);
        String endRoom = SimTrapRoutes1121Tests.liveRoomName(ctx);
        Vec3 target = null;
        for (String l : lines) {
            Matcher m = l.contains("[TrapWalk] Path #7 -> #8 in New Trap") ? WALK_TO.matcher(l) : null;
            if (m != null && m.find()) {
                target = new Vec3(Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2)), Double.parseDouble(m.group(3)));
            }
        }
        final Vec3 aim = target;
        boolean pastDoor = aim != null && flat(aim, nextCenter) < flat(trapCenter, nextCenter) && outside(aim);
        Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
        boolean byDoor = outside(end) && flat(end, nextCenter) < flat(trapCenter, nextCenter);
        int exitTicks = landedAt < 0 || leftAt < 0 ? -1 : leftAt - landedAt;
        String res = String.format(java.util.Locale.US, "secret counted at %d, landed at %d (%.1f from the start node), exit target %s"
                        + " past the door %s, nearest to the start node after landing %.1f, left the room after %d ticks, ends in %s",
                secretAt, landedAt, startAtLanding, aim == null ? "none" : String.format(java.util.Locale.US, "%.1f %.1f %.1f",
                        aim.x, aim.y, aim.z), pastDoor, nearestStart == Double.MAX_VALUE ? -1 : nearestStart, exitTicks, endRoom);
        System.out.println("[" + NAME + "] " + tag + ": " + res);
        if (secretAt < 0 || landedAt < 0) {
            failures.add(tag + ": the route never took its secret and landed - nothing to judge (" + res + ")");
            return;
        }
        if (newTrap && !pastDoor) {
            failures.add(tag + ": after the landing the exit pair does not head past the room's door (" + res + ")");
        }
        if (newTrap && nearestStart < startAtLanding - 1.5) {
            failures.add(tag + ": he ran back toward the start node after the landing (" + res + ")");
        }
        if (exitTicks < 0 || exitTicks > (newTrap ? MAX_NEW : MAX_OLD) || !byDoor) {
            failures.add(tag + ": he did not leave by the door into " + north + " within " + (newTrap ? MAX_NEW : MAX_OLD)
                    + " ticks of the landing (" + res + ")");
        }
    }
}
