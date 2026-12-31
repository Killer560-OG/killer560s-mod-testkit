package dev.testkit.gametest;

import dev.testkit.compat.McKeys;
import dev.testkit.mixin.AccessorConnection;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.start;

/**
 * {@code 1230-boss-simterm-clicks}: a sim terminal still opens, once, when something in the client drops the click packet
 * (a stand-in cancels attack and interact on stands named "Inactive Terminal") or a sim body stands in the line.
 * {@code 1230-sim-clicks-server}: none of that acts on a server connection.
 */
final class SimBossClicks1230 {

    static final String NAME = "1230-boss-simterm-clicks";
    static final String SERVER = "1230-sim-clicks-server";
    private static final String PREFS = "com.killer560.hub.roomsim.SimMenuPrefs";
    private static final String GATE = "com.killer560.hub.bosssim.BossTermClicks";
    private static final String OPENED = "terminal S2 T3 opened";

    private SimBossClicks1230() {
    }

    /** The stand-in: what another mod's send cancel looks like to the server. */
    private static final class Cancel extends ChannelDuplexHandler {
        final Set<Integer> stands = new HashSet<>();
        volatile int dropped;

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            if (msg instanceof ServerboundInteractPacket i && stands.contains(i.entityId())
                    || msg instanceof ServerboundAttackPacket a && stands.contains(a.entityId())) {
                dropped++;
                promise.setSuccess();
                return;
            }
            super.write(ctx, msg, promise);
        }
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        try {
            set(ctx, 4);
            start(ctx, "S2", true);
            ctx.waitTicks(20);
            start(ctx, "S2", true);
            ctx.waitTicks(20);
            aim(ctx);
            // A jar without the stand-in has no gate to ask: the clicks below are what fails on it.
            try {
                expect(f, "gate is open in the sim", ctx.computeOnClient(SimBossClicks1230::gate), true);
            } catch (AssertionError e) {
                println(NAME, "no click stand-in in this jar");
            }
            expect(f, "crosshair on the terminal", ctx.computeOnClient(SimBossClicks1230::target).contains("armor_stand"), true);

            // Both ways arrive: one window per click, and the stand-in way never fires.
            long mark = LogTap.mark();
            click(ctx, f, "plain right", 1);
            click(ctx, f, "plain left", 0);
            held(ctx, f, "plain held right");
            expect(f, "packets that arrived were not taken a second way", count(mark, "never arrived"), 0);

            Cancel cancel = new Cancel();
            ctx.runOnClient(mc -> {
                for (Entity e : mc.level.entitiesForRendering()) {
                    if (e instanceof ArmorStand && e.getName().getString().contains("Inactive Terminal")) {
                        cancel.stands.add(e.getId());
                    }
                }
                channel(mc).pipeline().addBefore("packet_handler", "testkit-cancel", cancel);
            });
            try {
                click(ctx, f, "canceled right", 1);
                click(ctx, f, "canceled left", 0);
                held(ctx, f, "canceled held right");
                expect(f, "the stand-in really dropped clicks", cancel.dropped >= 3, true);
            } finally {
                ctx.runOnClient(mc -> channel(mc).pipeline().remove("testkit-cancel"));
            }

            // The report's own spots and looks at T3: nothing of the sim's but a terminal stand may be in that line.
            for (float[] s : new float[][]{{46.90f, 108.5f, 123.94f, 189.4f, 30.3f}, {48.69f, 109.0f, 123.27f, 140.4f, 44.4f}}) {
                SimBossTests.tp(ctx, s[0], s[1], s[2], s[3], s[4]);
                ctx.waitTicks(8);
                String seen = ctx.computeOnClient(SimBossClicks1230::target);
                String what = "report look " + s[3] + "/" + s[4] + " from " + s[0] + "," + s[2];
                println(NAME, what + " holds " + seen);
                boolean stand = seen.contains("Inactive Terminal") || seen.contains("CLICK HERE");
                expect(f, what + " is held by no other entity", stand || !seen.startsWith("entity."), true);
                if (stand) {
                    click(ctx, f, what, 1);
                }
            }

            body(ctx, f, "a sim teammate in the line", true);
            body(ctx, f, "a wither in the line", false);
            // Things that must never block in the first place.
            Vec3 mid = midpoint(ctx);
            for (String what : new String[]{
                    "armor_stand %s {Marker:1b,NoGravity:1b,CustomName:'\"tag\"',Tags:[\"byst\"]}",
                    "item_display %s {Tags:[\"byst\"]}", "arrow %s {NoGravity:1b,Tags:[\"byst\"]}"}) {
                SimBossTests.command(ctx, "summon minecraft:" + String.format(what, at(mid, 0)));
                ctx.waitTicks(8);
                String name = what.substring(0, what.indexOf(' '));
                expect(f, name + " in the line leaves the terminal targeted",
                        ctx.computeOnClient(SimBossClicks1230::target).contains("Terminal")
                                || ctx.computeOnClient(SimBossClicks1230::target).contains("CLICK HERE"), true);
                click(ctx, f, name + " right", 1);
                SimBossTests.command(ctx, "kill @e[tag=byst]");
                ctx.waitTicks(5);
            }
            // A body with no terminal behind it opens nothing.
            SimBossTests.tp(ctx, 46.90, 108.5, 123.94, 20f, 10f);
            ctx.waitTicks(8);
            SimBossTests.command(ctx, "summon minecraft:wither " + at(midpointAhead(ctx), -2) + " {NoAI:1b,Silent:1b,NoGravity:1b,Tags:[\"byst\"]}");
            ctx.waitTicks(10);
            long none = LogTap.mark();
            ctx.getInput().pressMouse(McKeys.mouse(1));
            ctx.waitTicks(20);
            expect(f, "a body with no terminal behind opens nothing", count(none, "terminal S2"), 0);
            SimBossTests.command(ctx, "kill @e[tag=byst]");
        } finally {
            set(ctx, 0);
        }
    }

    private static void set(ClientGameTestContext ctx, int mates) {
        ctx.runOnClient(mc -> {
            try {
                Object p = ModUnderTest.staticCall(PREFS, "load");
                p.getClass().getField("myClassTerms").setBoolean(p, false);
                p.getClass().getField("teammates").setInt(p, mates);
                ModUnderTest.call(p, "save", new Class<?>[]{}, new Object[]{});
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    /** On a server connection the sim flag changes nothing: the gate stays shut and one click is one packet. */
    static void server(ClientGameTestContext ctx) {
        Scenario.run(ctx, SERVER, (server, scenario) -> server.command(
                        "execute at @p run summon minecraft:armor_stand ^ ^ ^2 {NoGravity:1b,CustomName:'\"Inactive Terminal\"'}"),
                (server, scenario) -> {
                    ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "enter",
                            new Class<?>[]{String.class}, new Object[]{""}));
                    try {
                        if (ctx.computeOnClient(SimBossClicks1230::gate)) {
                            throw new AssertionError("the click stand-in is active on a server connection");
                        }
                        long mark = LogTap.mark();
                        ctx.getInput().pressMouse(McKeys.mouse(1));
                        ctx.waitTicks(20);
                        if (count(mark, "never arrived") != 0) {
                            throw new AssertionError("a click was taken from the client on a server connection");
                        }
                    } finally {
                        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "leave",
                                new Class<?>[]{}, new Object[]{}));
                    }
                });
    }

    private static boolean gate(Minecraft mc) {
        return (Boolean) ModUnderTest.staticCall(GATE, "active", new Class<?>[]{Minecraft.class}, new Object[]{mc});
    }

    private static Channel channel(Minecraft mc) {
        return ((AccessorConnection) mc.getConnection().getConnection()).testkit$channel();
    }

    private static void aim(ClientGameTestContext ctx) {
        SimBossTests.tp(ctx, 46.90, 108.5, 123.94, 200f, 18f);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "give",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "DUNGEONBREAKER"}));
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            for (int i = 0; i < 9; i++) {
                if (mc.player.getInventory().getItem(i).getHoverName().getString().contains("Dungeon Breaker")) {
                    mc.player.getInventory().setSelectedSlot(i);
                    return;
                }
            }
        });
        ctx.waitTicks(8);
    }

    private static void click(ClientGameTestContext ctx, List<String> f, String what, int button) {
        long mark = LogTap.mark();
        ctx.getInput().pressMouse(McKeys.mouse(button));
        ctx.waitTicks(30);
        expect(f, what + " opens once", count(mark, OPENED), 1);
        close(ctx);
    }

    private static void held(ClientGameTestContext ctx, List<String> f, String what) {
        long mark = LogTap.mark();
        ctx.getInput().holdMouse(McKeys.mouse(1));
        ctx.waitTicks(40);
        ctx.getInput().releaseMouse(McKeys.mouse(1));
        ctx.waitTicks(10);
        expect(f, what + " opens once", count(mark, OPENED), 1);
        close(ctx);
    }

    private static void close(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if (mc.player.containerMenu != mc.player.inventoryMenu) {
                mc.player.closeContainer();
            }
        });
        ctx.waitTicks(10);
    }

    private static void body(ClientGameTestContext ctx, List<String> f, String what, boolean teammate) {
        aim(ctx);
        Vec3 mid = midpoint(ctx);
        String who = null;
        if (teammate) {
            who = ctx.computeOnClient(mc -> (String) ((List<?>) ModUnderTest.staticCall(
                    "com.killer560.hub.roomsim.SimTeammates", "names")).get(0));
            String name = who;
            SimLeap1116.move(ctx, name, mid.x, mid.y - 1.0, mid.z, 0f);
        } else {
            SimBossTests.command(ctx, "summon minecraft:wither " + at(mid, -2) + " {NoAI:1b,Silent:1b,NoGravity:1b,Tags:[\"byst\"]}");
        }
        ctx.waitTicks(15);
        boolean blocks = ctx.computeOnClient(mc -> mc.hitResult instanceof EntityHitResult h
                && (teammate ? h.getEntity() instanceof Player : h.getEntity() instanceof WitherBoss));
        expect(f, what + " is what the crosshair holds", blocks, true);
        click(ctx, f, what + " right", 1);
        click(ctx, f, what + " left", 0);
        held(ctx, f, what + " held right");
        if (teammate) {
            String name = who;
            SimLeap1116.move(ctx, name, 39.5, 109.0, 123.5, 0f);
        } else {
            SimBossTests.command(ctx, "kill @e[tag=byst]");
        }
        // A killed wither stays in the crosshair for its 20-tick death.
        ctx.waitTicks(40);
    }

    /** Halfway between his eye and what he is looking at. */
    private static Vec3 midpoint(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc.player.getEyePosition().add(mc.hitResult.getLocation()).scale(0.5));
    }

    private static Vec3 midpointAhead(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc.player.getEyePosition().add(mc.player.getViewVector(1f).scale(1.4)));
    }

    private static String at(Vec3 v, double dy) {
        return String.format(Locale.ROOT, "%.3f %.3f %.3f", v.x, v.y + dy, v.z);
    }

    private static String target(Minecraft mc) {
        if (!(mc.hitResult instanceof EntityHitResult h)) {
            return String.valueOf(mc.hitResult.getType());
        }
        String s = h.getEntity().getType().getDescriptionId() + " " + h.getEntity().getName().getString();
        println(NAME, "crosshair: " + s);
        return s;
    }

    private static int count(long mark, String text) {
        int n = 0;
        for (String line : LogTap.since(mark)) {
            if (line.contains(text)) {
                n++;
            }
        }
        return n;
    }
}
