package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1228-sim-maze-nowarp (mod sim-maze-warp-1228): Hypixel refuses an etherwarp from outside into the Teleport Maze with "You
 * cannot do that in this room!" (his 12-28 1:27 AM run: ten of ten landings 3.5 blocks and more inside), and takes one onto
 * its doorway strip. Three blocks in open air: he stands on the one over the room next door and etherwarps by the real keys.
 * Asserted: onto the one in the maze he stays where he is and is told so, onto the one in the doorway he lands. An origin jar
 * lands him in the maze.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimMazeWarp1228Tests implements FabricClientGameTest {

    private static final String NAME = "1228-sim-maze-nowarp";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String REFUSAL = "You cannot do that in this room!";
    private static final int Y = 130;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, NAME);
        if (renderBefore == null) {
            return;
        }
        List<String> failures = new ArrayList<>();
        try {
            SimTrapRoutes1121Tests.oneFloor(ctx, failures, "Teleport Maze", 0, SimMazeWarp1228Tests::body);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.getInput().releaseKey(o -> o.keyShift);
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void body(ClientGameTestContext ctx, List<String> failures, String maze, int rot, String tag,
                             String north) {
        SimTrapRoutes1121Tests.standOnTile(ctx, SimTrapRoutes1121Tests.NX, SimTrapRoutes1121Tests.NZ, 0, 0);
        BlockPos center = cell(ctx, 4, 4);
        BlockPos next = cell(ctx, 2 * SimTrapRoutes1121Tests.NX, 2 * SimTrapRoutes1121Tests.NZ);
        int dx = Integer.signum(next.getX() - center.getX());
        int dz = Integer.signum(next.getZ() - center.getZ());
        BlockPos stand = at(center, dx, dz, 26);
        BlockPos inside = at(center, dx, dz, 8);
        BlockPos doorway = null;
        for (int k = 12; k <= 17 && doorway == null; k++) {
            BlockPos b = at(center, dx, dz, k);
            doorway = maze.equals(room(ctx, b)) && !inServerRoom(ctx, b) ? b : null;
        }
        System.out.println("[" + NAME + "] stand " + stand + " in " + room(ctx, stand) + ", inside " + inside + " in "
                + room(ctx, inside) + ", doorway " + doorway);
        if (!maze.equals(room(ctx, inside)) || !inServerRoom(ctx, inside) || maze.equals(room(ctx, stand)) || doorway == null) {
            failures.add("setup: the blocks are not where they were meant");
            return;
        }
        long mark = LogTap.mark();
        Vec3 refused = warp(ctx, stand, inside, failures);
        boolean said = LogTap.since(mark).stream().anyMatch(l -> l.contains(REFUSAL));
        Vec3 taken = warp(ctx, stand, doorway, failures);
        String res = "onto the maze block he ended at " + refused + ", told " + said + "; onto the doorway block at " + taken;
        System.out.println("[" + NAME + "] " + res);
        if (refused == null || refused.distanceTo(Vec3.atBottomCenterOf(stand.above())) > 1 || !said) {
            failures.add("an etherwarp into the maze was not refused: " + res);
        }
        if (taken == null || taken.distanceTo(Vec3.atBottomCenterOf(doorway.above())) > 1) {
            failures.add("the etherwarp onto the doorway did not land: " + res);
        }
    }

    /** One etherwarp by the real keys from {@code from} onto {@code to}, the only two blocks up there; where he then is. */
    private static Vec3 warp(ClientGameTestContext ctx, BlockPos from, BlockPos to, List<String> failures) {
        blocks(ctx, from, to, true);
        Vec3 feet = Vec3.atBottomCenterOf(from.above());
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            server.execute(() -> server.getPlayerList().getPlayer(id).teleportTo(feet.x, feet.y, feet.z));
            mc.player.getInventory().setSelectedSlot(0);
        });
        ctx.waitTicks(20);
        ctx.getInput().holdKey(o -> o.keyShift);
        ctx.waitTicks(10);
        boolean ready = ctx.computeOnClient(mc -> {
            Vec3 d = Vec3.atBottomCenterOf(to.above()).subtract(mc.player.getEyePosition());
            mc.player.setYRot((float) Math.toDegrees(Mth.atan2(-d.x, d.z)));
            mc.player.setXRot((float) Math.toDegrees(-Mth.atan2(d.y, Math.hypot(d.x, d.z))));
            return mc.player.onGround() && mc.player.isCrouching() && mc.player.position().distanceTo(feet) < 0.6;
        });
        if (!ready) {
            failures.add("setup: he does not sneak on the block at " + from.toShortString());
            return null;
        }
        ctx.waitTicks(3);
        ctx.getInput().pressKey(o -> o.keyUse);
        ctx.waitTicks(15);
        Vec3 now = ctx.computeOnClient(mc -> mc.player.position());
        ctx.getInput().releaseKey(o -> o.keyShift);
        blocks(ctx, from, to, false);
        ctx.waitTicks(20);
        return now;
    }

    private static void blocks(ClientGameTestContext ctx, BlockPos a, BlockPos b, boolean there) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                for (BlockPos p : new BlockPos[]{a, b}) {
                    server.overworld().setBlock(p, (there ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 3);
                }
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 200);
        ctx.waitTicks(3);
    }

    private static BlockPos at(BlockPos c, int dx, int dz, int k) {
        return new BlockPos(c.getX() + dx * k, Y, c.getZ() + dz * k);
    }

    private static BlockPos cell(ClientGameTestContext ctx, int gx, int gz) {
        return ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter",
                new Class<?>[]{int.class, int.class}, new Object[]{gx, gz}));
    }

    private static boolean inServerRoom(ClientGameTestContext ctx, BlockPos p) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(LAYOUT, "inServerRoom",
                new Class<?>[]{double.class, double.class}, new Object[]{p.getX() + 0.5, p.getZ() + 0.5}));
    }

    private static String room(ClientGameTestContext ctx, BlockPos p) {
        return ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "roomNameAt",
                new Class<?>[]{int.class, int.class}, new Object[]{p.getX(), p.getZ()}));
    }
}
