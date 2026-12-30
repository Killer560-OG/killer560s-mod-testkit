package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/**
 * Three causes of server corrections on the map's warps (warp-corrections-1224, his logs of 12-23).
 * <ul>
 *   <li>1224-hx-resettle-aim: a queue's second warp, sent after he settled from the landing's y+.05 to y+.00 along a flat
 *       28-block look, must still land on its block (the old jar sends the planned look and lands a block short). The
 *       -same-&lt;idle|use|swap|tp&gt; rows put his own action in the same ticks: GrimAC stays silent.</li>
 *   <li>1224-hx-mana-refused: warp 2 of 3 is refused for mana. Warp 3 was planned from warp 2's landing: it must not go from
 *       warp 1's (the old jar held it and sent it from there once mana was back).</li>
 *   <li>1224-hx-impact-start: a one-warp path starts while a Wither Impact's teleport is still on its way. That teleport is
 *       not the path's warp: no correction.</li>
 *   <li>1227-hx-impact-two: two Wither Impacts in flight, the first answered before the path starts (his logs of 12-26,
 *       22:52:18 and 23:09:57). The second one's teleport is not the path's warp either.</li>
 *   <li>1227-hx-hop-start: the same with a plain Instant Transmission in flight (22:39:35).</li>
 * </ul>
 */
final class HxWarp1224Cases {

    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final String STATS = "playerstats.PlayerStatsFeature";
    private static final String HYPE = "minecraft:iron_sword[custom_data={id:\"HYPERION\"},unbreakable={}]";
    private static final double XA = HxStray1125Cases.XA;
    private static final double ZA = HxStray1125Cases.ZA;
    private static final double Y = HxStray1125Cases.Y;

    private HxWarp1224Cases() {
    }

    static void register(Session s) {
        s.test("1224-hx-resettle-aim", c -> resettle(c, null));
        for (String act : new String[]{"idle", "use", "swap", "tp"}) {
            s.test("1224-hx-resettle-same-" + act, c -> resettle(c, act));
        }
        s.test("1224-hx-mana-refused", HxWarp1224Cases::manaRefused);
        s.test("1224-hx-impact-start", c -> impactStart(c, 1));
        s.test("1227-hx-impact-two", c -> impactStart(c, 2));
        s.test("1227-hx-hop-start", c -> impactStart(c, 0));
    }

    private static int count(Session c, String getter) {
        return c.onClient(mc -> ((Number) Mod.staticCall(CE, getter)).intValue());
    }

    /** No ethermerge: sneaking or not, a use is Instant Transmission. */
    private static final String AOTE = "minecraft:diamond_sword[custom_data={id:\"ASPECT_OF_THE_END\"},unbreakable={}]";

    private static void use(Session c) {
        c.onClient(mc -> mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND));
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket || p instanceof ServerboundPlayerInputPacket in && in.input().shift();
    }

    private static boolean on(Vec3 at, BlockPos block) {
        return Math.abs(at.x - (block.getX() + 0.5)) < 0.1 && Math.abs(at.z - (block.getZ() + 0.5)) < 0.1;
    }

    private static void resettle(Session c, String act) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the map's warps are cheat-only");
            return;
        }
        SameTick.Act a = act == null ? null : switch (act) {
            case "use" -> SameTick.Act.USE;
            case "swap" -> SameTick.Act.SWAP;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        SameTick st = null;
        try (AutoCloseable gap = Mod.with("livemap.LiveMapConfig", "EtherwarpTickGap", 8)) {
            HxStray1125Cases.area(c);
            if (a != null) {
                st = c.onClient(mc -> SameTick.start(a, 2, HxWarp1224Cases::feature, 4, 5));
            }
            int cycles = act == null ? 2 : 3;
            int reaims0 = count(c, "firstHopReaims");
            for (int i = 0; i < cycles; i++) {
                HxStray1125Cases.standAt(c, XA, Y, ZA);
                BlockPos first = HxStray1125Cases.floor(XA + 8, ZA);
                BlockPos last = HxStray1125Cases.floor(XA + 36, ZA);
                int warps0 = HxStray1125Cases.warps(c);
                int corr0 = count(c, "serverCorrections");
                if (a == SameTick.Act.TP) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~"); // accepted in the tick the path starts
                }
                c.onClient(mc -> {
                    HxStray1125Cases.run(mc, HxStray1125Cases.nodes(mc.player.position(), first, last));
                    return null;
                });
                c.ctx().waitTicks(60);
                Vec3 end = c.onClient(mc -> mc.player.position());
                int warps = HxStray1125Cases.warps(c) - warps0;
                int corr = count(c, "serverCorrections") - corr0;
                c.note(String.format(Locale.ROOT, "%s cycle %d: %d server warp(s), %d correction(s), ended %.2f,%.2f,%.2f "
                        + "(block %s)", act == null ? "aim" : act, i, warps, corr, end.x, end.y, end.z, last.toShortString()));
                c.check(warps >= 2, "want both warps cast by the server, got " + warps);
                if (act == null) {
                    c.check(warps == 2 && corr == 0 && on(end, last), "the second warp did not land on " + last.toShortString()
                            + ": " + corr + " correction(s), at " + end);
                }
            }
            int reaims = count(c, "firstHopReaims") - reaims0;
            c.note("warps aimed again from where the server had him: " + reaims);
            if (act == null) {
                c.check(reaims >= cycles, "the second warp was not aimed again (" + reaims + ")");
            }
            if (st != null) {
                SameTick.judge(c, st, "Settled second warps", SameTick.Expect.MET);
                st = null;
            }
        } catch (Exception e) {
            throw new AssertionError("tick gap restore: " + e, e);
        } finally {
            if (st != null) {
                SameTick st2 = st;
                c.onClient(mc -> {
                    st2.close();
                    return null;
                });
            }
            HxStray1125Cases.cleanup(c);
        }
    }

    private static void manaRefused(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the map's warps are cheat-only");
            return;
        }
        try (AutoCloseable gap = Mod.with("livemap.LiveMapConfig", "EtherwarpTickGap", 8)) {
            HxStray1125Cases.area(c);
            HxStray1125Cases.standAt(c, XA, Y, ZA);
            BlockPos b1 = HxStray1125Cases.floor(XA + 8, ZA);
            BlockPos b2 = HxStray1125Cases.floor(XA + 16, ZA);
            BlockPos b3 = HxStray1125Cases.floor(XA + 24, ZA);
            int warps0 = HxStray1125Cases.warps(c);
            int corr0 = count(c, "serverCorrections");
            // No maximum known from an earlier case: the mod would count what a second gives back, and here the test says when.
            c.onClient(mc -> Mod.staticCall(STATS, "resetManaReading"));
            c.hx().call("dungeon.manaRefuse", "nth", 2);
            c.onClient(mc -> {
                HxStray1125Cases.run(mc, HxStray1125Cases.nodes(mc.player.position(), b1, b2, b3));
                Mod.setField(CE, "goalTo", b3);   // a goal to plan again, as a map trip has
                return null;
            });
            c.ctx().waitTicks(60);
            boolean sawShort = c.onClient(mc -> (Boolean) Mod.staticCall(STATS, "manaTooLowForAotv", mc.player.getMainHandItem()));
            int early = HxStray1125Cases.warps(c) - warps0;
            c.onClient(mc -> {
                Mod.setField(STATS, "manaShort", false);
                Mod.setField(STATS, "manaSeen", -1L);
                return null;
            });
            c.ctx().waitTicks(60);
            Vec3 end = c.onClient(mc -> mc.player.position());
            int corr = count(c, "serverCorrections") - corr0;
            c.note(String.format(Locale.ROOT, "mana short seen %b; server warps before mana returned %d, in all %d; %d "
                    + "correction(s); ended %.2f,%.2f,%.2f (goal %s)", sawShort, early, HxStray1125Cases.warps(c) - warps0,
                    corr, end.x, end.y, end.z, b3.toShortString()));
            c.check(sawShort && early == 1, "want warp 1 cast, warp 2 refused for mana: short " + sawShort + ", " + early);
            c.check(corr == 0, "a warp planned from the refused landing was sent: " + corr + " correction(s)");
            c.check(on(end, b3), "did not arrive on " + b3.toShortString() + " once mana was back: " + end);
        } catch (Exception e) {
            throw new AssertionError("tick gap restore: " + e, e);
        } finally {
            c.hx().call("dungeon.manaRefuse", "nth", 0);
            c.onClient(mc -> {
                Mod.setField(STATS, "manaShort", false);
                return null;
            });
            HxStray1125Cases.cleanup(c);
        }
    }

    /** {@code casts} Wither Impacts before the path starts (of two, the first answered by then); 0 = one plain Instant Transmission. */
    private static void impactStart(Session c, int casts) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the map's warps are cheat-only");
            return;
        }
        try {
            HxStray1125Cases.area(c);
            c.hx().give(3, casts == 0 ? AOTE : HYPE);
            // A block in the air to the side: the path's look misses it once the dash has moved him.
            BlockPos block = BlockPos.containing(casts == 1 ? XA : XA + 8, Y + 2, ZA + 14);
            c.server().command("setblock " + block.getX() + " " + block.getY() + " " + block.getZ() + " smooth_stone");
            c.onClient(mc -> {
                Latency.install(200);
                return null;
            });
            HxStray1125Cases.standAt(c, XA, Y, ZA);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(3);
                return null;
            });
            c.ctx().waitTicks(20);
            int corr0 = count(c, "serverCorrections");
            int foreign0 = count(c, "foreignLandings");
            if (casts == 2) {
                double x0 = c.onClient(mc -> mc.player.getX());
                use(c);
                c.ctx().waitTicks(3);
                use(c);
                for (int i = 0; i < 20 && c.onClient(mc -> mc.player.getX()) - x0 < 1; i++) {
                    c.ctx().waitTicks(1);
                }
            }
            boolean started = c.onClient(mc -> {
                if (casts < 2) {
                    mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                }
                boolean direct = (Boolean) Mod.staticCall(CE, "etherDirectFast", block, (Runnable) () -> { });
                Mod.staticCall(CE, "setExternalOwner", true);   // a path nobody owns is dropped while the Interactive Map is off
                return direct;
            });
            c.ctx().waitTicks(80);
            Vec3 end = c.onClient(mc -> mc.player.position());
            int sends = c.onClient(mc -> ((List<?>) Mod.staticCall(CE, "hopSendTicks")).size());   // the list restarts with each path
            int corr = count(c, "serverCorrections") - corr0;
            int foreign = count(c, "foreignLandings") - foreign0;
            c.note(String.format(Locale.ROOT, "direct path started %b; %d warp use(s); %d correction(s), %d teleport(s) read as "
                    + "another's; ended %.2f,%.2f,%.2f", started, sends, corr, foreign, end.x, end.y, end.z));
            c.check(started && sends >= 1, "the one-warp path never sent its warp");
            c.check(corr == 0 && foreign >= 1, "an earlier use's teleport was taken for the path's warp: " + corr
                    + " correction(s), " + foreign + " read as another's");
            c.check(on(end, block), "planned again after the earlier teleport, the path did not arrive: " + end);
        } finally {
            c.onClient(mc -> {
                Latency.remove();
                return null;
            });
            c.hx().give(3, "minecraft:air");
            HxStray1125Cases.cleanup(c);
        }
    }
}
