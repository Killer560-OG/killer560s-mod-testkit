package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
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
        // Posts all round him: their edges leave slivers of the blocks behind.
        Map<int[], String> posts = new LinkedHashMap<>();
        Map<int[], String> gone = new LinkedHashMap<>();
        Random r = new Random(1231);
        for (int i = 0; i < 70; i++) {
            int x = 4 + r.nextInt(23);
            int z = 4 + r.nextInt(23);
            if (Math.abs(x - 15) < 2 && Math.abs(z - 15) < 2) {
                continue;
            }
            for (int y = f + r.nextInt(3); y >= f; y--) {
                posts.put(new int[]{x, y, z}, "minecraft:stone");
                gone.put(new int[]{x, y, z}, "minecraft:air");
            }
        }
        SameTick st = null;
        try {
            GrimAutoRoutesTests.setBlocks(ctx, posts);
            GrimAutoRoutesTests.tpRel(ctx, 15.5, 15.5, 0f, 0f);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            ctx.waitTicks(20);
            Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
            Vec3 from = at.add(0, 0.05, 0);
            Object[] way = ctx.computeOnClient(mc -> SimAcFirstHop1231Tests.find(at, from,
                    SimAcFirstHop1231Tests.Kind.SETTLE));
            check(way != null, "setup: no landing only the fine aim sees from " + at);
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
            BlockPos goal = (BlockPos) way[0];
            if ("tp".equals(then)) {
                c.server().command("execute as @a at @s run tp @s ~ ~ ~");
            }
            ctx.runOnClient(mc -> {
                SimAcFirstHop1231Tests.go(from, goal, (Float) way[1], (Float) way[2], done);
                if ("second".equals(then)) {
                    SimAcFirstHop1231Tests.go(from, goal, (Float) way[1], (Float) way[2], done);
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
            String line = "from " + at + " onto " + goal.toShortString() + ", finished " + finished + ", planned again "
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

    private static void check(boolean ok, String why) {
        if (!ok) {
            throw new AssertionError(why);
        }
    }
}
