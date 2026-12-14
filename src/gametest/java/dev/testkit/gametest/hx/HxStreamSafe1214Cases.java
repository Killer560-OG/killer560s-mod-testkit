package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Map;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Dungeon Mob Highlight Stream Safe (mod streamsafe-1214): with it on, 30 starred zombies are boxed on the capture-hidden
 * overlay and NOT in the game's own frame (what OBS Game Capture, Discord and F2 get); with it off the same boxes are in the
 * frame (control). With a shown window (-ShowWindow) it also proves the overlay window exists with WDA_EXCLUDEFROMCAPTURE,
 * holds drawn pixels, and measures render-thread and overlay-thread time while the camera turns every tick.
 */
final class HxStreamSafe1214Cases {

    private static final String ESP = "mobesp.MobEspFeature";
    private static final String CFG = "mobesp.MobEspConfig";
    private static final String OV = "util.StreamSafeOverlay";
    private static final int ID = 1_214_000;
    private static final int MOBS = 30;
    private static final int MAGENTA = 0xFFFF00FF;

    private HxStreamSafe1214Cases() {
    }

    static void register(Session s) {
        s.test("1214-esp-streamsafe", HxStreamSafe1214Cases::streamSafe);
    }

    private static Settings settings(Session c) {
        Object[] was = c.onClient(mc -> {
            Object cfg = Mod.cfg(CFG);
            return new Object[]{Mod.call(cfg, "getStarredMobsRaw"), Mod.call(cfg, "isMobEspRaw"),
                    Mod.call(cfg, "isStreamSafeRaw"), Mod.call(cfg, "getStarredColor")};
        });
        return new Settings(c).with(CFG, "HideGhostMobs", false)
                .custom(() -> Mod.call(Mod.cfg(CFG), "setStarredMobs", true), () -> Mod.call(Mod.cfg(CFG), "setStarredMobs", was[0]))
                .custom(() -> Mod.call(Mod.cfg(CFG), "setMobEsp", true), () -> Mod.call(Mod.cfg(CFG), "setMobEsp", was[1]))
                .custom(() -> Mod.call(Mod.cfg(CFG), "setStarredColor", MAGENTA),
                        () -> Mod.call(Mod.cfg(CFG), "setStarredColor", was[3]))
                .custom(() -> { }, () -> Mod.call(Mod.cfg(CFG), "setStreamSafe", was[2]));
    }

    private static void safe(Session c, boolean on) {
        c.onClient(mc -> Mod.call(Mod.cfg(CFG), "setStreamSafe", on));
        c.ctx().waitTicks(3);
    }

    @SuppressWarnings("unchecked")
    private static Map<Integer, Integer> drawn() {
        return (Map<Integer, Integer>) Mod.staticCall(ESP, "drawnColors");
    }

    private static long[] stats() {
        return (long[]) Mod.staticCall(OV, "stats");
    }

    /** Magenta-ish pixels (the starred color) in the game's own frame. */
    private static long magenta(Session c, String name) {
        try {
            Path p = c.ctx().takeScreenshot("1214-streamsafe-" + name);
            BufferedImage img = javax.imageio.ImageIO.read(p.toFile());
            long n = 0;
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int rgb = img.getRGB(x, y);
                    int r = rgb >> 16 & 0xFF, g = rgb >> 8 & 0xFF, b = rgb & 0xFF;
                    if (r > 200 && b > 200 && g < 80) n++;
                }
            }
            return n;
        } catch (Exception e) {
            c.note("screenshot " + name + " failed: " + e);
            return -1;
        }
    }

    private static void streamSafe(Session c) {
        try (Settings set = settings(c)) {
            dungeon(c);
            safe(c, false);
            double[] p = c.onClient(mc -> {
                BlockPos f = mc.player.blockPosition();
                mc.player.setYRot(0f);   // facing +Z
                mc.player.setXRot(0f);
                return new double[]{f.getX() + 0.5, f.getY(), f.getZ() + 0.5};
            });
            c.onClient(mc -> {
                for (int i = 0; i < MOBS; i++) {
                    double x = p[0] - 7 + (i % 10) * 1.5, z = p[2] + 5 + (i / 10) * 3.0, y = p[1];
                    net.minecraft.world.entity.monster.zombie.Zombie m = new net.minecraft.world.entity.monster.zombie.Zombie(
                            dev.testkit.compat.McEntities.ZOMBIE, mc.level);
                    m.setId(ID + 2 * i);
                    m.setPos(x, y, z);
                    mc.level.addEntity(m);
                    ArmorStand s = new ArmorStand(mc.level, x, y + 2.0, z);
                    s.setId(ID + 2 * i + 1);
                    s.setInvisible(true);
                    s.setCustomName(Component.literal("✯ Zombie Knight 1.3M❤"));
                    s.setCustomNameVisible(true);
                    mc.level.addEntity(s);
                }
                return null;
            });
            c.waitUntil(MOBS + " starred zombies highlighted", mc -> drawn().size() >= MOBS, 60);
            c.ctx().waitTicks(5);
            long offPx = magenta(c, "off");
            c.note("Stream Safe OFF: " + drawn().size() + " highlighted, " + offPx + " starred-color pixels in the game frame");
            c.check(offPx > 500, "control: with Stream Safe off the boxes were not in the game frame (" + offPx
                    + " pixels): the color test proves nothing");

            safe(c, true);
            c.onClient(mc -> { Mod.staticCall(OV, "resetStats"); return null; });
            c.ctx().waitTicks(10);
            long onPx = magenta(c, "on");
            long[] st = stats();
            c.note("Stream Safe ON: " + drawn().size() + " highlighted, " + onPx + " starred-color pixels in the game frame;"
                    + " overlay frames " + st[0] + ", last shapes " + st[11] + ", hwnd " + st[8] + ", affinity 0x"
                    + Long.toHexString(st[9]) + ", shown " + st[10] + ", window " + st[12] + "," + st[13] + " " + st[14] + "x"
                    + st[15] + ", broken " + st[16]);
            c.check(drawn().size() >= MOBS, "the highlight stopped picking its targets with Stream Safe on");
            c.check(onPx >= 0 && onPx < 20, "with Stream Safe on the boxes are still in the game frame (" + onPx + " pixels)");
            c.check(st[0] > 0, "Stream Safe published no overlay frames: the boxes went nowhere");
            c.check(st[16] == 0, "the overlay reported a failure");
            if (st[8] == 0L) {
                // Hidden test window (no -ShowWindow): the overlay rightly shows nothing, so only the hand-off is proven.
                c.note("hidden client window: overlay window, pixels and timing rows need -ShowWindow");
                return;
            }
            c.check(st[11] >= MOBS * 12L, "the overlay got fewer shapes than 30 boxes x 12 edges (" + st[11] + ")");
            c.check(st[9] == 0x11, "the overlay window is not excluded from capture (affinity 0x" + Long.toHexString(st[9]) + ")");
            c.check(st[10] == 1, "the overlay window is not shown");
            long px = (Long) Mod.staticCall(OV, "drawnPixels");
            c.note("overlay bitmap holds " + px + " drawn pixels");
            c.check(px > 500, "the overlay bitmap holds no boxes (" + px + " pixels)");

            // Timing: the camera turns 2 degrees every tick for 10 s, so every box moves every frame.
            c.onClient(mc -> { Mod.staticCall(OV, "resetStats"); return null; });
            long t0 = System.nanoTime();
            int fps0 = c.onClient(mc -> mc.getFps());
            for (int i = 0; i < 200; i++) {
                float yaw = (float) (Math.sin(i / 20.0) * 35.0);
                c.onClient(mc -> { mc.player.setYRot(yaw); mc.player.setYHeadRot(yaw); return null; });
                c.ctx().waitTicks(1);
            }
            long wall = System.nanoTime() - t0;
            long[] t = stats();
            int fps1 = c.onClient(mc -> mc.getFps());
            double frames = Math.max(1, t[0]);
            double frameMs = wall / 1e6 / frames;
            double renderUs = t[1] / 1e3 / frames;
            double overlayMs = t[3] / 1e6 / Math.max(1, t[2]);
            double latMs = t[5] / 1e6 / Math.max(1, t[2]);
            c.note(String.format(java.util.Locale.ROOT, "TIMING %d boxes, window %dx%d: %d frames in %.1f s (%.2f ms/frame, fps %d..%d);"
                            + " render thread %.1f us/frame; overlay thread %.2f ms avg, %.2f ms max over %d draws, %d pushes;"
                            + " hand-off to pushed %.2f ms avg, %.2f ms max (%.2f frames avg)",
                    MOBS, t[14], t[15], t[0], wall / 1e9, frameMs, fps0, fps1, renderUs, overlayMs, t[4] / 1e6, t[2], t[7],
                    latMs, t[6] / 1e6, latMs / frameMs));
            c.check(t[2] > 0 && t[7] > 0, "no overlay draws or pushes while the camera turned");
        } finally {
            c.onClient(mc -> {
                for (int i = 0; i < 2 * MOBS; i++) {
                    Entity e = mc.level == null ? null : mc.level.getEntity(ID + i);
                    if (e != null) mc.level.removeEntity(ID + i, Entity.RemovalReason.KILLED);
                }
                return null;
            });
        }
    }
}
