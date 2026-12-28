package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;

import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;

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
        s.test("1214-esp-thru-two-passes", HxStreamSafe1214Cases::twoPasses);
        s.test("1214-esp-streamsafe", HxStreamSafe1214Cases::streamSafe);
        s.test("1214-esp-streamsafe-camera", HxStreamSafe1214Cases::cameraShake);
        s.test("1214-esp-streamsafe-legit", HxStreamSafe1214Cases::legitStays);
    }

    /**
     * A through-walls box batch is called back twice (color and depth, in an order that changes per game): both callbacks
     * must get the vertices, or the boxes are invisible whenever the depth one runs first.
     */
    private static void twoPasses(Session c) {
        int[] counts = c.onClient(mc -> {
            try {
                Class<?> snap = Class.forName("com.killer560.hub.util.BoxBatch$Snap");
                var make = snap.getDeclaredConstructor();
                make.setAccessible(true);
                Object s = make.newInstance();
                set(s, "n", 1);
                set(s, "width", 2f);
                set(s, "outline", true);
                boolean old = java.util.Arrays.stream(snap.getDeclaredFields()).anyMatch(f -> f.getName().equals("held"));
                set(s, old ? "held" : "passes", old ? Boolean.TRUE : Integer.valueOf(2));
                var draw = java.util.Arrays.stream(snap.getDeclaredMethods()).filter(m -> m.getName().equals("draw")
                        && m.getParameterCount() == 2).findFirst().orElseThrow();
                draw.setAccessible(true);
                var pose = new com.mojang.blaze3d.vertex.PoseStack().last();
                int[] out = new int[3];
                for (int i = 0; i < out.length; i++) {
                    int[] n = {0};
                    var sink = (com.mojang.blaze3d.vertex.VertexConsumer) java.lang.reflect.Proxy.newProxyInstance(
                            snap.getClassLoader(), new Class<?>[]{com.mojang.blaze3d.vertex.VertexConsumer.class},
                            (proxy, m, args) -> {
                                if (m.getName().equals("addVertex")) n[0]++;
                                return m.isDefault() && !m.getName().equals("addVertex")
                                        ? java.lang.reflect.InvocationHandler.invokeDefault(proxy, m, args)
                                        : m.getReturnType().isInstance(proxy) ? proxy : null;
                            });
                    draw.invoke(s, pose, sink);
                    out[i] = n[0];
                }
                return out;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        c.note("vertices per callback: " + counts[0] + ", " + counts[1] + ", a third " + counts[2]);
        c.check(counts[0] > 0 && counts[1] == counts[0], "the second callback of a through-walls batch drew " + counts[1]
                + " vertices, the first " + counts[0]);
        c.check(counts[2] == 0, "a batch drew again after both its callbacks");
    }

    private static void set(Object o, String field, Object value) throws ReflectiveOperationException {
        var f = o.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(o, value);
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

    /** Turns Only Certain Features on where the card has it (a jar before it acts on the ticks alone). */
    private static void onlyCertain(boolean on) {
        for (var m : Mod.cls("streamer.StreamerMode").getMethods()) {
            if (m.getName().equals("setStreamSafeOnly")) {
                Mod.staticCall("streamer.StreamerMode", "setStreamSafeOnly", on);
            }
        }
    }

    private static void safe(Session c, boolean on) {
        c.onClient(mc -> {
            onlyCertain(true);
            return Mod.call(Mod.cfg(CFG), "setStreamSafe", on);
        });
        c.ctx().waitTicks(3);
    }

    @SuppressWarnings("unchecked")
    private static Map<Integer, Integer> drawn() {
        return (Map<Integer, Integer>) Mod.staticCall(ESP, "drawnColors");
    }

    private static long[] stats() {
        return (long[]) Mod.staticCall(OV, "stats");
    }

    /** What the probe draws: 0 nothing, 1 world box and label, 2 HUD bar and line. */
    private static volatile int probe;
    private static volatile Object probeKey;
    private static volatile double[] at;
    /** Probe mode 3: the overlay bounds of every frame since the last clear. */
    private static final List<float[]> FRAMES = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    private static boolean probeRegistered;

    /**
     * The route every other cheat feature takes (StreamSafeOverlay.Key, the McRender funnel, the HUD calls): a probe draws
     * a filled box, its outline, a label and a HUD bar in the starred color under a feature's key.
     */
    private static void sharedPath(Session c, double[] player) throws RuntimeException {
        at = player;
        List<String> names = c.onClient(mc -> ((List<?>) Mod.staticCall(OV, "features")).stream()
                .map(f -> (String) Mod.call(f, "name")).toList());
        c.note("Stream Safe card features: " + names);
        for (String want : new String[]{"AP3", "AP3 HUD", "Auto Routes", "Auto Routes HUD", "Blink", "Blink HUD", "Blood Rush",
                "Breaker Aura", "Door Keys", "Egg ESP", "Funny Map", "Livid Solver", "Mob ESP", "P3 Terminal ESP", "Teammates",
                "Thorn ESP", "Wither Doors"}) {
            c.check(names.contains(want), "the Stream Safe card has no row for " + want);
        }
        c.check(!(Boolean) c.onClient(mc -> Mod.staticCall("streamer.StreamerMode", "streamSafeFeature", "AP3")),
                "a feature switch is not OFF by default");
        c.onClient(mc -> {
            try {
                Class<?> key = Class.forName("com.killer560.hub.util.StreamSafeOverlay$Key");
                Object blocks = Class.forName("com.killer560.hub.util.StreamSafeOverlay$Category")
                        .getMethod("valueOf", String.class).invoke(null, "BLOCKS");
                probeKey = key.getConstructors()[0].newInstance("AP3", blocks);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            registerProbe();
            return null;
        });
        // Off by default; All Features alone, or Only Certain Features with the tick.
        for (boolean[] row : new boolean[][]{{true, false, false, true}, {false, true, false, false},
                {false, false, true, false}, {false, true, true, true}}) {
            boolean on = c.onClient(mc -> {
                Mod.staticCall("streamer.StreamerMode", "setStreamSafeAll", row[0]);
                Mod.staticCall("streamer.StreamerMode", "setStreamSafeOnly", row[1]);
                Mod.staticCall("streamer.StreamerMode", "setStreamSafeFeature", "AP3", row[2]);
                try {
                    return (Boolean) Mod.call(probeKey, "on");
                } finally {
                    Mod.staticCall("streamer.StreamerMode", "setStreamSafeAll", false);
                    Mod.staticCall("streamer.StreamerMode", "setStreamSafeOnly", false);
                    Mod.staticCall("streamer.StreamerMode", "setStreamSafeFeature", "AP3", false);
                }
            });
            c.check(on == row[3], "all " + row[0] + " only " + row[1] + " ticked " + row[2] + " gives on=" + on);
        }
        c.onClient(mc -> {
            onlyCertain(true);
            return null;
        });
        try {
            for (int mode = 1; mode <= 2; mode++) {
                int m = mode;
                String what = mode == 1 ? "box and label" : "HUD bar and line";
                probe = m;
                c.ctx().waitTicks(5);
                long offPx = magenta(c, "probe-off" + mode);
                c.check(offPx > 200, "control: the probe " + what + " is not in the game frame with its switch off (" + offPx + ")");
                c.onClient(mc -> { Mod.staticCall("streamer.StreamerMode", "setStreamSafeFeature", "AP3", true); return null; });
                c.ctx().waitTicks(3);
                c.onClient(mc -> { Mod.staticCall(OV, "resetStats"); return null; });
                c.ctx().waitTicks(20);
                long onPx = magenta(c, "probe-on" + mode);
                long[] st = stats();
                long px = (Long) c.onClient(mc -> Mod.staticCall(OV, "drawnPixels"));
                c.note(String.format(java.util.Locale.ROOT, "shared path %s: frame pixels %d off, %d on; overlay %d shapes, %d pixels;"
                                + " render thread %.1f us/frame", what, offPx, onPx, st[11], px, st[1] / 1e3 / Math.max(1, st[0])));
                c.check(onPx >= 0 && onPx < 20, "the probe " + what + " stays in the game frame with its switch on (" + onPx + ")");
                c.check(st[0] > 0, "no overlay frames for the probe " + what);
                if (st[8] != 0L) c.check(px > 200, "the overlay bitmap holds no " + what + " (" + px + " pixels)");
                c.onClient(mc -> { Mod.staticCall("streamer.StreamerMode", "setStreamSafeFeature", "AP3", false); return null; });
                c.ctx().waitTicks(3);
            }
        } finally {
            probe = 0;
            c.onClient(mc -> { Mod.staticCall("streamer.StreamerMode", "setStreamSafeFeature", "AP3", false); return null; });
        }
    }

    private static void registerProbe() {
        if (probeRegistered) return;
        probeRegistered = true;
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            if (probe == 3) {
                double[] p = at;
                AABB box = new AABB(p[0] - 1, p[1] + 0.5, p[2] + 4, p[0] + 1, p[1] + 2.0, p[2] + 5);
                boolean only = (Boolean) Mod.call(probeKey, "start", context, true);
                try {
                    Mod.staticCall("util.WorldRenderUtils", "renderOutlineBox", context, box, 1f, 0f, 1f, 1f, 3f);
                } finally {
                    Mod.call(probeKey, "stop", only);
                }
                if (only) {
                    // The same frame, both places: the overlay's bounds are kept and the box is drawn in the frame too.
                    FRAMES.add(overlayBox());
                    Mod.staticCall("util.WorldRenderUtils", "renderOutlineBox", context, box, 1f, 0f, 1f, 1f, 3f);
                }
                return;
            }
            if (probe != 1) return;
            boolean safe = (Boolean) Mod.call(probeKey, "start", context, true);
            try {
                double[] p = at;
                AABB box = new AABB(p[0] - 1.5, p[1] + 0.5, p[2] + 4, p[0] - 0.5, p[1] + 1.5, p[2] + 5);
                Mod.staticCall("util.WorldRenderUtils", "renderFilledBox", context, box, 1f, 0f, 1f, 1f);
                Mod.staticCall("util.WorldRenderUtils", "renderOutlineBox", context, box.move(2, 0, 0), 1f, 0f, 1f, 1f, 4f);
                label(context, p[0], p[1] + 2.4, p[2] + 4);
            } finally {
                Mod.call(probeKey, "stop", safe);
            }
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("testkit", "streamsafe_probe"), (graphics, delta) -> {
            if (probe != 2) return;
            try {
                Class<?> ov = Class.forName("com.killer560.hub.util.StreamSafeOverlay");
                Class<?> key = probeKey.getClass();
                ov.getMethod("fill", GuiGraphicsExtractor.class, key, int.class, int.class, int.class, int.class, int.class)
                        .invoke(null, graphics, probeKey, 10, 10, 90, 30, MAGENTA);
                ov.getMethod("text", GuiGraphicsExtractor.class, key, net.minecraft.client.gui.Font.class, String.class,
                                int.class, int.class, int.class, boolean.class)
                        .invoke(null, graphics, probeKey, net.minecraft.client.Minecraft.getInstance().font,
                                "STREAM SAFE HUD", 10, 34, MAGENTA, true);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static void label(LevelRenderContext context, double x, double y, double z) {
        var cam = context.levelState().cameraRenderState;
        var pose = context.poseStack();
        pose.pushPose();
        pose.translate(x - cam.pos.x, y - cam.pos.y, z - cam.pos.z);
        Mod.staticCall("compat.McRender", "rotate", pose, cam.orientation);
        pose.scale(0.05f, -0.05f, 0.05f);
        try {
            for (var m : Class.forName("com.killer560.hub.compat.McRender").getMethods()) {
                if (m.getName().equals("drawText") && m.getParameterTypes()[2] == String.class) {
                    m.invoke(null, context, net.minecraft.client.Minecraft.getInstance().font, "STREAM SAFE", -30f, 0f,
                            MAGENTA, false, pose, net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH, 0, 0xF000F0);
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        } finally {
            pose.popPose();
        }
    }

    private static String mc0(Session c) {
        return c.onClient(mc -> {
            Entity e = mc.level.getEntity(ID);
            return e == null ? "no mob" : "mob at " + e.position() + " old " + e.xo + "," + e.zo + " alive " + e.isAlive()
                    + " tickCount " + e.tickCount;
        });
    }

    /** A picture of the game's own frame without chat or toasts: the lines the cases before this one left up (five of
     *  them reach y 310 of 480) darkened the lower edge of a box, which then read as 30 px away from the overlay's. */
    static BufferedImage shot(Session c, String file) throws java.io.IOException {
        c.onClient(mc -> {
            dev.testkit.compat.McCompat.clearChatAndToasts(mc);
            return null;
        });
        return javax.imageio.ImageIO.read(c.ctx().takeScreenshot(file).toFile());
    }

    /** Magenta-ish pixels (the starred color) in the game's own frame. */
    private static long magenta(Session c, String name) {
        try {
            BufferedImage img = shot(c, "1214-streamsafe-" + name);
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

    /** Turns from the running yaw: an earlier case can leave it a whole turn away, which GrimAC flags (AimModulo360). */
    private static void face(net.minecraft.client.Minecraft mc, float yaw) {
        mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(yaw - mc.player.getYRot()));
    }

    /**
     * The overlay's lines must lie where the game itself draws the box while the camera is shaken (damage tilt while
     * walking with view bobbing): the box is screenshotted in the game frame, then on the overlay, with no tick between.
     */
    private static void cameraShake(Session c) {
        boolean bobWas = c.onClient(mc -> mc.options.bobView().get());
        try {
            dungeon(c);
            c.onClient(mc -> {
                mc.options.bobView().set(true);
                face(mc, 0f);
                mc.player.setXRot(0f);
                mc.options.keyUp.setDown(true);
                return null;
            });
            c.ctx().waitTicks(12);
            c.onClient(mc -> {
                BlockPos f = mc.player.blockPosition();
                at = new double[]{f.getX() + 0.5, f.getY(), f.getZ() + 0.5};
                try {
                    Class<?> key = Class.forName("com.killer560.hub.util.StreamSafeOverlay$Key");
                    probeKey = key.getConstructors()[0].newInstance("AP3", Mod.enumValue("util.StreamSafeOverlay$Category", "BLOCKS"));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                registerProbe();
                probe = 3;
                onlyCertain(true);
                Mod.staticCall("streamer.StreamerMode", "setStreamSafeFeature", "AP3", true);
                return null;
            });
            c.ctx().waitTicks(1);
            int[] still = gameBox(c, "shake-still");
            c.onClient(mc -> {
                mc.player.animateHurt(60f);
                return null;
            });
            c.ctx().waitTicks(2);
            FRAMES.clear();
            int[] game = gameBox(c, "shake-game");
            List<float[]> frames = List.copyOf(FRAMES);
            c.note("game box without the hit " + java.util.Arrays.toString(still) + ", tilted "
                    + java.util.Arrays.toString(game) + ", hurtTime " + c.onClient(mc -> mc.player.hurtTime));
            c.check(off(still, game) > 15, "control: the damage tilt does not move the box");
            c.check(!frames.isEmpty(), "no overlay frame while the screenshot was drawn");
            // One of the frames drawn during the screenshot is the screenshot's own.
            int[] over = null;
            for (float[] o : frames) {
                int[] r = {Math.round(o[0]), Math.round(o[1]), Math.round(o[2]), Math.round(o[3])};
                if (over == null || off(game, r) < off(game, over)) over = r;
            }
            c.note("overlay lines " + java.util.Arrays.toString(over) + " (" + frames.size() + " frames), game "
                    + java.util.Arrays.toString(game) + ", apart " + off(game, over) + " px");
            c.check(off(game, over) <= 6, "overlay is " + off(game, over) + " px from the box the game draws");
        } finally {
            probe = 0;
            c.onClient(mc -> {
                mc.options.keyUp.setDown(false);
                mc.options.bobView().set(bobWas);
                Mod.staticCall("streamer.StreamerMode", "setStreamSafeFeature", "AP3", false);
                onlyCertain(false);
                return null;
            });
        }
    }

    private static int off(int[] a, int[] b) {
        int max = 0;
        for (int i = 0; i < 4; i++) max = Math.max(max, Math.abs(a[i] - b[i]));
        return max;
    }

    /** {minX, minY, maxX, maxY} of the starred-color pixels in the game's frame. */
    private static int[] gameBox(Session c, String name) {
        try {
            BufferedImage img = shot(c, "1214-streamsafe-" + name);
            int[] b = {img.getWidth(), img.getHeight(), -1, -1};
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int rgb = img.getRGB(x, y);
                    if ((rgb >> 16 & 0xFF) > 200 && (rgb & 0xFF) > 200 && (rgb >> 8 & 0xFF) < 80) {
                        b = new int[]{Math.min(b[0], x), Math.min(b[1], y), Math.max(b[2], x), Math.max(b[3], y)};
                    }
                }
            }
            if (b[2] < 0) throw new AssertionError("no box in the game frame (" + name + ")");
            return b;
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    /** The bounds of the lines built for the overlay in this frame. Render thread. */
    private static float[] overlayBox() {
        try {
            Object s = Mod.staticField(OV, "build");
            var df = s.getClass().getDeclaredField("d");
            var nf = s.getClass().getDeclaredField("n");
            df.setAccessible(true);
            nf.setAccessible(true);
            float[] d = (float[]) df.get(s);
            int n = nf.getInt(s);
            float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
            for (int i = 0; i < n; i += 7) {
                if (d[i] != 0f) continue;
                for (int k = i + 3; k < i + 7; k += 2) {
                    b = new float[]{Math.min(b[0], d[k]), Math.min(b[1], d[k + 1]), Math.max(b[2], d[k]),
                            Math.max(b[3], d[k + 1])};
                }
            }
            return b;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> WALL = new java.util.HashMap<>();

    /** A client-side stone wall 3 blocks ahead (+Z), from x0 to x1 beside the player. */
    private static void wall(Session c, double[] p, int x0, int x1) {
        c.onClient(mc -> {
            for (int x = x0; x <= x1; x++) {
                for (int y = -1; y <= 8; y++) {
                    BlockPos at = BlockPos.containing(p[0] + x, p[1] + y, p[2] + 3);
                    WALL.putIfAbsent(at, mc.level.getBlockState(at));
                    mc.level.setBlock(at, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                }
            }
            return null;
        });
    }

    private static void unwall(Session c) {
        c.onClient(mc -> {
            if (mc.level != null) WALL.forEach((at, state) -> mc.level.setBlock(at, state, 3));
            WALL.clear();
            return null;
        });
    }

    /** Starred-color pixels in the left and right half of the game's frame. */
    private static long[] halves(Session c, String name) {
        try {
            BufferedImage img = shot(c, "1214-streamsafe-" + name);
            long[] n = new long[2];
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int rgb = img.getRGB(x, y);
                    if ((rgb >> 16 & 0xFF) > 200 && (rgb & 0xFF) > 200 && (rgb >> 8 & 0xFF) < 80) {
                        n[x < img.getWidth() / 2 ? 0 : 1]++;
                    }
                }
            }
            return n;
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    /**
     * Through-walls Mob ESP with Stream Safe on: the starred mob in sight (screen left) keeps its depth-tested box in the
     * game's frame, the one behind a wall (screen right) does not, and both stay targets.
     */
    private static void legitStays(Session c) {
        try (Settings set = settings(c)) {
            dungeon(c);
            safe(c, false);
            double[] p = c.onClient(mc -> {
                BlockPos f = mc.player.blockPosition();
                face(mc, 0f);
                mc.player.setXRot(0f);
                return new double[]{f.getX() + 0.5, f.getY(), f.getZ() + 0.5};
            });
            wall(c, p, -8, -1);
            c.onClient(mc -> {
                for (int i = 0; i < 2; i++) {
                    double x = p[0] + (i == 0 ? 3 : -3), z = p[2] + 6, y = p[1];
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
            c.waitUntil("both starred zombies highlighted", mc -> drawn().size() >= 2, 60);
            c.ctx().waitTicks(25);
            long[] off = halves(c, "legit-off");
            c.check(off[0] > 50 && off[1] > 50, "control: through walls, both boxes are not in the frame with Stream Safe off ("
                    + off[0] + " left, " + off[1] + " right)");
            safe(c, true);
            c.ctx().waitTicks(25);
            long[] on = halves(c, "legit-on");
            c.note("frame pixels left/right: off " + off[0] + "/" + off[1] + ", Stream Safe " + on[0] + "/" + on[1]);
            c.check(on[0] > 50, "the mob in sight has no box in the game frame with Stream Safe on (" + on[0] + " pixels)");
            c.check(on[1] < 20, "the mob behind the wall shows in the game frame with Stream Safe on (" + on[1] + " pixels)");
            c.check(drawn().size() >= 2, "a target was dropped with Stream Safe on");
        } finally {
            unwall(c);
            c.onClient(mc -> {
                for (int i = 0; i < 4; i++) {
                    Entity e = mc.level == null ? null : mc.level.getEntity(ID + i);
                    if (e != null) mc.level.removeEntity(ID + i, Entity.RemovalReason.KILLED);
                }
                return null;
            });
        }
    }

    private static void streamSafe(Session c) {
        try (Settings set = settings(c)) {
            dungeon(c);
            safe(c, false);
            double[] p = c.onClient(mc -> {
                BlockPos f = mc.player.blockPosition();
                face(mc, 0f);   // facing +Z
                mc.player.setXRot(0f);
                return new double[]{f.getX() + 0.5, f.getY(), f.getZ() + 0.5};
            });
            sharedPath(c, p);
            c.note("mob line width " + Mod.call(Mod.cfg(CFG), "getLineWidth"));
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
            c.note("targets: box " + ((Map<?, ?>) Mod.staticField(ESP, "boxTargets")).size() + ", glow "
                    + ((Map<?, ?>) Mod.staticField(ESP, "glowTargets")).size() + ", style " + Mod.call(Mod.cfg(CFG), "getStyle")
                    + ", through walls " + Mod.call(Mod.cfg(CFG), "isThroughWalls") + ", streamSafe " + Mod.call(Mod.cfg(CFG), "isStreamSafe")
                    + ", suppressed " + Mod.staticCall("util.HighlightSuppression", "isSolving") + ", first "
                    + mc0(c));
            long offPx = magenta(c, "off");
            c.note("Stream Safe OFF: " + drawn().size() + " highlighted, " + offPx + " starred-color pixels in the game frame");
            c.check(offPx > 500, "control: with Stream Safe off the boxes were not in the game frame (" + offPx
                    + " pixels): the color test proves nothing");

            // Behind a wall: a mob in sight keeps its legit box in the frame (1214-esp-streamsafe-legit).
            wall(c, p, -12, 12);
            safe(c, true);
            c.ctx().waitTicks(25);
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
                c.onClient(mc -> { face(mc, yaw); mc.player.setYHeadRot(mc.player.getYRot()); return null; });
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
            unwall(c);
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
