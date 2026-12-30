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
 * 62-argrim-1230-plainhop* (mod manaspend-1230): the warp that opens a path goes as a plain teleport, a quarter of the mana.
 * <ul>
 *   <li>plainhop: five saved hops at 150 ms from a node a server teleport puts him on with no sneak down: the first goes without
 *       sneak in the tick that answers it, the four behind it as etherwarps, one a tick, the sneak never let go again.</li>
 *   <li>plainhop-low / -full: a route's warp onto a block, a crypt node there, then a path begun with the sneak still held. With
 *       900 mana it is let go for one tick and the path's first hop goes plain; with 5,000 all stay etherwarps.</li>
 *   <li>plainhop-same-*: his use, menu click, scroll, or that teleport's accept in the plain hop's own server tick.</li>
 * </ul>
 */
final class ArPlainHop1230Cases {

    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String STATS = "playerstats.PlayerStatsFeature";
    private static final Pattern SENT = Pattern.compile("use sent \\(#3 PATH hop (\\d+)\\) at tick (\\d+)");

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

    /** The server puts him on the path's first node, a block six up, with no sneak down. False when the route did not start. */
    private static boolean open(Session c) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.tpRel(ctx, 8.5, 12.5, 0f, 0f);
        ctx.waitTicks(30);
        Vec3 on = ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current");
            return (Vec3) ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords", "toReal", new Class<?>[]{
                    frame.getClass(), double.class, double.class, double.class}, new Object[]{frame, SPOTS[1][0] + 0.5,
                    (double) SPOTS[1][1], SPOTS[1][2] + 0.5});
        });
        c.hx().call("dungeon.tp", "x", on.x, "y", on.y, "z", on.z, "yaw", 0f, "pitch", 20f);
        boolean ran = false;
        for (int i = 0; i < 40 && !ran; i++) {
            ctx.waitTicks(1);
            ran = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
        }
        return ran;
    }

    /** Five hops, the first down from a block; {@code act}: his own in that hop's tick. */
    private static void chain(Session c, SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        Consumer<Packet<?>> before = PacketTrace.tap;
        SameTick st = null;
        try {
            JsonObject src = path(1, SPOTS.length - 1);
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
            boolean landed = false;
            for (int round = 0; round < (act == null ? 1 : 6) && (st == null || st.both() == 0); round++) {
                landed = open(c) && waitAt(ctx, SPOTS[SPOTS.length - 1], 200);
            }
            ctx.waitTicks(20);
            List<int[]> uses = uses();
            int plain = GrimAutoRoutesTests.delta(stats, "transmissions");
            int ether = GrimAutoRoutesTests.delta(stats, "etherwarps");
            int hops = count(ctx, "plainHops") - plain0;
            int broken = count(ctx, "zeroPingBroken") - broken0;
            String line = (act == null ? "alone" : act.name()) + ": uses" + show(uses) + "; plain hops " + hops + ", server "
                    + plain + " transmission(s), " + ether + " etherwarp(s), broken " + broken + ", landed " + landed;
            System.out.println("[62-argrim-1230-plainhop] " + line);
            c.note(line);
            check(hops > 0 && plain > 0, "no hop went without sneak: " + line);
            if (act == null) {
                check(uses.size() == SPOTS.length - 2 && plain == 1 && hops == 1 && ether == uses.size() - 1, "not one plain "
                        + "teleport and an etherwarp for every other hop: " + line);
                for (int i = 0; i < uses.size(); i++) {
                    check(uses.get(i)[1] == (i == 0 ? 0 : 1), "the sneak was let go between two chained warps: " + line);
                    check(uses.get(i)[0] == uses.get(0)[0] + i, "a hop did not go on its tick: " + line);
                }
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

    /** A path begun with the route's sneak held from a warp some ticks ago, {@code mana} on the bar. */
    private static void first(Session c, long mana) {
        ClientGameTestContext ctx = c.ctx();
        try {
            JsonObject up = node("ETHERWARP", SPOTS[0]);
            up.addProperty("yaw", GrimAutoRoutesTests.relYawTo(SPOTS[0][0], SPOTS[0][2], SPOTS[1][0], SPOTS[1][2]));
            up.addProperty("pitch", (float) pitch(SPOTS[0], SPOTS[1]));
            up.addProperty("landing", feet(SPOTS[1], 0.05));
            up.addProperty("start", true);
            List<JsonObject> nodes = new ArrayList<>(List.of(up));
            nodes.add(node("CRYPT", SPOTS[1]));
            nodes.add(path(1, 3));
            nodes.add(node("PATH", SPOTS[3]));
            stage(c, nodes);
            c.hx().give(1, "minecraft:iron_sword[custom_data={id:\"HYPERION\",ability_scroll:[\"IMPLOSION_SCROLL\",\"WITHER_SHIELD_SCROLL\",\"SHADOW_WARP_SCROLL\"]},unbreakable={}]");
            ctx.waitTicks(20);
            stop(ctx);
            JsonObject stats = GrimAutoRoutesTests.stats();
            long mark = LogTap.mark();
            GrimAutoRoutesTests.warpOnto(ctx, 6.5, 10.5, 6, 6, () -> Mod.setField(STATS, "manaSeen", mana));
            boolean landed = waitAt(ctx, SPOTS[3], 200);
            ctx.waitTicks(10);
            int plain = GrimAutoRoutesTests.delta(stats, "transmissions");
            int[] at = {-1, -1, -1};
            for (String l : LogTap.since(mark)) {
                Matcher m = SENT.matcher(l);
                if (m.find()) {
                    at[Integer.parseInt(m.group(1))] = Integer.parseInt(m.group(2));
                }
            }
            boolean low = mana < 1_000L;
            String line = String.format(Locale.ROOT, "%d mana: first hop on route tick %d, the next on %d, %d transmission(s), "
                    + "landed %s", mana, at[1], at[2], plain, landed);
            System.out.println("[62-argrim-1230-plainhop] " + line);
            c.note(line);
            check(landed && at[1] >= 0 && at[2] >= 0, "the path was not flown: " + line);
            check(plain == (low ? 1 : 0), "want " + (low ? "a plain teleport: " : "etherwarps: ") + line);
            check(at[2] - at[1] == 1, "the hop behind it did not go on its tick: " + line);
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
