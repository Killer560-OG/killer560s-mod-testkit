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
 *   <li>62-argrim-1231-shorthop: the path's plain first hop lands one block west and two north of its prediction (the
 *       server alone has a block the client does not). The hop behind it is already out; none after it may be cast from a
 *       predicted spot, so the path ends where it should with no broken chain.</li>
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

    private static JsonObject node(String type, int[] at) {
        JsonObject o = GrimAutoRoutesTests.node(type, at[0], at[2], 0f, 0f);
        o.addProperty("y", (double) at[1]);
        return o;
    }

    private static String feet(int[] at) {
        return (at[0] + 0.5) + "," + at[1] + "," + (at[2] + 0.5);
    }

    /** A saved hop from {@code a} (feet) onto the top of the block under {@code b}. */
    private static JsonObject hop(int[] a, int[] b) {
        JsonObject o = new JsonObject();
        o.addProperty("x", a[0] + 0.5);
        o.addProperty("y", (double) a[1]);
        o.addProperty("z", a[2] + 0.5);
        o.addProperty("yaw", GrimAutoRoutesTests.relYawTo(a[0], a[2], b[0], b[2]));
        o.addProperty("pitch", (float) Math.toDegrees(Math.atan2(a[1] + 1.27 - b[1], Math.hypot(b[0] - a[0], b[2] - a[2]))));
        o.addProperty("target", b[0] + "," + (b[1] - 1) + "," + b[2]);
        return o;
    }

    private static void shortHop(Session c) {
        ClientGameTestContext ctx = c.ctx();
        // his Layers #9: three up, the plain hop goes one east and three south; then back north, far, and onto a pillar
        int[][] s = {{12, F + 3, 6}, {13, F, 9}, {15, F, 22}, {24, F + 4, 8}, {24, F, 20}};
        item(c);
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        GrimAutoRoutesTests.setBlocks(ctx, Map.of(new int[]{12, F + 2, 6}, "minecraft:stone",
                new int[]{24, F + 3, 8}, "minecraft:stone"));
        JsonObject path = node("PATH", s[0]);
        path.addProperty("start", true);
        path.addProperty("planFrom", feet(s[0]));
        path.addProperty("planTo", feet(s[s.length - 1]));
        path.addProperty("planBreakers", 0);
        com.google.gson.JsonArray hops = new com.google.gson.JsonArray();
        for (int i = 0; i + 1 < s.length; i++) {
            hops.add(hop(s[i], s[i + 1]));
        }
        path.add("path", hops);
        GrimAutoRoutesTests.writeRoute(ctx, List.of(path, node("PATH", s[s.length - 1])));
        BlockPos hidden = arenaBlock(ctx, s[1][0], s[1][1], s[1][2]);
        try {
            // The server alone keeps the block: the client's copy is taken back out, so its prediction does not know it.
            c.server().command("setblock " + at(hidden) + " minecraft:stone");
            ctx.waitFor(mc -> mc.level.getBlockState(hidden).is(Blocks.STONE), 200);
            ctx.runOnClient(mc -> mc.level.setBlock(hidden, Blocks.AIR.defaultBlockState(), 16));
            ctx.runOnClient(mc -> Latency.install(50));
            ctx.waitTicks(40);
            stop(ctx);
            int plain0 = count(ctx, "plainHops");
            int broken0 = count(ctx, "zeroPingBroken");
            long mark = LogTap.mark();
            GrimAutoRoutesTests.warpOnto(ctx, 10.5, 6.5, 12, 6, () -> { });
            for (int i = 0; i < 200 && !at(ctx, s[s.length - 1]); i++) {
                ctx.waitTicks(1);
            }
            ctx.waitTicks(20);
            int plain = count(ctx, "plainHops") - plain0;
            int broken = count(ctx, "zeroPingBroken") - broken0;
            boolean landed = at(ctx, s[s.length - 1]);
            boolean off = LogTap.since(mark).stream().anyMatch(l -> l.contains("landing confirmed by the server")
                    && !l.contains("(0.00 off"));
            String line = "plain hops " + plain + ", short landing seen " + off + ", broken " + broken + ", landed " + landed;
            System.out.println("[62-argrim-1231-shorthop] " + line);
            c.note(line);
            GrimAutoRoutesTests.check(plain > 0 && off, "not a reproduction, no short plain hop: " + line);
            GrimAutoRoutesTests.check(broken == 0 && landed, "a warp behind the short one went astray: " + line);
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
