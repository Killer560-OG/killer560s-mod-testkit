package dev.testkit.gametest;

import com.google.gson.JsonArray;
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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 62-argrim-1230-plainhop* (mod manaspend-1230): Auto Routes' short path hops go as a plain teleport, a quarter of the mana.
 * <ul>
 *   <li>plainhop: six saved hops at 150 ms, every second one down from a block: one use a tick as before, the server
 *       makes those down as transmissions (not one whose next hop has no look for a fresh sneak), every landing as predicted.</li>
 *   <li>plainhop-low / -full: a one-hop pair chained behind a warp. With 900 mana it goes one tick later without sneak, with 5,000 in
 *       its own tick as an etherwarp.</li>
 *   <li>plainhop-same-*: his use, menu click, scroll, or a server teleport's accept in a plain hop's own server tick.</li>
 * </ul>
 */
final class ArPlainHop1230Cases {

    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String STATS = "playerstats.PlayerStatsFeature";
    private static final Pattern SENT = Pattern.compile("use sent \\((#1 ETHERWARP|#2 PATH hop 1)\\) at tick (\\d+)");

    private static final int F = GrimAutoRoutesTests.F;
    /** Where the path stands: block x, feet y, block z. From a block six up onto the floor four away goes without sneak. */
    private static final int[][] SPOTS = {{6, F, 6}, {16, F + 6, 6}, {20, F, 6}, {20, F + 6, 16}, {20, F, 20}, {10, F + 6, 20},
            {6, F, 20}};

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

    /** An Aspect of the Void without tuners (8 blocks), so the ten-block hops up stay etherwarps; {@code tuned}: the session's own. */
    private static void item(Session c, boolean tuned) {
        c.hx().give(0, "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1" + (tuned ? ",tuned_transmission:4" : "")
                + "},unbreakable={}]");
        c.ctx().waitTicks(5);
    }

    private static void stage(Session c, List<JsonObject> route) {
        ClientGameTestContext ctx = c.ctx();
        item(c, false);
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        Map<int[], String> up = new HashMap<>();
        for (int[] s : SPOTS) {
            if (s[1] > F) {
                up.put(new int[]{s[0], s[1] - 1, s[2]}, "minecraft:stone");
            }
        }
        GrimAutoRoutesTests.setBlocks(ctx, up);
        GrimAutoRoutesTests.writeRoute(ctx, route);
    }

    private static double pitch(int[] a, int[] b) {
        return Math.toDegrees(Math.atan2(a[1] + 1.32 - (b[1] - 0.5), Math.hypot(b[0] - a[0], b[2] - a[2])));
    }

    private static JsonObject node(String type, int[] at) {
        JsonObject o = GrimAutoRoutesTests.node(type, at[0], at[2], 0f, 0f);
        o.addProperty("y", (double) at[1]);
        return o;
    }

    /** A PATH node at spot {@code from} with one saved hop to each spot up to {@code to}. */
    private static JsonObject path(int from, int to) {
        JsonObject o = node("PATH", SPOTS[from]);
        o.addProperty("planFrom", feet(SPOTS[from], 0));
        o.addProperty("planTo", feet(SPOTS[to], 0));
        o.addProperty("planBreakers", 0);
        JsonArray hops = new JsonArray();
        for (int i = from; i < to; i++) {
            int[] a = SPOTS[i];
            int[] b = SPOTS[i + 1];
            hops.add(feet(a, i == from ? 0 : 0.05) + String.format(Locale.US, " %.6f %.6f %d %d %d ",
                    GrimAutoRoutesTests.relYawTo(a[0], a[2], b[0], b[2]), pitch(a, b), b[0], b[1] - 1, b[2]) + feet(b, 0.05));
        }
        o.add("hops", hops);
        return o;
    }

    private static String feet(int[] s, double up) {
        return String.format(Locale.US, "%.6f %.6f %.6f", s[0] + 0.5, s[1] + up, s[2] + 0.5);
    }

    private static boolean waitAt(ClientGameTestContext ctx, int[] s, int ticks) {
        for (int i = 0; i < ticks; i++) {
            Vec3 p = GrimAutoRoutesTests.relPos(ctx);
            if (Math.abs(p.x - s[0] - 0.5) < 0.3 && Math.abs(p.y - s[1]) < 0.2 && Math.abs(p.z - s[2] - 0.5) < 0.3) {
                return true;
            }
            ctx.waitTicks(1);
        }
        return false;
    }

    /** Six hops, every second one down from a block; {@code act}: his own in the plain hops' ticks. */
    private static void chain(Session c, SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        Consumer<Packet<?>> before = PacketTrace.tap;
        SameTick st = null;
        try {
            JsonObject src = path(act == SameTick.Act.TP ? 1 : 0, SPOTS.length - 1);
            src.addProperty("start", true);
            stage(c, List.of(src, node("PATH", SPOTS[SPOTS.length - 1])));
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
            synchronized (USES) {
                USES.clear();
            }
            tick = 0;
            shift = false;
            if (act != SameTick.Act.TP) {
                GrimAutoRoutesTests.warpOnto(ctx, 6.5, 10.5, 6, 6);
            }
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
            boolean landed = act != SameTick.Act.TP && waitAt(ctx, SPOTS[SPOTS.length - 1], 400);
            for (int round = 0; round < 4 && act == SameTick.Act.TP && st.both() == 0; round++) {
                // Put on the start node with no sneak: its first hop goes in the tick that answers this teleport.
                GrimAutoRoutesTests.tpRel(ctx, 8.5, 12.5, 0f, 0f);
                ctx.waitTicks(30);
                Vec3 on = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current");
                    return (Vec3) ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords", "toReal", new Class<?>[]{
                            frame.getClass(), double.class, double.class, double.class}, new Object[]{frame, SPOTS[1][0] + 0.5,
                            (double) SPOTS[1][1], SPOTS[1][2] + 0.5});
                });
                c.hx().call("dungeon.tp", "x", on.x, "y", on.y, "z", on.z, "yaw", 0f, "pitch", 20f);
                landed = waitAt(ctx, SPOTS[SPOTS.length - 1], 200);
            }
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
                check(route.size() == SPOTS.length - 1 && plain + ether == route.size() && plain == hops && plain >= 2, "not one use and one landing a hop: " + line);
                int slow = 0;
                for (int i = 1; i < route.size(); i++) {
                    slow += route.get(i)[0] - route.get(i - 1)[0] == 1 ? 0 : 1;
                }
                check(slow == 0, slow + " gap(s) longer than a tick: " + line);
                check(broken == 0, "a landing was not as predicted: " + line);
            }
            if (act != SameTick.Act.USE) {   // his use with the item in hand is a warp of his own
                check(landed, "the route did not reach its end: " + line);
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
            item(c, true);
        }
    }

    /** A one-hop pair down from a block, chained behind the warp onto that block (so the sneak is heard), {@code mana} on the bar. */
    private static void first(Session c, long mana) {
        ClientGameTestContext ctx = c.ctx();
        try {
            JsonObject up = node("ETHERWARP", SPOTS[0]);
            up.addProperty("yaw", GrimAutoRoutesTests.relYawTo(SPOTS[0][0], SPOTS[0][2], SPOTS[1][0], SPOTS[1][2]));
            up.addProperty("pitch", (float) pitch(SPOTS[0], SPOTS[1]));
            up.addProperty("landing", feet(SPOTS[1], 0.05));
            up.addProperty("start", true);
            stage(c, List.of(up, path(1, 2), node("PATH", SPOTS[2])));
            ctx.waitTicks(20);
            stop(ctx);
            JsonObject stats = GrimAutoRoutesTests.stats();
            long mark = LogTap.mark();
            GrimAutoRoutesTests.warpOnto(ctx, 6.5, 10.5, 6, 6, () -> Mod.setField(STATS, "manaSeen", mana));
            boolean landed = waitAt(ctx, SPOTS[2], 100);
            ctx.waitTicks(10);
            int plain = GrimAutoRoutesTests.delta(stats, "transmissions");
            int[] at = {-1, -1};
            for (String l : LogTap.since(mark)) {
                Matcher m = SENT.matcher(l);
                if (m.find()) {
                    at[m.group(1).startsWith("#1") ? 0 : 1] = Integer.parseInt(m.group(2));
                }
            }
            boolean low = mana < 1_000L;
            String line = String.format(Locale.ROOT, "%d mana: warp on route tick %d, the hop behind it on %d, %d transmission(s), "
                    + "landed %s", mana, at[0], at[1], plain, landed);
            System.out.println("[62-argrim-1230-plainhop] " + line);
            c.note(line);
            check(landed && at[0] >= 0 && at[1] >= 0, "the hop did not land: " + line);
            check(plain == (low ? 1 : 0), "want " + (low ? "a plain teleport: " : "an etherwarp: ") + line);
            check(at[1] - at[0] == (low ? 2 : 1), "the hop did not go on its tick: " + line);
            check(c.scenario().flags().isEmpty(), "GrimAC flagged: " + c.scenario().flags());
        } finally {
            stop(ctx);
            ctx.runOnClient(mc -> {
                Mod.setField(STATS, "manaSeen", -1L);
                mc.player.getInventory().setSelectedSlot(3);
            });
            item(c, true);
        }
    }
}
