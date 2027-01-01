package dev.testkit.gametest;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketTrace;
import dev.testkit.mixin.AccessorConnection;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * f2corrections-1231, two server corrections of his 12-31 F2 runs.
 * <ul>
 *   <li>62-argrim-1231-shorthop: the path's plain first hop lands one block short of its prediction (the server alone has a
 *       block the client does not). The hop behind it is already out; the next may only go once every landing is heard.</li>
 *   <li>62-argrim-1231-lateack: a block click with the AOTV whose ack is late: the Interactive Map's warp goes after the ack.</li>
 * </ul>
 */
final class F2Corrections1231Cases {

    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final int F = GrimAutoRoutesTests.F;

    private F2Corrections1231Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("62-argrim-1231-shorthop", F2Corrections1231Cases::shortHop);
        s.test("62-argrim-1231-lateack", F2Corrections1231Cases::lateAck);
    }

    private static int count(ClientGameTestContext ctx, String getter) {
        return ctx.computeOnClient(mc -> ((Number) ModUnderTest.staticCall(EXECUTOR, getter)).intValue());
    }

    private static void stop(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"}));
    }

    private static void item(Session c) {
        c.hx().give(0, "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1},unbreakable={}]");
        c.ctx().waitTicks(5);
    }

    private static void shortHop(Session c) {
        ClientGameTestContext ctx = c.ctx();
        int[][] s = ArPlainHop1230Cases.SPOTS;
        JsonObject src = ArPlainHop1230Cases.path(1, s.length - 1);
        src.addProperty("start", true);
        ArPlainHop1230Cases.stage(c, List.of(src, ArPlainHop1230Cases.node("PATH", s[s.length - 1])));
        // One block west of the planned blocks too, so the warps behind the short one still have something to land on.
        GrimAutoRoutesTests.setBlocks(ctx, Map.of(new int[]{s[3][0] - 1, s[3][1] - 1, s[3][2]}, "minecraft:stone",
                new int[]{s[5][0] - 1, s[5][1] - 1, s[5][2]}, "minecraft:stone"));
        // Over the first hop's planned spot: the plain teleport stops one block short of it, at the same height.
        BlockPos hidden = arenaBlock(ctx, s[2][0], s[2][1] + 1, s[2][2]);
        try {
            // The server alone keeps the block: the client's copy is taken back out, so its prediction does not know it.
            c.server().command("setblock " + at(hidden) + " minecraft:stone");
            ctx.waitFor(mc -> mc.level.getBlockState(hidden).is(Blocks.STONE), 200);
            ctx.runOnClient(mc -> mc.level.setBlock(hidden, Blocks.AIR.defaultBlockState(), 16));
            ctx.runOnClient(mc -> Latency.install(100));
            ctx.waitTicks(40);
            stop(ctx);
            int plain0 = count(ctx, "plainHops");
            long mark = LogTap.mark();
            boolean ran = ArPlainHop1230Cases.open(c);
            ctx.waitTicks(100);
            int plain = count(ctx, "plainHops") - plain0;
            List<String> log = LogTap.since(mark);
            int off = 0;
            while (off < log.size() && !(log.get(off).contains("landing confirmed by the server")
                    && !log.get(off).contains("(0.00 off"))) {
                off++;
            }
            // From the short landing until the warps behind it are answered or the chain is dropped, nothing more may be sent.
            int end = off;
            boolean sentOn = false;
            while (end < log.size() && !log.get(end).contains("; 0 still in flight") && !log.get(end).contains("Chain cleared")) {
                sentOn |= log.get(end++).contains("use sent (#");
            }
            boolean behind = end > off;
            String line = "ran " + ran + ", plain hops " + plain + ", short landing seen " + (off < log.size())
                    + " with warps behind it " + behind + ", answered or dropped " + (end < log.size()) + ", sent on " + sentOn;
            System.out.println("[62-argrim-1231-shorthop] " + line);
            c.note(line);
            GrimAutoRoutesTests.check(plain > 0 && behind && end < log.size(),
                    "not a reproduction, no short plain hop with warps behind it: " + line);
            GrimAutoRoutesTests.check(!sentOn, "a warp went from a predicted spot after the short landing: " + line);
        } finally {
            ctx.runOnClient(mc -> Latency.remove());
            stop(ctx);
            c.server().command("setblock " + at(hidden) + " minecraft:air");
        }
    }

    private static BlockPos arenaBlock(ClientGameTestContext ctx, int x, int y, int z) {
        return ctx.computeOnClient(mc -> GrimAutoRoutesTests.real(ModUnderTest.staticCall(
                "com.killer560.hub.autoroutes.RouteCoords$Frame", "current"), x, y, z));
    }

    private static String at(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    private static boolean at(ClientGameTestContext ctx, int[] spot) {
        BlockPos floor = arenaBlock(ctx, spot[0], spot[1], spot[2]);
        return ctx.computeOnClient(mc -> mc.player.position().distanceTo(Vec3.atBottomCenterOf(floor)) < 0.6);
    }

    /** Holds only the block acks back {@code ms}; everything else goes on. */
    private static final class AckHold extends ChannelInboundHandlerAdapter {
        static final String NAME = "testkit_ackhold";
        volatile long releasedAt;
        private final long ms;

        AckHold(long ms) {
            this.ms = ms;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (msg instanceof ClientboundBlockChangedAckPacket) {
                ctx.executor().schedule(() -> {
                    releasedAt = System.nanoTime();
                    ctx.fireChannelRead(msg);
                }, ms, TimeUnit.MILLISECONDS);
            } else {
                ctx.fireChannelRead(msg);
            }
        }
    }

    private static void lateAck(Session c) {
        ClientGameTestContext ctx = c.ctx();
        int[] to = {16, F, 6};
        item(c);
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        long[] sent = new long[2];
        Consumer<Packet<?>> before = PacketTrace.tap;
        // The hold is judged against the measured ping: an earlier case's added latency has to have left it.
        ctx.waitFor(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.util.PingTracker", "automationMs") < 40, 1200);
        AckHold hold = new AckHold(600);
        try {
            GrimAutoRoutesTests.tpRel(ctx, 4.5, 6.5, GrimAutoRoutesTests.relYawTo(4, 6, 5, 6),
                    (float) Math.toDegrees(Math.atan2(1.62, 1.0)));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            ctx.waitTicks(10);
            BlockPos floor = arenaBlock(ctx, 5, F - 1, 6);
            BlockPos goal = arenaBlock(ctx, to[0], F - 1, to[2]);
            ctx.runOnClient(mc -> ((AccessorConnection) mc.getConnection().getConnection()).testkit$channel().pipeline()
                    .addBefore("packet_handler", AckHold.NAME, hold));
            PacketTrace.tap = p -> {
                if (before != null) {
                    before.accept(p);
                }
                if (p instanceof ServerboundUseItemOnPacket && sent[0] == 0) {
                    sent[0] = System.nanoTime();
                } else if (p instanceof ServerboundUseItemPacket && sent[0] != 0 && sent[1] == 0) {
                    sent[1] = System.nanoTime();
                }
            };
            // His 13:00:24: a block click with the AOTV, and the Interactive Map's first warp right behind it.
            ctx.runOnClient(mc -> {
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false));
                ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.ClearExecutor", "etherPath",
                        new Class<?>[]{BlockPos.class, Runnable.class}, new Object[]{goal, null});
            });
            for (int i = 0; i < 100 && !at(ctx, to); i++) {
                ctx.waitTicks(1);
            }
            boolean landed = at(ctx, to);
            long gap = sent[0] == 0 || sent[1] == 0 ? -1 : (sent[1] - sent[0]) / 1_000_000;
            boolean acked = hold.releasedAt != 0 && sent[1] >= hold.releasedAt;
            String line = "click to warp " + gap + " ms, ack held 600 ms, warp after the ack " + acked + ", landed " + landed;
            System.out.println("[62-argrim-1231-lateack] " + line);
            c.note(line);
            GrimAutoRoutesTests.check(gap >= 0 && hold.releasedAt != 0, "not a reproduction, no click and warp: " + line);
            GrimAutoRoutesTests.check(acked && landed, "the warp went before the click was acked: " + line);
        } finally {
            PacketTrace.tap = before;
            ctx.runOnClient(mc -> {
                var pipe = ((AccessorConnection) mc.getConnection().getConnection()).testkit$channel().pipeline();
                if (pipe.get(AckHold.NAME) != null) {
                    pipe.remove(AckHold.NAME);
                }
            });
        }
    }
}
