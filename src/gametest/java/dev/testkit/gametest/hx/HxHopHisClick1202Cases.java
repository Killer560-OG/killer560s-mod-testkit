package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * HIS CLICK AFTER A HOP (ac-hop-hisclick-rotplace-1202, cheat jar only): the shared hop executor (ClearExecutor, the one Auto
 * Clear and the Interactive Map send their warps through) turns the body to the warp's look for its use and gives it back the
 * next tick, so the server's last heard look is the hop's while his own right click lands the tick after. When that tick's
 * movement packet leaves later than GrimAC's 15 ms lend (a slow tick: the client stalls 40 ms right after his click), the
 * click is judged by the hop's look and draws RotationPlace post-flying. The warp is Dungeons Autopilot's green room warp
 * (the stage of 1126-hx-greenwarp-same-*), a stone wall stands in his view so his click is a block click.
 * <p>
 * Names: 1202-hx-hopclick-use-1, 1202-hx-hopclick-use-2, 1202-hx-hopclick-use-3 (his block click 1, 2, 3 ticks after the
 * warp's use_item), 1202-hx-hopclick-attack-1, 1202-hx-hopclick-swap-1 (his hit round him / hotbar scroll the next tick).
 * Each must land at least 3 warps, put his action on the wire after a warp, and draw no GrimAC flag.
 */
final class HxHopHisClick1202Cases {

    private static final int GAP_MS = 40;

    private HxHopHisClick1202Cases() {
    }

    static void register(Session s) {
        for (int n = 1; n <= 3; n++) {
            int after = n;
            s.test("1202-hx-hopclick-use-" + n, c -> run(c, SameTick.Act.USE_CLICK, after));
        }
        s.test("1202-hx-hopclick-attack-1", c -> run(c, SameTick.Act.ATTACK, 1));
        s.test("1202-hx-hopclick-swap-1", c -> run(c, SameTick.Act.SWAP, 1));
    }

    private static void run(Session c, SameTick.Act act, int after) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Dungeons Autopilot is cheat-only");
            return;
        }
        SameTick st = null;
        String wall = null;
        AtomicInteger hops = new AtomicInteger();
        try {
            BlockPos[] ends = HxGreenWarp1126Cases.stage(c, act == SameTick.Act.ATTACK);
            int x = ends[0].getX();
            int z = (ends[0].getZ() + ends[1].getZ()) / 2;
            // His view (yaw 90, level) meets this wall 3 blocks away from both ends: his right click is a block click.
            c.server().command(String.format("fill %d 69 %d %d 72 %d stone", x - 3, z - 9, x - 3, z + 9));
            wall = String.format("fill %d 69 %d %d 72 %d air", x - 3, z - 9, x - 3, z + 9);
            c.waitUntil("the wall on the client", mc -> !mc.level.getBlockState(new BlockPos(x - 3, 70, z)).isAir(), 100);
            int[] since = {-1};
            boolean[] sawUse = {false};
            c.onClient(mc -> {
                blockUses.set(0);
                origTap = dev.testkit.harness.PacketTrace.tap;
                dev.testkit.harness.PacketTrace.tap = p -> {
                    if (origTap != null) origTap.accept(p);
                    if (p instanceof ServerboundUseItemOnPacket) blockUses.incrementAndGet();
                };
                return null;
            });
            st = c.onClient(mc -> SameTick.start(act, Integer.MAX_VALUE, p -> {
                if (p instanceof ServerboundUseItemPacket) {
                    sawUse[0] = true;
                    hops.incrementAndGet();
                }
                return p instanceof ServerboundUseItemPacket || p instanceof ServerboundPlayerInputPacket in && in.input().shift();
            }, 4, 5));
            SameTick st0 = st;
            c.onClient(mc -> {
                st0.forceWhen(() -> {
                    // Asked at each tick's END: 0 on the hop's own tick, so his action goes out at the next START for after = 1.
                    if (sawUse[0]) {
                        sawUse[0] = false;
                        since[0] = 0;
                    } else if (since[0] >= 0) {
                        since[0]++;
                    }
                    return since[0] == after - 1;
                });
                if (act == SameTick.Act.USE_CLICK) st0.gapMs(GAP_MS);
                return null;
            });
            int warps0 = HxGreenWarp1126Cases.warps(c);
            int legs = 0;
            int settled = 0;
            for (int i = 0; i < 240; i++) {
                String r = HxGreenWarp1126Cases.result(c);
                if (!"warping".equals(r) && !"armed".equals(r) && (settled++ > 6 || legs == 0)) {
                    HxGreenWarp1126Cases.go(c, ends[legs % 2]);
                    legs++;
                    settled = 0;
                }
                c.ctx().waitTick();
            }
            int landed = HxGreenWarp1126Cases.warps(c) - warps0;
            c.note(String.format(java.util.Locale.US, "hop + his %s %d tick(s) after: %d leg(s) asked, %d warp(s) landed, %d hop use(s), "
                    + "%d block click(s) of his on the wire", act, after, legs, landed, hops.get(), blockUses.get()));
            c.check(landed >= 3, "only " + landed + " warp(s) landed (nothing tested)");
            if (act == SameTick.Act.USE_CLICK) {
                c.check(blockUses.get() >= 3, "his block click reached the wire only " + blockUses.get() + " time(s) (nothing tested)");
            }
            SameTick.judge(c, st, "hop " + after + " tick(s) before his action", SameTick.Expect.ACTED);
            st = null;
        } finally {
            if (st != null) {
                SameTick st2 = st;
                c.onClient(mc -> {
                    st2.close();
                    return null;
                });
            }
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.tap = origTap;
                return null;
            });
            if (wall != null) c.server().command(wall);
            HxGreenWarp1126Cases.clean(c);
        }
    }

    /** use_item_on packets sent (his wall clicks; the hop's use is a use_item), counted ahead of SameTick's own tap. */
    private static final AtomicInteger blockUses = new AtomicInteger();
    private static java.util.function.Consumer<Packet<?>> origTap;
}
