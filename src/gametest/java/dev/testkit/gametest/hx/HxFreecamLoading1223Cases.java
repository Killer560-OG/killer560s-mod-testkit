package dev.testkit.gametest.hx;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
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
    }

    private static void loading(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("Freecam is cheat build only");
            return;
        }
        Vec3 home = c.onClient(mc -> mc.player.position());
        Vec3 nether = new Vec3(0.5, 101, 0.5), far = new Vec3(FAR, 101, FAR);
        for (String spot : new String[]{"the_nether -16 -16 15 15 -3 100 -3 3 100 3",
                "overworld 2984 2984 3015 3015 2997 100 2997 3003 100 3003"}) {
            String[] p = spot.split(" ", 6);
            String[] f = p[5].split(" ");
            String in = "execute in minecraft:" + p[0] + " run ";
            c.server().command(in + "forceload add " + String.join(" ", p[1], p[2], p[3], p[4]));
            c.server().command(in + "fill " + p[5] + " minecraft:stone");
            c.server().command(in + "fill " + f[0] + " 101 " + f[2] + " " + f[3] + " 104 " + f[5] + " minecraft:air");
        }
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

    private static Vec3 camera(Session c) {
        return c.onClient(mc -> mc.gameRenderer.mainCamera().position());
    }

    /** Sends him to {@code to} in a world. Returns how long its loading screen stayed, in ms (it is waited for 40 s at most). */
    private static long go(Session c, String world, Vec3 to) {
        String tp = String.format(Locale.ROOT, "execute in minecraft:%s run tp %s %.2f %.2f %.2f", world, self(c), to.x, to.y, to.z);
        c.server().command(tp);
        c.waitUntil("in the world " + world, mc -> mc.level != null && mc.player != null
                && mc.level.dimension().toString().contains(world), 200);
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
