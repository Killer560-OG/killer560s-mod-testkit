package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 62-argrim-1231-firsthop* (mod firsthop-reaim-1231): the first warp of a path planned ahead, aimed again with the fine aim
 * because he has settled 0.05 under the planned spot, sent under GrimAC. {@code -same-*}: his action in that tick.
 */
final class AcFirstHop1231Cases {

    private AcFirstHop1231Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        Pairs1222.both(s, "62-argrim-1231-firsthop", c -> row(c, null, null));
        Pairs1222.both(s, "62-argrim-1231-firsthop-same-use", c -> row(c, SameTick.Act.USE, null));
        Pairs1222.both(s, "62-argrim-1231-firsthop-same-attack", c -> row(c, SameTick.Act.ATTACK, null));
        Pairs1222.both(s, "62-argrim-1231-firsthop-same-swap", c -> row(c, SameTick.Act.SWAP, null));
        Pairs1222.both(s, "62-argrim-1231-firsthop-same-tp", c -> row(c, null, "tp"));
        Pairs1222.both(s, "62-argrim-1231-firsthop-same-second", c -> row(c, null, "second"));
    }

    private static void row(Session c, SameTick.Act act, String then) {
        ClientGameTestContext ctx = c.ctx();
        int f = GrimAutoRoutesTests.F;
        boolean hits = act == SameTick.Act.ATTACK;
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        // The sim case's two posts: rows 11 and 17 of the arena, columns 14 and 15, him in block (15, 8).
        Map<int[], String> posts = new LinkedHashMap<>();
        Map<int[], String> gone = new LinkedHashMap<>();
        for (int y = f; y <= f + 1; y++) {
            int[][] cells = {{14, y, 8 + SimAcFirstHop1231Tests.POST_NEAR}, {15, y, 8 + SimAcFirstHop1231Tests.POST_FAR}};
            for (int[] cell : cells) {
                posts.put(cell, "minecraft:stone");
                gone.put(cell, "minecraft:air");
            }
        }
        SameTick st = null;
        try {
            GrimAutoRoutesTests.setBlocks(ctx, posts);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            ctx.waitTicks(20);
            double[] fit = ctx.computeOnClient(mc -> SimAcFirstHop1231Tests.slit((dx, dz) -> real(15 + dx, f, 8 + dz),
                    d -> realBlock(14, f - 1, 8 + d), "62-argrim-1231-firsthop"));
            check(fit != null, "setup: no stand behind the posts where only the fine aim sees the block");
            GrimAutoRoutesTests.tpRel(ctx, 15 + fit[0], 8 + fit[1], 0f, 0f);
            ctx.waitTicks(20);
            Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
            Vec3 from = at.add(0, 0.05, 0);
            Object[] way = ctx.computeOnClient(mc -> SimAcFirstHop1231Tests.look(at, from,
                    realBlock(14, f - 1, 8 + (int) fit[2]), SimAcFirstHop1231Tests.Kind.SETTLE, "62-argrim-1231-firsthop",
                    true));
            check(way != null, "setup: where he was put is not the stand that fits");
            Vec3 planFrom = from;
            Vec3 stood = at;
            Object[] found = way;
            if (hits) {
                c.server().command("execute at @a[limit=1] run summon interaction ~ ~-1.5 ~ {width:5f,height:5f,"
                        + "Tags:[\"firsthophit\"]}");
                ctx.waitTicks(5);
            }
            long m = LogTap.mark();
            int replans = SimAcFirstHop1231Tests.replans(ctx);
            if (act != null) {
                st = ctx.computeOnClient(mc -> {
                    SameTick t = SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 4)
                            .armedBy(() -> GrimAutoRoutesTests.logHas(m, "planned ahead"));
                    t.allow(act == SameTick.Act.USE ? 1 : 3);
                    return t;
                });
            }
            AtomicReference<String> done = new AtomicReference<>();
            BlockPos goal = (BlockPos) found[0];
            if ("tp".equals(then)) {
                c.server().command("execute as @a at @s run tp @s ~ ~ ~");
            }
            ctx.runOnClient(mc -> {
                SimAcFirstHop1231Tests.go(planFrom, goal, (Float) found[1], (Float) found[2], done);
                if ("second".equals(then)) {
                    SimAcFirstHop1231Tests.go(planFrom, goal, (Float) found[1], (Float) found[2], done);
                }
            });
            boolean finished = GrimAutoRoutesTests.waitFor(ctx, 80, () -> done.get() != null);
            ctx.waitTicks(10);
            if (st != null) {
                SameTick his = st;
                ctx.runOnClient(mc -> his.close());
            }
            replans = SimAcFirstHop1231Tests.replans(ctx) - replans;
            Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
            String line = "from " + stood + " onto " + goal.toShortString() + ", finished " + finished + ", planned again "
                    + replans + ", at " + end;
            c.note(line);
            for (String l : LogTap.since(m)) {
                if (l.contains("[Path]")) {
                    System.out.println("  " + l.substring(l.indexOf("[Path]")));
                }
            }
            check(GrimAutoRoutesTests.logHas(m, "planned ahead"), "setup: the path planned ahead was never run");
            check(replans == 0, "the first warp was thrown away and planned again: " + line);
            // His own right click with the AOTV is his own warp: it moves him on from the landing.
            if (act != SameTick.Act.USE) {
                check(BlockPos.containing(end).below().distManhattan(goal) <= 1, "he did not get to the goal: " + line);
            }
            if (st != null) {
                SameTick.judge(c, st, "firsthop " + act, SameTick.Expect.MET);
            }
        } finally {
            SameTick his = st;
            ctx.runOnClient(mc -> {
                if (his != null) {
                    his.close();
                }
                ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "cancel");
            });
            if (hits) {
                c.server().command("kill @e[tag=firsthophit]");
            }
            GrimAutoRoutesTests.setBlocks(ctx, gone);
        }
    }

    private static Vec3 real(double x, double y, double z) {
        Object frame = ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current");
        return (Vec3) ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords", "toReal",
                new Class<?>[]{frame.getClass(), double.class, double.class, double.class}, new Object[]{frame, x, y, z});
    }

    private static BlockPos realBlock(int x, int y, int z) {
        Object frame = ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current");
        return (BlockPos) ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords", "toRealBlock",
                new Class<?>[]{frame.getClass(), BlockPos.class}, new Object[]{frame, new BlockPos(x, y, z)});
    }

    private static void check(boolean ok, String why) {
        if (!ok) {
            throw new AssertionError(why);
        }
    }
}
