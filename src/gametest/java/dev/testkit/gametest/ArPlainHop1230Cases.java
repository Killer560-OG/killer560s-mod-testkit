package dev.testkit.gametest;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 62-argrim-1230-plainhop* (mod manaspend-1230): Auto Routes' short path hops go as a plain teleport, a quarter of the mana.
 * <ul>
 *   <li>plainhop: six saved hops of six blocks at 150 ms, one use a tick as before, the server makes some of them as
 *       transmissions, every landing as predicted.</li>
 *   <li>plainhop-low / -full: a one-hop pair begun with the sneak held. With 900 mana it goes one tick later without sneak,
 *       with 5,000 in its own tick as an etherwarp.</li>
 *   <li>plainhop-same-*: his use, menu click, scroll, or a server teleport's accept in a plain hop's own server tick.</li>
 * </ul>
 */
final class ArPlainHop1230Cases {

    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String STATS = "playerstats.PlayerStatsFeature";
    private static final Pattern SENT = Pattern.compile("use sent \\(#1 PATH hop 1\\) at tick (\\d+)");

    /** Every use: {client tick, 1 sent sneaking / 0 not}. */
    private static final List<int[]> USES = new ArrayList<>();
    private static volatile int tick;
    private static volatile boolean shift;

    private ArPlainHop1230Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("62-argrim-1230-plainhop", c -> chain(c, null));
        s.test("62-argrim-1230-plainhop-low", c -> first(c, 900L));
        s.test("62-argrim-1230-plainhop-full", c -> first(c, 5_000L));
        s.test("62-argrim-1230-plainhop-same-use", c -> chain(c, SameTick.Act.USE));
        s.test("62-argrim-1230-plainhop-same-openclick", c -> chain(c, SameTick.Act.OPEN_CLICK));
        s.test("62-argrim-1230-plainhop-same-swap", c -> chain(c, SameTick.Act.SWAP));
        s.test("62-argrim-1230-plainhop-same-tp", c -> chain(c, SameTick.Act.TP));
    }

    private static void onSent(Packet<?> p) {
        if (p instanceof ServerboundClientTickEndPacket) {
            tick++;
        } else if (p instanceof ServerboundPlayerInputPacket in) {
            shift = in.input().shift();
        } else if (p instanceof ServerboundUseItemPacket) {
            synchronized (USES) {
                USES.add(new int[]{tick, shift ? 1 : 0});
            }
        }
    }

    private static List<int[]> uses() {
        synchronized (USES) {
            return new ArrayList<>(USES);
        }
    }

    private static String show(List<int[]> uses) {
        StringBuilder b = new StringBuilder();
        for (int[] u : uses) {
            b.append(' ').append(u[0]).append(u[1] == 1 ? "s" : "p");
        }
        return b.toString();
    }

    private static int count(ClientGameTestContext ctx, String getter) {
        return ctx.computeOnClient(mc -> {
            try {
                return ((Number) ModUnderTest.staticCall(EXECUTOR, getter)).intValue();
            } catch (RuntimeException | Error e) {
                return 0;   // a jar from before the counter
            }
        });
    }

    private static void check(boolean ok, String what) {
        GrimAutoRoutesTests.check(ok, what);
    }

    private static void stop(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"}));
    }

    /** Two pairs of six hops, the second starting where the first ends; {@code act}: his own in the plain hops' ticks. */
    private static void chain(Session c, SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        int[][] pts = ArChainMeasure.CHAIN;
        int[] end = ArChainMeasure.END;
        Consumer<Packet<?>> before = PacketTrace.tap;
        SameTick st = null;
        try {
            GrimAutoRoutesTests.resetRoutes(ctx);
            GrimAutoRoutesTests.arena(ctx, false);
            GrimAutoRoutesTests.writeRoute(ctx, List.of(GrimAutoRoutesTests.pathSource(pts, 0, pts[6], 6, true),
                    GrimAutoRoutesTests.node("PATH", pts[6][0], pts[6][1], 0f, 0f),
                    GrimAutoRoutesTests.pathSource(pts, 6, end, 6, false),
                    GrimAutoRoutesTests.node("PATH", end[0], end[1], 0f, 0f)));
            ctx.runOnClient(mc -> Latency.install(150));
            ctx.waitTicks(40);
            stop(ctx);
            JsonObject stats = GrimAutoRoutesTests.stats();
            int plain0 = count(ctx, "plainHops");
            int broken0 = count(ctx, "zeroPingBroken");
            PacketTrace.tap = p -> {
                if (before != null) {
                    before.accept(p);
                }
                onSent(p);
            };
            GrimAutoRoutesTests.warpOnto(ctx, 6.5, 10.5, 6, 6, () -> {
                synchronized (USES) {
                    USES.clear();
                }
                tick = 0;
                shift = true;
            });
            if (act != null) {
                st = ctx.computeOnClient(mc -> {
                    SameTick s = SameTick.start(act, 1, p -> p instanceof ServerboundUseItemPacket && !shift, 0, 4);
                    if (act == SameTick.Act.USE) {
                        s.behindFeature().allow(4);
                    } else if (act == SameTick.Act.OPEN_CLICK) {
                        s.behindFeature().allow(3);
                    }
                    return s;
                });
            }
            if (act == SameTick.Act.TP) {
                for (int i = 0; i < 100 && uses().size() < 4; i++) {
                    ctx.waitTicks(1);
                }
                Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
                c.hx().call("dungeon.tp", "x", at.x, "y", at.y, "z", at.z, "yaw", 0f, "pitch", 20f);
            }
            Vec3 landed = GrimAutoRoutesTests.waitLanded(ctx, end[0], end[1], 400);
            ctx.waitTicks(20);
            List<int[]> uses = uses();
            List<int[]> route = uses.subList(Math.min(1, uses.size()), uses.size());
            int plain = GrimAutoRoutesTests.delta(stats, "transmissions");
            int ether = GrimAutoRoutesTests.delta(stats, "etherwarps") - 1;   // less his hand's, onto the start
            int hops = count(ctx, "plainHops") - plain0;
            int broken = count(ctx, "zeroPingBroken") - broken0;
            String line = (act == null ? "alone" : act.name()) + ": uses" + show(uses) + "; plain hops " + hops + ", server "
                    + plain + " transmission(s), " + ether + " etherwarp(s), broken " + broken + ", landed " + landed;
            System.out.println("[62-argrim-1230-plainhop] " + line);
            c.note(line);
            check(hops > 0 && plain > 0, "no hop went without sneak: " + line);
            if (act == null) {
                check(route.size() == pts.length && plain + ether == pts.length && plain == hops, "not one use and one landing a hop: " + line);
                int slow = 0;
                for (int i = 1; i < route.size(); i++) {
                    slow += route.get(i)[0] - route.get(i - 1)[0] == 1 ? 0 : 1;
                }
                // The first pair's last hop may wait for its landing.
                check(slow <= 1, slow + " gap(s) longer than a tick: " + line);
                check(broken == 0, "a landing was not as predicted: " + line);
            }
            if (act != SameTick.Act.USE) {   // his use with the item in hand is a warp of his own
                check(landed != null, "the route did not reach its end: " + line);
            }
            if (st != null) {
                SameTick.judge(c, st, "Plain path hop", act == SameTick.Act.SWAP ? SameTick.Expect.ACTED : SameTick.Expect.SHARE);
                check(act != SameTick.Act.SWAP || st.playerAfterFeature() == 0, "his slot went out behind a hop in its tick: " + st.report());
                st = null;
            }
            check(c.scenario().flags().isEmpty(), "GrimAC flagged: " + c.scenario().flags());
        } finally {
            SameTick open = st;
            if (open != null) {
                ctx.runOnClient(mc -> open.close());
            }
            PacketTrace.tap = before;
            stop(ctx);
            ctx.runOnClient(mc -> {
                Latency.remove();
                dev.testkit.compat.McCompat.setScreen(mc, null);
                mc.player.getInventory().setSelectedSlot(3);
            });
            ctx.waitTicks(5);
        }
    }

    /** A one-hop pair fired by a landing with the sneak held, {@code mana} on the bar. */
    private static void first(Session c, long mana) {
        ClientGameTestContext ctx = c.ctx();
        int[][] pts = ArChainMeasure.CHAIN;
        int[] to = pts[1];
        try {
            GrimAutoRoutesTests.resetRoutes(ctx);
            GrimAutoRoutesTests.arena(ctx, false);
            GrimAutoRoutesTests.writeRoute(ctx, List.of(GrimAutoRoutesTests.pathSource(pts, 0, to, 1, true),
                    GrimAutoRoutesTests.node("PATH", to[0], to[1], 0f, 0f)));
            ctx.waitTicks(20);
            stop(ctx);
            JsonObject stats = GrimAutoRoutesTests.stats();
            long mark = LogTap.mark();
            GrimAutoRoutesTests.warpOnto(ctx, 6.5, 10.5, 6, 6, () -> Mod.setField(STATS, "manaSeen", mana));
            Vec3 landed = GrimAutoRoutesTests.waitLanded(ctx, to[0], to[1], 100);
            ctx.waitTicks(10);
            int plain = GrimAutoRoutesTests.delta(stats, "transmissions");
            int at = -1;
            for (String l : LogTap.since(mark)) {
                Matcher m = SENT.matcher(l);
                if (at < 0 && m.find()) {
                    at = Integer.parseInt(m.group(1));
                }
            }
            boolean low = mana < 1_000L;
            String line = String.format(Locale.ROOT, "%d mana: hop sent on route tick %d, %d transmission(s), landed %s", mana, at,
                    plain, landed);
            System.out.println("[62-argrim-1230-plainhop] " + line);
            c.note(line);
            check(landed != null && at >= 0, "the hop did not land: " + line);
            check(plain == (low ? 1 : 0), "want " + (low ? "a plain teleport: " : "an etherwarp: ") + line);
            check(at <= (low ? 2 : 1), "the hop waited longer than its tick: " + line);
            check(c.scenario().flags().isEmpty(), "GrimAC flagged: " + c.scenario().flags());
        } finally {
            stop(ctx);
            ctx.runOnClient(mc -> {
                Mod.setField(STATS, "manaSeen", -1L);
                mc.player.getInventory().setSelectedSlot(3);
            });
            ctx.waitTicks(5);
        }
    }
}
