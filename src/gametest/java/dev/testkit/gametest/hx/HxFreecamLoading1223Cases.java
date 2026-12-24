package dev.testkit.gametest.hx;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 1223-hx-freecam-loading: Freecam left on through a world change (killer560 2026-12-13: "why is my screen stuck on the
 * loading terrain?"). Vanilla's loading screen waits for the chunk section at the CAMERA; Freecam's camera stayed at its
 * place in the old world, where the new one has no chunk, so each of his three warps sat out vanilla's 30 s timeout.
 * Here: from far out in the overworld into the Nether, first with Freecam off, then with it on (Start At Player off, the
 * harder setting). With it on the loading screen must go as fast, and the camera must then fly from his eyes in the new
 * world. Fails on origin b4511b22f8.
 */
final class HxFreecamLoading1223Cases {

    private static final String CFG = "freecam.FreecamConfig", FEATURE = "freecam.FreecamFeature";
    /** Far out in the overworld: no chunk is loaded at these coordinates while he stands at 0, 0 in the Nether. */
    private static final double FAR = 3000.5;
    /** Vanilla gives up after 30 s; a trip that waits for his own chunks takes about one. */
    private static final long LIMIT_MS = 15_000, STUCK_MS = 40_000;

    private HxFreecamLoading1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-freecam-loading", HxFreecamLoading1223Cases::loading);
        s.test("1223-hx-missing-chunk-loading", HxFreecamLoading1223Cases::missingChunk);
    }

    private static void loading(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("Freecam is cheat build only");
            return;
        }
        Vec3 home = c.onClient(mc -> mc.player.position());
        Vec3 nether = new Vec3(0.5, 101, 0.5), far = new Vec3(FAR, 101, FAR);
        pads(c, home);
        try (Settings set = new Settings(c)) {
            set.with(CFG, "Enabled", false).with(CFG, "StartAtPlayer", false);
            go(c, "the_nether", nether); // every long way is a world change, never a far teleport inside one world
            go(c, "overworld", far);
            long off = go(c, "the_nether", nether);
            go(c, "overworld", far);
            set.with(CFG, "Enabled", true);
            c.waitUntil("Freecam flies", mc -> (Boolean) Mod.staticCall(FEATURE, "isActive"), 40);
            c.ctx().waitTicks(5);
            Vec3 left = camera(c);
            long on = go(c, "the_nether", nether);
            c.ctx().waitTicks(5);
            boolean active = c.onClient(mc -> (Boolean) Mod.staticCall(FEATURE, "isActive"));
            Vec3 now = camera(c);
            Vec3 eye = c.onClient(mc -> mc.player.getEyePosition());
            c.note(String.format(Locale.ROOT, "loading screen: %d ms with Freecam off, %d ms with it on; camera %s before, %s after, his eyes %s, active after %b",
                    off, on, left, now, eye, active));
            c.check(left.distanceTo(far) < 4, "Freecam's camera was not at him in the overworld: " + left);
            c.check(off < LIMIT_MS, "the trip took " + off + " ms with Freecam off: the case proves nothing");
            c.check(on < LIMIT_MS, "with Freecam on the loading screen stayed " + on + " ms (" + off + " ms with it off)");
            c.check(active, "Freecam was not flying again in the new world");
            c.check(now.distanceTo(eye) < 1, "Freecam's camera is at " + now + " in the new world, his eyes are at " + eye);
        } finally {
            go(c, "overworld", home);
        }
    }

    /**
     * A floor with air above in both worlds, in chunks that stay loaded, and his home chunks kept too: a server that loads
     * them again on the way back holds its packets for seconds, and GrimAC answers with TimerLimit. Waits until all of it is
     * there; making the far chunks takes a busy server 7 s.
     */
    private static void pads(Session c, Vec3 home) {
        for (String spot : new String[]{"the_nether -16 -16 15 15 -3 100 -3 3 100 3",
                "overworld 2984 2984 3015 3015 2997 100 2997 3003 100 3003"}) {
            String[] p = spot.split(" ", 6);
            String[] f = p[5].split(" ");
            String in = "execute in minecraft:" + p[0] + " run ";
            c.server().command(in + "forceload add " + String.join(" ", p[1], p[2], p[3], p[4]));
            c.server().command(in + "fill " + p[5] + " minecraft:stone");
            c.server().command(in + "fill " + f[0] + " 101 " + f[2] + " " + f[3] + " 104 " + f[5] + " minecraft:air");
        }
        int x = (int) Math.floor(home.x), z = (int) Math.floor(home.z);
        c.server().command("execute in minecraft:overworld run forceload add " + (x - 32) + " " + (z - 32) + " " + (x + 32) + " " + (z + 32));
        c.server().sync(120, () -> c.ctx().waitTicks(1));
    }

    /**
     * The first stuck join of that night, the one he asked about: Hypixel sent 224 of 225 chunks, the missing one next to
     * his own, and vanilla held the loading screen for its full 30 s. Here he arrives in chunk 0, 0 of the Nether and the
     * chunk at -1, 0 is dropped on its way in; once in, he walks away from the gap with GrimAC silent. Fails on origin
     * b4511b22f8.
     */
    private static void missingChunk(Session c) {
        Vec3 home = c.onClient(mc -> mc.player.position());
        pads(c, home);
        int[] dropped = {0};
        try {
            c.ctx().runOnClient(mc -> pipeline(mc).addBefore("packet_handler", "k560-drop", new ChannelInboundHandlerAdapter() {
                @Override
                public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
                    if (msg instanceof ClientboundLevelChunkWithLightPacket p && (Integer) Mod.field((Object) p, "x") == -1 && (Integer) Mod.field((Object) p, "z") == 0) {
                        dropped[0]++;
                    } else {
                        super.channelRead(ctx, msg);
                    }
                }
            }));
            long ms = go(c, "the_nether", new Vec3(0.5, 101, 0.5));
            boolean gap = c.onClient(mc -> mc.level.getChunkSource().hasChunk(0, 0) && !mc.level.getChunkSource().hasChunk(-1, 0));
            c.note("loading screen: " + ms + " ms with the chunk next to his dropped " + dropped[0] + " time(s), missing on arrival " + gap);
            c.check(dropped[0] > 0 && gap, "no chunk was missing next to his (dropped " + dropped[0] + "): the case proves nothing");
            c.check(ms < LIMIT_MS, "with one chunk next to his missing the loading screen stayed " + ms + " ms");
            c.ctx().runOnClient(mc -> mc.player.setYRot(-90)); // to +x: the gap is behind him
            c.ctx().waitTicks(2);
            double from = c.onClient(mc -> mc.player.getX());
            c.ctx().getInput().holdKeyFor(o -> o.keyUp, 10);
            c.ctx().waitTicks(10);
            double walked = c.onClient(mc -> mc.player.getX()) - from;
            c.note(String.format(Locale.ROOT, "he then walked %.2f blocks beside the gap", walked));
            c.check(walked > 1 && walked < 3, "he could not walk in the new world: " + walked + " blocks");
        } finally {
            c.ctx().runOnClient(mc -> pipeline(mc).remove("k560-drop"));
            go(c, "overworld", home);
        }
    }

    private static ChannelPipeline pipeline(Minecraft mc) {
        return ((io.netty.channel.Channel) Mod.field((Object) mc.getConnection().getConnection(), "channel")).pipeline();
    }

    private static Vec3 camera(Session c) {
        return c.onClient(mc -> mc.gameRenderer.mainCamera().position());
    }

    /** Sends him to {@code to} in a world. Returns how long its loading screen stayed, in ms (it is waited for 40 s at most). */
    private static long go(Session c, String world, Vec3 to) {
        String tp = String.format(Locale.ROOT, "execute in minecraft:%s run tp %s %.2f %.2f %.2f", world, self(c), to.x, to.y, to.z);
        c.server().command(tp);
        c.waitUntil("in the world " + world, mc -> mc.level != null && mc.player != null
                && mc.level.dimension().toString().contains(world), 600);
        long start = System.nanoTime();
        long ms = 0;
        while (ms < STUCK_MS && c.onClient(mc -> McCompat.screen(mc) instanceof LevelLoadingScreen)) {
            c.ctx().waitTicks(1);
            ms = (System.nanoTime() - start) / 1_000_000;
        }
        for (int i = 0; i < 5 && !c.onClient(mc -> mc.player.position().distanceTo(to) < 3); i++) {
            c.server().command(tp); // the harness client can miss the tp after a dimension change
            c.ctx().waitTicks(20);
        }
        return ms;
    }
}
