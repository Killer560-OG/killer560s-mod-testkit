package dev.testkit.gametest;

import dev.testkit.harness.PacketWatch;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1225-sim-ac-chestunder</b> (mod ac-chestunderfoot-1225). His Slime, three runs of 12-23 to 12-25: the route ended in the
 * cell of a secret chest, the trip out began straight down onto its lid, and Secret Aura's click on it was unpaired when
 * that warp went: the chest kept the use ("already been searched") and the trip was planned again ~10 ticks later. Here a
 * chest is put in his own cell, a path leads over its lid to a block in sight, and he has clicked the floor beside him.
 * Round 1 clicks under the last-node hold, round 2 with no hold. Nothing may be sent at the chest: planned again, landed.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcChestUnder1225Tests implements FabricClientGameTest {

    private static final String NAME = "1225-sim-ac-chestunder";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcAudit1216Kit.run(ctx, NAME, (c, failures, name) -> {
            round(c, failures, true);
            round(c, failures, false);
        });
    }

    private static void round(ClientGameTestContext ctx, List<String> failures, boolean held) {
        String round = held ? "held" : "no hold";
        BlockPos cell = ctx.computeOnClient(mc -> mc.player.blockPosition());
        put(ctx, cell, Blocks.CHEST.defaultBlockState());
        Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
        Vec3 lid = Vec3.upFromBottomCenterOf(cell, 1.05);
        Object[] way = ctx.computeOnClient(mc -> cell.equals(landing(at, 0, 90)) ? sight(lid, at) : null);
        if (way == null) {
            failures.add(round + ": setup: no path over the chest at " + cell.toShortString() + " from " + at);
            put(ctx, cell, Blocks.AIR.defaultBlockState());
            return;
        }
        ctx.runOnClient(mc -> {   // a click pairs only with a use whose heard look meets a block
            mc.player.setYRot(0);
            mc.player.setXRot(80);
        });
        ctx.waitTicks(3);
        BlockPos goal = (BlockPos) way[0];
        AtomicReference<String> done = new AtomicReference<>();
        long mark = LogTap.mark();
        int halves = ctx.computeOnClient(mc -> halves());
        PacketWatch.start();
        ctx.runOnClient(mc -> {
            if (held) {
                hold(true);
            } else {
                clickFloor(mc, cell);
            }
            go(at, goal, List.of(node(at, 0, 90), node(lid, (Float) way[1], (Float) way[2])), done);
        });
        if (held) {
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> clickFloor(mc, cell));
            ctx.waitTicks(2);
            ctx.runOnClient(mc -> hold(false));
        }
        int ticks = 0;
        for (; ticks < 80 && done.get() == null; ticks++) {
            ctx.waitTicks(1);
        }
        PacketWatch.stop();
        int chestClicks = ctx.computeOnClient(mc -> halves()) - halves;
        Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
        String line = String.format(Locale.US, "%s: chest %s, goal %s: %s %d tick(s) after the go, %d use(s), %d click(s) on a block first, at %s", round,
                cell.toShortString(), goal.toShortString(), done.get(), ticks, PacketWatch.itemUses(), chestClicks, end);
        System.out.println("[" + NAME + "] " + line);
        if (logged(mark, "never landed") || chestClicks > 0) {
            failures.add("the first warp went to the chest and was lost: " + line);
        }
        if (!logged(mark, "would go to the block at")) {
            failures.add("the path was not planned around the chest: " + line);
        }
        if (done.get() == null || BlockPos.containing(end).below().distManhattan(goal) > 1) {
            failures.add("he did not get to the goal: " + line);
        }
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "cancel");
            if (mc.player.containerMenu != mc.player.inventoryMenu) {
                mc.player.closeContainer();
            }
        });
        put(ctx, cell, Blocks.AIR.defaultBlockState());
        ctx.waitTicks(10);
    }

    private static int halves() {
        return (Integer) ModUnderTest.staticCall("com.killer560.hub.util.RightClick", "blockHalvesSent");
    }

    private static void hold(boolean on) {
        ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "setHold", new Class<?>[]{boolean.class}, new Object[]{on});
    }

    /** The block half of a right click on the floor beside him, with no second half: the server waits for one. */
    private static void clickFloor(net.minecraft.client.Minecraft mc, BlockPos cell) {
        BlockPos floor = cell.below();
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.upFromBottomCenterOf(floor, 1.0), Direction.UP, floor, false));
    }

    private static void put(ClientGameTestContext ctx, BlockPos at, BlockState state) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> server.overworld().setBlockAndUpdate(at, state));
        });
        ctx.waitFor(mc -> mc.level.getBlockState(at).is(state.getBlock()), 100);
        ctx.waitTicks(3);
    }

    /** A block 8 to 30 off that a warp from {@code from} lands on and one from {@code also} reaches too: {block, yaw, pitch}; null when none. */
    private static Object[] sight(Vec3 from, Vec3 also) {
        double eh = (Double) ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "eyeHeight", new Class<?>[]{boolean.class}, new Object[]{true});
        double range = (Double) ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "hopRange", new Class<?>[]{}, new Object[]{});
        for (int pitch = 5; pitch <= 75; pitch += 5) {
            for (int yaw = 0; yaw < 360; yaw += 10) {
                BlockPos l = landing(from, yaw, pitch);
                double d = l == null ? 0 : Vec3.atCenterOf(l).distanceTo(from);
                if (d >= 8 && d <= 30 && ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "getEtherwarpDirection", new Class<?>[]{Vec3.class,
                        BlockPos.class, double.class}, new Object[]{also.add(0, eh, 0), l, range + 1.0}) != null) {
                    return new Object[]{l, (float) yaw, (float) pitch};
                }
            }
        }
        return null;
    }

    private static BlockPos landing(Vec3 feet, float yaw, float pitch) {
        double eh = (Double) ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "eyeHeight", new Class<?>[]{boolean.class}, new Object[]{true});
        Object hit = ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "getEtherPos", new Class<?>[]{Vec3.class, float.class, float.class,
                double.class}, new Object[]{feet.add(0, eh, 0), yaw, pitch, 61.0});
        return (Boolean) ModUnderTest.call(hit, "succeeded", new Class<?>[]{}, new Object[]{})
                ? (BlockPos) ModUnderTest.call(hit, "pos", new Class<?>[]{}, new Object[]{}) : null;
    }

    private static Object node(Vec3 at, float yaw, float pitch) {
        try {
            var ctor = Class.forName(SimAcAudit1216Kit.NODE).getDeclaredConstructor(double.class, double.class, double.class,
                    BlockPos.class, float.class, float.class);
            ctor.setAccessible(true);
            return ctor.newInstance(at.x, at.y, at.z, BlockPos.containing(at), yaw, pitch);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Client thread: the path {@code nodes} planned ahead to {@code goal}, then asked for. */
    private static void go(Vec3 from, BlockPos goal, List<Object> nodes, AtomicReference<String> done) {
        ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "offerPreplan", new Class<?>[]{Vec3.class, BlockPos.class, int.class,
                boolean.class, List.class}, new Object[]{from, goal, -1, false, nodes});
        ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "etherPath", new Class<?>[]{BlockPos.class, Runnable.class},
                new Object[]{goal, (Runnable) () -> done.set("done")});
    }

    private static boolean logged(long mark, String text) {
        return LogTap.since(mark).stream().anyMatch(l -> l.contains(text));
    }
}
