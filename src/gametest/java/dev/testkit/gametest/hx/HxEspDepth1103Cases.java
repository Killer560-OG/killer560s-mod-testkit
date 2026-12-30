package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch espdepth-1103 (killer560, 2026-11-03: "make sure that blaze fix applies to all things that could have a similar
 * issue"). 1103-esp-depth-<family>: one green test shape drawn through a shared highlight helper family
 * (util/EspDepthTestHook) with a sheet of water behind it, in front of it, all around it, and none (control), as
 * 1103-blaze-water does for the Blaze Solver. A pixel counts as tinted when its greenness rose by at least 25 against the
 * same frame with the shape off; the control decides what the scene should look like. Improved Transparency off and on
 * (26.3), a few frames each, so the "on" pass is also the no-crash pass for every family's OIT pipelines.
 * Families: thru-fill (mob ESP / P3 Nav / waypoints / Etherwarp through walls), depth-fill, block-fill (BoxBatch, the
 * titanium / carpet / raffle highlights), waypoint-fill (Secret Waypoints' own type), thru-outline, depth-outline,
 * thru-line (tracers), depth-line.
 */
final class HxEspDepth1103Cases {

    private static final String HOOK = "util.EspDepthTestHook";
    private static final String[] FAMILIES = {"thru-fill", "depth-fill", "block-fill", "waypoint-fill", "thru-outline",
            "depth-outline", "thru-line", "depth-line"};

    private HxEspDepth1103Cases() {
    }

    static void register(Session s) {
        for (String fam : FAMILIES) {
            s.test("1103-esp-depth-" + fam, c -> run(c, fam, "control", "behind", "front", "around"));
        }
        // highlight-water-1212 (killer560, 2026-12-12: the pink Fairy door box read blue): a through-walls shape behind a
        // stone wall, without and with water between the wall and the shape. That water is hidden by the wall.
        for (String fam : new String[]{"thru-fill", "thru-outline", "thru-line", "waypoint-fill"}) {
            s.test("1212-esp-thru-wallwater-" + fam, c -> run(c, fam, "control", "wallwater"));
        }
        // diorite-glass-cutoff-1222 (killer560, 2026-12-22: "Why is this cutting off the glass too"): stained glass behind a
        // through-walls fill stays drawn under it.
        for (String fam : new String[]{"thru-fill", "waypoint-fill"}) {
            s.test("1222-esp-glass-" + fam, c -> glass(c, fam));
        }
        // modcompat-1223: every family still draws with a shader pack on (a run with -PextraMods and -PseedRun, docs/LESSONS-RUNNING.md).
        s.test("1223-esp-shaderpack", c -> {
            if (!shaderPackOn()) {
                c.skipCase("no shader pack in this run");
                return;
            }
            List<String> fails = new ArrayList<>();
            for (String fam : FAMILIES) {
                try {
                    run(c, fam, "control");
                } catch (AssertionError e) {
                    fails.add(fam + ": " + e.getMessage());
                }
            }
            c.check(fails.isEmpty(), String.join("; ", fails));
        });
    }

    private static boolean shaderPackOn() throws ReflectiveOperationException {
        Class<?> api;
        try {
            api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
        } catch (ClassNotFoundException e) {
            return false;
        }
        return (Boolean) api.getMethod("isShaderPackInUse").invoke(api.getMethod("getInstance").invoke(null));
    }

    /** Looks at the box's center. */
    private static void aim(Session c, AABB box) {
        c.ctx().runOnClient(mc -> {
            Vec3 eye = mc.player.getEyePosition();
            Vec3 d = box.getCenter().subtract(eye);
            // The nearest equal yaw to the current one: a raw atan2 value after another case left the yaw unwrapped is an
            // AimModulo360 flag (1103-esp-depth-thru-fill, 2026-11-03).
            float want = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
            float cur = mc.player.getYRot();
            mc.player.setYRot(cur + net.minecraft.util.Mth.wrapDegrees(want - cur));
            mc.player.setXRot((float) Math.toDegrees(Math.atan2(-d.y, Math.hypot(d.x, d.z))));
        });
        c.ctx().waitTicks(5);
    }

    /** The box's window rectangle {minX, minY, maxX, maxY}, the window's width and its height; null with a corner behind the camera. */
    private static Object[] rect(Session c, AABB box) {
        return c.onClient(mc -> {
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
            for (int i = 0; i < 8; i++) {
                Vec3 p = new Vec3((i & 1) == 0 ? box.minX : box.maxX, (i & 2) == 0 ? box.minY : box.maxY,
                        (i & 4) == 0 ? box.minZ : box.maxZ);
                int[] s = project(mc, p);
                if (s == null) {
                    return null;
                }
                minX = Math.min(minX, s[0]);
                maxX = Math.max(maxX, s[0]);
                minY = Math.min(minY, s[1]);
                maxY = Math.max(maxY, s[1]);
            }
            return new Object[]{new int[]{minX, minY, maxX, maxY}, mc.getWindow().getWidth(), mc.getWindow().getHeight()};
        });
    }

    private static int channelGap(int a, int b) {
        return Math.max(Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)),
                Math.max(Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)), Math.abs((a & 255) - (b & 255))));
    }

    /**
     * 1222-esp-glass-<family>: a white wall, without and with a sheet of purple stained glass in front of it, behind a
     * through-walls fill; Improved Transparency off. With the fill on, the sheet must still change the picture inside the
     * fill, by a share of what it changes with the fill off: the glass is drawn under the fill. Before the fix the fill's
     * depth draw ran before translucent terrain, the glass inside the fill was gone and the two pictures were the same.
     */
    private static void glass(Session c, String family) throws Exception {
        BlockPos f = c.onClient(mc -> mc.player.blockPosition());
        boolean hideGui = c.onClient(mc -> dev.testkit.compat.McCompat.hudHidden(mc));
        Boolean itBefore = c.onClient(mc -> improvedTransparency(mc));
        final AABB box = new AABB(f.getX() - 0.75, f.getY() + 1.25, f.getZ() - 6.25, f.getX() + 0.75, f.getY() + 2.75, f.getZ() - 4.75);
        try {
            fill(c, f, -6, -1, -14, 6, -1, 2, "minecraft:stone");
            c.ctx().runOnClient(mc -> {
                dev.testkit.compat.McCompat.setHudHidden(mc, true);
                dev.testkit.compat.McCompat.clearChatAndToasts(mc);
                Mod.staticCall(HOOK, "setForced", (Object) null, (Object) null);
            });
            if (Boolean.TRUE.equals(itBefore)) {
                c.ctx().runOnClient(mc -> setImprovedTransparency(mc, false));
                c.ctx().waitTicks(80);
            }
            // plain base, plain with the fill, glass base, glass with the fill
            BufferedImage[] shot = new BufferedImage[4];
            Object[] info = null;
            for (int scene = 0; scene < 2; scene++) {
                fill(c, f, -6, 0, -14, 6, 9, 2, "minecraft:air");
                fill(c, f, -5, 0, -12, 5, 9, -12, "minecraft:white_concrete");
                if (scene == 1) {
                    fill(c, f, -5, 0, -10, 5, 9, -10, "minecraft:purple_stained_glass");
                }
                c.ctx().waitTicks(30);
                aim(c, box);
                info = rect(c, box);
                c.check(info != null, "box corner behind the camera");
                for (int on = 0; on < 2; on++) {
                    boolean draw = on == 1;
                    c.ctx().runOnClient(mc -> Mod.staticCall(HOOK, "setForced", (Object) (draw ? family : null), (Object) (draw ? box : null)));
                    c.ctx().waitTicks(4);
                    java.nio.file.Path p = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(
                            c.name() + (scene == 1 ? "-glass" : "-plain") + (draw ? "-fill" : "-base")));
                    shot[scene * 2 + on] = javax.imageio.ImageIO.read(p.toFile());
                }
            }
            int[] r = (int[]) info[0];
            double sx = shot[0].getWidth() / (double) (int) info[1], sy = shot[0].getHeight() / (double) (int) info[2];
            int x0 = Math.max(0, (int) ((r[0] + (r[2] - r[0]) * 0.2) * sx)), x1 = Math.min(shot[0].getWidth() - 1, (int) ((r[2] - (r[2] - r[0]) * 0.2) * sx));
            int y0 = Math.max(0, (int) ((r[1] + (r[3] - r[1]) * 0.2) * sy)), y1 = Math.min(shot[0].getHeight() - 1, (int) ((r[3] - (r[3] - r[1]) * 0.2) * sy));
            int total = 0, tinted = 0, sheet = 0, under = 0;
            long baseGap = 0, fillGap = 0;
            for (int y = y0; y <= y1; y += 2) {
                for (int x = x0; x <= x1; x++) {
                    total++;
                    if (greenness(shot[3].getRGB(x, y)) - greenness(shot[2].getRGB(x, y)) >= 25) {
                        tinted++;
                    }
                    int base = channelGap(shot[0].getRGB(x, y), shot[2].getRGB(x, y));
                    int with = channelGap(shot[1].getRGB(x, y), shot[3].getRGB(x, y));
                    if (base >= 20) {
                        sheet++;
                        baseGap += base;
                        fillGap += with;
                        if (with >= Math.max(3, base * 0.1)) {
                            under++;
                        }
                    }
                }
            }
            c.note(String.format(Locale.ROOT, "%s: %d pixels inside the fill, %d tinted, the glass sheet shows in %d with the fill off "
                            + "(mean change %d) and in %d of those with it on (mean change %d)", family, total, tinted, sheet,
                    sheet == 0 ? 0 : baseGap / sheet, under, sheet == 0 ? 0 : fillGap / sheet));
            c.check(total > 200 && tinted >= total * 0.6, "the fill tinted only " + tinted + " of " + total + " pixels: the scene or the shape is wrong");
            c.check(sheet >= total * 0.8, "the glass sheet changes only " + sheet + " of " + total + " pixels with the fill off: the scene is wrong");
            c.check(under >= sheet * 0.85, "the stained glass behind the " + family + " is cut off: with the fill on it shows in only "
                    + under + " of " + sheet + " pixels");
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(HOOK, "setForced", (Object) null, (Object) null);
                dev.testkit.compat.McCompat.setHudHidden(mc, hideGui);
                if (itBefore != null) {
                    setImprovedTransparency(mc, itBefore);
                }
            });
            fill(c, f, -6, 0, -14, 6, 9, 2, "minecraft:air");
            hub(c);
        }
    }

    private static int[] project(net.minecraft.client.Minecraft mc, Vec3 p) {
        var cam = mc.gameRenderer.mainCamera();
        Vec3 d = p.subtract(cam.position());
        var fw = cam.forwardVector();
        var up = cam.upVector();
        var left = cam.leftVector();
        double depth = d.x * fw.x() + d.y * fw.y() + d.z * fw.z();
        if (depth <= 0.05) {
            return null;
        }
        double u = -(d.x * left.x() + d.y * left.y() + d.z * left.z());
        double v = d.x * up.x() + d.y * up.y() + d.z * up.z();
        double fpx = (mc.getWindow().getHeight() / 2.0) / Math.tan(Math.toRadians(cam.getFov()) / 2.0);
        return new int[]{(int) Math.round(mc.getWindow().getWidth() / 2.0 + u / depth * fpx),
                (int) Math.round(mc.getWindow().getHeight() / 2.0 - v / depth * fpx)};
    }

    private static void setImprovedTransparency(net.minecraft.client.Minecraft mc, boolean on) {
        try {
            Object opt = mc.options.getClass().getMethod("improvedTransparency").invoke(mc.options);
            opt.getClass().getMethod("set", Object.class).invoke(opt, on);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("no improvedTransparency option on this version", e);
        }
    }

    private static Boolean improvedTransparency(net.minecraft.client.Minecraft mc) {
        try {
            Object opt = mc.options.getClass().getMethod("improvedTransparency").invoke(mc.options);
            return (Boolean) opt.getClass().getMethod("get").invoke(opt);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static void fill(Session c, BlockPos f, int x0, int y0, int z0, int x1, int y1, int z1, String block) {
        c.server().command("fill " + (f.getX() + x0) + " " + (f.getY() + y0) + " " + (f.getZ() + z0) + " "
                + (f.getX() + x1) + " " + (f.getY() + y1) + " " + (f.getZ() + z1) + " " + block);
    }

    private static void water(Session c, BlockPos f, int z0, int z1) {
        int lo = Math.min(z0, z1), hi = Math.max(z0, z1);
        fill(c, f, -4, 0, lo - 1, 4, 8, hi + 1, "minecraft:barrier");
        fill(c, f, -3, 0, lo, 3, 7, hi, "minecraft:water");
    }

    private static int greenness(int a) {
        return ((a >> 8) & 255) - Math.max((a >> 16) & 255, a & 255);
    }

    private static void run(Session c, String family, String... scenes) throws Exception {
        boolean walled = List.of(scenes).contains("wallwater");
        BlockPos f = c.onClient(mc -> mc.player.blockPosition());
        boolean hideGui = c.onClient(mc -> dev.testkit.compat.McCompat.hudHidden(mc));
        Boolean itBefore = c.onClient(mc -> improvedTransparency(mc));
        List<String> fails = new ArrayList<>();
        boolean oitClass;
        try {
            Class.forName("net.minecraft.client.renderer.oit.OitStage");
            oitClass = true;
        } catch (ClassNotFoundException e) {
            oitClass = false;
        }
        final AABB box = new AABB(f.getX() - 0.75, f.getY() + 1.25, f.getZ() - 6.25, f.getX() + 0.75, f.getY() + 2.75, f.getZ() - 4.75);
        boolean line = family.endsWith("line");
        boolean outline = family.endsWith("outline");
        // A shader pack draws lines at its own width (about 2 px here): a line then counts the rows it shows in.
        boolean thinLine = line && shaderPackOn();
        try {
            fill(c, f, -6, -1, -14, 6, -1, 2, "minecraft:stone");
            fill(c, f, -6, 0, -14, 6, 9, 2, "minecraft:air");
            c.ctx().waitTicks(10);
            c.ctx().runOnClient(mc -> {
                dev.testkit.compat.McCompat.setHudHidden(mc, true);
                dev.testkit.compat.McCompat.clearChatAndToasts(mc);
            });
            // A jar from before the fix (no util.EspTypes) throws every frame with Improved Transparency on: only "off" there.
            boolean fixed;
            try {
                Mod.staticCall("util.EspTypes", "init");
                fixed = true;
            } catch (Throwable t) {
                fixed = false;
            }
            List<String> modes = itBefore == null || !fixed || shaderPackOn() ? List.of("off") : List.of("off", "on");
            for (String m : modes) {
                c.ctx().runOnClient(mc -> Mod.staticCall(HOOK, "setForced", (Object) null, (Object) null));
                c.ctx().waitTicks(5);
                if (itBefore != null) {
                    c.ctx().runOnClient(mc -> setImprovedTransparency(mc, m.equals("on")));
                    c.ctx().waitTicks(80);
                }
                int[] control = null;
                for (String scene : scenes) {
                    fill(c, f, -6, 0, -14, 6, 9, 2, "minecraft:air");
                    switch (scene) {
                        case "behind" -> water(c, f, -10, -10);
                        case "front" -> water(c, f, -2, -2);
                        case "around" -> water(c, f, -8, -4);
                        case "wallwater" -> water(c, f, -4, -4);
                        default -> {
                        }
                    }
                    if (walled) {
                        fill(c, f, -6, 0, -2, 6, 9, -2, "minecraft:stone");
                    }
                    c.ctx().waitTicks(30);
                    aim(c, box);
                    Object[] info = rect(c, box);
                    c.check(info != null, "box corner behind the camera");
                    int[] r = (int[]) info[0];
                    c.ctx().runOnClient(mc -> Mod.staticCall(HOOK, "setForced", (Object) null, (Object) null));
                    c.ctx().waitTicks(3);
                    java.nio.file.Path p0 = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(
                            c.name() + "-" + m + "-" + scene + "-base"));
                    c.ctx().runOnClient(mc -> Mod.staticCall(HOOK, "setForced", family, box));
                    c.ctx().waitTicks(3);
                    BufferedImage base = javax.imageio.ImageIO.read(p0.toFile());
                    int frames = 6;
                    double sum = 0;
                    int worst = Integer.MAX_VALUE;
                    for (int i = 0; i < frames; i++) {
                        c.ctx().waitTicks(1 + (i % 2));
                        java.nio.file.Path p1 = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(
                                c.name() + "-" + m + "-" + scene + "-" + i));
                        BufferedImage img = javax.imageio.ImageIO.read(p1.toFile());
                        double sx = img.getWidth() / (double) (int) info[1];
                        double sy = img.getHeight() / (double) (int) info[2];
                        int x0, x1;
                        if (line) {
                            int cx = (r[0] + r[2]) / 2;
                            x0 = (int) ((cx - (thinLine ? 8 : 2)) * sx);
                            x1 = (int) ((cx + (thinLine ? 8 : 2)) * sx);
                        } else if (outline) {
                            x0 = (int) (r[0] * sx);
                            x1 = (int) (r[2] * sx);
                        } else {
                            x0 = (int) ((r[0] + (r[2] - r[0]) * 0.2) * sx);
                            x1 = (int) ((r[2] - (r[2] - r[0]) * 0.2) * sx);
                        }
                        double inset = outline ? 0.0 : 0.2;
                        int y0 = (int) ((r[1] + (r[3] - r[1]) * inset) * sy), y1 = (int) ((r[3] - (r[3] - r[1]) * inset) * sy);
                        x0 = Math.max(0, x0);
                        y0 = Math.max(0, y0);
                        x1 = Math.min(img.getWidth() - 1, x1);
                        y1 = Math.min(img.getHeight() - 1, y1);
                        int tinted = 0, total = 0;
                        for (int y = y0; y <= y1; y += outline ? 1 : 2) {
                            boolean any = false;
                            for (int x = x0; x <= x1; x += 1) {
                                if (!thinLine) {
                                    total++;
                                }
                                if (greenness(img.getRGB(x, y)) - greenness(base.getRGB(x, y)) >= 25) {
                                    any = true;
                                    if (!thinLine) {
                                        tinted++;
                                    }
                                }
                            }
                            if (thinLine) {
                                total++;
                                if (any) {
                                    tinted++;
                                }
                            }
                        }
                        // An outline's pixels are a few percent of its rectangle: counted in hundredths of a percent of it.
                        int pct = total == 0 ? 0 : (outline ? (int) Math.round(10000.0 * tinted / total) : 100 * tinted / total);
                        sum += pct;
                        worst = Math.min(worst, pct);
                    }
                    int avg = (int) Math.round(sum / frames);
                    c.note(String.format(Locale.ROOT, "%s, Improved Transparency %s, %s: tinted avg %d%% (worst %d%%)",
                            family, m, scene, avg, worst));
                    if (scene.equals("control")) {
                        control = new int[]{avg, worst};
                        c.check(avg >= (outline ? 30 : 60), "control (no water) only " + avg + "% tinted: the scene or the shape is wrong");
                    } else if (scene.equals("behind") || scene.equals("wallwater") || (scene.equals("around") && (m.equals("off") || oitClass))) {
                        if (!(control != null && (outline ? worst >= control[1] * 0.85 : worst >= control[1] - 15))) {
                            fails.add(family + ", Improved Transparency " + m + ", water " + scene + ": tinted " + avg
                                    + "% (worst " + worst + "%), control " + control[0] + "%");
                        }
                    }
                }
            }
            c.check(fails.isEmpty(), String.join("; ", fails));
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(HOOK, "setForced", (Object) null, (Object) null);
                dev.testkit.compat.McCompat.setHudHidden(mc, hideGui);
                if (itBefore != null) {
                    setImprovedTransparency(mc, itBefore);
                }
            });
            fill(c, f, -6, 0, -14, 6, 9, 2, "minecraft:air");
            hub(c);
        }
    }
}
