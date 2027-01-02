package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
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
        // The sim case's two posts and stand, in world directions round the arena's middle.
        BlockPos base = ctx.computeOnClient(mc -> realBlock(15, f, 15)).offset(0, 0, -6);
        List<BlockPos> posts = new ArrayList<>();
        for (int y = 0; y <= 1; y++) {
            posts.add(base.offset(-1, y, SimAcFirstHop1231Tests.POST_NEAR));
            posts.add(base.offset(0, y, SimAcFirstHop1231Tests.POST_FAR));
        }
        SameTick st = null;
        try {
            blocks(c, posts, "minecraft:stone");
            ctx.waitFor(mc -> posts.stream().allMatch(p -> !mc.level.getBlockState(p).isAir()), 100);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            ctx.waitTicks(20);
            double[] fit = ctx.computeOnClient(mc -> SimAcFirstHop1231Tests.slit(
                    (dx, dz) -> new Vec3(base.getX() + dx, base.getY(), base.getZ() + dz),
                    d -> base.offset(-1, -1, d), "62-argrim-1231-firsthop"));
            check(fit != null, "setup: no stand behind the posts where only the fine aim sees the block");
            Vec3 spot = new Vec3(base.getX() + fit[0], base.getY(), base.getZ() + fit[1]);
            c.server().command(String.format(java.util.Locale.ROOT, "tp @a %.4f %.1f %.4f", spot.x, spot.y, spot.z));
            ctx.waitFor(mc -> mc.player.onGround() && mc.player.position().distanceTo(spot) < 0.1, 100);
            ctx.waitTicks(20);
            Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
            Vec3 from = at.add(0, 0.05, 0);
            Object[] way = ctx.computeOnClient(mc -> SimAcFirstHop1231Tests.look(at, from,
                    base.offset(-1, -1, (int) fit[2]), SimAcFirstHop1231Tests.Kind.SETTLE, "62-argrim-1231-firsthop", true));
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
                    int[] seen = {-1};
                    SameTick t = SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 4)
                            .armedBy(() -> {
                                // The warp goes two ticks after the path is taken up: his action starts in that one.
                                if (seen[0] < 0 && GrimAutoRoutesTests.logHas(m, "planned ahead")) {
                                    seen[0] = mc.player.tickCount;
                                }
                                return seen[0] >= 0 && mc.player.tickCount - seen[0] >= (act == SameTick.Act.USE ? 2 : 0);
                            });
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
            blocks(c, posts, "minecraft:air");
        }
    }

    private static void blocks(Session c, List<BlockPos> at, String block) {
        for (BlockPos p : at) {
            c.server().command("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " " + block);
        }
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
