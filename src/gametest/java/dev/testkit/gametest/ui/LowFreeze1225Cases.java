package dev.testkit.gametest.ui;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.lang.management.ManagementFactory;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Work taken off the render thread: 1225-ui-invsort-preload (the saved inventory layouts are read before a menu asks for them),
 * 1225-ui-breaker-cull (Breaker Aura hands the renderer only the picks on the screen, and every one of those) and
 * 1225-ui-gif-copy (a GIF frame reaches its texture as one copy, every pixel in its place). The last two print their costs, so
 * the same case on two jars gives before and after.
 */
final class LowFreeze1225Cases {
    private static final String AURA = "dungeonextras.BreakerAuraFeature";
    private static final String AURA_CFG = "dungeonextras.DungeonExtrasConfig";
    private static final String STORE = "dungeonextras.BreakerAuraStore";
    private static final String LAYOUTS = "invsort.InventoryLayoutStore";
    /** {@code BreakerAuraStore.MAX_PICKED}. */
    private static final int MANY = 4000;
    private static final int COLS = 64;

    private static volatile Consumer<LevelRenderContext> probe;
    private static volatile Throwable probeFailed;
    private static boolean registered;

    private LowFreeze1225Cases() {
    }

    // ---- 1225-ui-invsort-preload ----

    static void invsortPreload(UiCase c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Inventory Sorter's saved layouts are cheat only");
            return;
        }
        for (int i = 0; i < 100 && layouts(c) == null; i++) {
            c.ticks(1);
        }
        Object early = layouts(c);
        c.check(early != null, "the saved layouts were not read by the title screen: the first menu search reads the folder on the render thread");
        Object used = c.onClient(mc -> Mod.staticCall(LAYOUTS, "getInstance"));
        c.check(used == early, "the first use read the folder again");
        c.note("layouts read before any menu was opened");
    }

    private static Object layouts(UiCase c) {
        return c.onClient(mc -> Mod.field(LAYOUTS, "instance"));
    }

    // ---- 1225-ui-gif-copy ----

    static void gifCopy(UiCase c) throws Exception {
        int w = 1920;
        int h = 1600;
        Path file = Files.createTempFile("k560-gifcopy-", ".gif");
        try {
            c.check(ImageIO.write(picture(w, h), "gif", file.toFile()), "premise: no GIF writer");
            BufferedImage want = ImageIO.read(file.toFile());
            Object gif = Mod.staticCall("gifplayer.GifDecoder", "decode", file);
            Object frame = ((List<?>) Mod.call(gif, "frames")).get(0);
            boolean ready = Arrays.stream(frame.getClass().getRecordComponents()).anyMatch(r -> r.getName().equals("pixels"));
            int[] data = (int[]) Mod.call(frame, ready ? "pixels" : "argb");
            c.check(data.length == w * h, "premise: the frame has " + data.length + " pixels");
            long[] ns = new long[31];
            String wrong = c.onClient(mc -> {
                NativeImage image = new NativeImage(w, h, false);
                try {
                    for (int i = 0; i < ns.length; i++) {
                        long t = System.nanoTime();
                        Mod.staticCall("gifplayer.GifTextureUtil", "writeFrame", image, data);
                        ns[i] = System.nanoTime() - t;
                    }
                    int bad = 0;
                    String first = "";
                    for (int y = 0; y < h; y++) {
                        for (int x = 0; x < w; x++) {
                            int is = image.getPixel(x, h - 1 - y);
                            int should = want.getRGB(x, y);
                            if (is != should && ((is | should) >>> 24) != 0) {
                                if (bad++ == 0) {
                                    first = String.format(Locale.ROOT, "%d,%d is %08x, the file says %08x", x, y, is, should);
                                }
                            }
                        }
                    }
                    return bad == 0 ? "" : bad + " wrong pixel(s), first " + first;
                } finally {
                    image.close();
                }
            });
            c.check(wrong.isEmpty(), wrong);
            long first = ns[0];
            Arrays.sort(ns);
            c.note(String.format(Locale.ROOT, "writeFrame of %dx%d on the render thread: first %.2f ms, median %.2f ms", w, h,
                    first / 1e6, ns[ns.length / 2] / 1e6));
            c.check(ready, "the frame is kept as the file's pixels: each frame shown is turned around pixel by pixel on the render thread");
        } finally {
            Files.deleteIfExists(file);
        }
    }

    /** 256 colors, one of them see-through, no two rows or columns alike. */
    private static BufferedImage picture(int w, int h) {
        byte[] r = new byte[256];
        byte[] g = new byte[256];
        byte[] b = new byte[256];
        for (int i = 0; i < 256; i++) {
            r[i] = (byte) i;
            g[i] = (byte) (i * 7);
            b[i] = (byte) (255 - i);
        }
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_INDEXED, new IndexColorModel(8, 256, r, g, b, 13));
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                img.getRaster().setSample(x, y, 0, (x * 31 + y * 17 + (x * y >> 7)) & 255);
            }
        }
        return img;
    }


    // ---- 1225-ui-breaker-cull ----

    static void breakerCull(UiCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Breaker Aura is not in it - nothing to draw");
            return;
        }
        if (!registered) {
            registered = true;
            LevelRenderEvents.AFTER_TRANSLUCENT_FEATURES.register(ctx -> {
                Consumer<LevelRenderContext> p = probe;
                if (p == null) {
                    return;
                }
                probe = null;
                try {
                    p.accept(ctx);
                } catch (Throwable t) {
                    probeFailed = t;
                }
            });
        }
        BlockPos at = c.onClient(mc -> mc.player.blockPosition());
        int bx = at.getX();
        int bz = at.getZ();
        int ground = c.onClient(mc -> {
            int y = at.getY();
            while (y > mc.level.getMinY() && mc.level.getBlockState(new BlockPos(bx, y, bz)).isAir()) {
                y--;
            }
            return y;
        });
        Object cfg = Mod.cfg(AURA_CFG);
        float[] look = c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
        boolean enabledWas = (Boolean) Mod.call(cfg, "isBreakerAuraEnabledRaw");
        boolean editWas = (Boolean) Mod.call(cfg, "isBreakerAuraEditMode");
        boolean override = c.onClient(mc -> {
            Mod.call(cfg, "setBreakerAuraEnabled", false);
            Mod.call(cfg, "setBreakerAuraEditMode", true);
            if ((Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon")) {
                return false;
            }
            Mod.staticCall("secrets.DungeonState", "toggleSimOverride");
            return true;
        });
        try {
            // The costs first: on a jar that draws every pick the checks below end the case.
            for (int n : new int[]{195, MANY}) {
                picks(c, bx, ground, bz, n);
                for (float pitch : new float[]{30, -90}) {
                    look(c, 0, pitch);
                    String[] cost = new String[1];
                    frame(c, ctx -> cost[0] = cost(ctx));
                    c.note(n + " picks, " + (pitch > 0 ? "looking at them" : "looking away") + ": " + cost[0]);
                }
            }
            float[][] looks = {{-90, 10}, {0, 30}, {37, 75}, {180, 89.9f}, {120, 0}, {45, -35}, {0, -90}};
            StringBuilder seen = new StringBuilder();
            for (float[] l : looks) {
                look(c, l[0], l[1]);
                List<Set<Integer>> got = new ArrayList<>();
                frame(c, ctx -> {
                    got.add(submitted(ctx, bx, bz));
                    got.add(onScreen(ctx, bx, ground, bz));
                });
                Set<Integer> missing = new HashSet<>(got.get(1));
                missing.removeAll(got.get(0));
                String view = String.format(Locale.ROOT, "look %.0f / %.0f", l[0], l[1]);
                c.check(missing.isEmpty(), view + ": " + missing.size() + " of the " + got.get(1).size() + " picks on the screen were not drawn");
                seen.append(String.format(Locale.ROOT, "%s: %d on the screen, %d drawn; ", view, got.get(1).size(), got.get(0).size()));
                if (l[1] == 30) {
                    c.check(got.get(1).size() > 200, "premise: only " + got.get(1).size() + " picks on the screen");
                }
                if (l[1] == -90) {
                    c.check(got.get(0).isEmpty(), "looking straight up, " + got.get(0).size() + " of " + MANY
                            + " picks on the ground were handed to the renderer");
                }
            }
            c.note(seen.toString());
        } finally {
            probe = null;
            c.onClient(mc -> {
                setPicks(new LinkedHashSet<>());
                Mod.call(cfg, "setBreakerAuraEnabled", enabledWas);
                Mod.call(cfg, "setBreakerAuraEditMode", editWas);
                if (override && (Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon")) {
                    Mod.staticCall("secrets.DungeonState", "toggleSimOverride");
                }
                mc.player.setYRot(look[0]);
                mc.player.setXRot(look[1]);
                return null;
            });
        }
    }

    /** The {@code n} picks nearest the middle of a grid of every other ground block, so no two share a corner. */
    private static void picks(UiCase c, int bx, int y, int bz, int n) {
        List<int[]> grid = new ArrayList<>();
        for (int i = 0; i < MANY; i++) {
            grid.add(new int[]{i % COLS - COLS / 2, i / COLS - MANY / COLS / 2});
        }
        grid.sort(java.util.Comparator.comparingInt(g -> Math.max(Math.abs(g[0]), Math.abs(g[1]))));
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        for (int[] g : grid.subList(0, n)) {
            keys.add((bx + 2 * g[0]) + "," + y + "," + (bz + 2 * g[1]));
        }
        c.onClient(mc -> {
            setPicks(keys);
            return null;
        });
        int parsed = c.onClient(mc -> ((List<?>) Mod.staticCall(AURA, "selectedBlocks")).size());
        c.check(parsed == n, "premise: " + parsed + " picks in the store, wanted " + n);
    }

    /** In memory only: 4,000 added one by one would each write the file. */
    @SuppressWarnings("unchecked")
    private static void setPicks(Set<String> keys) {
        Set<String> picked = (Set<String>) Mod.field(Mod.staticCall(STORE, "getInstance"), "picked");
        picked.clear();
        picked.addAll(keys);
        Mod.setField(STORE, "version", (Integer) Mod.field(STORE, "version") + 1);
    }

    private static void look(UiCase c, float yaw, float pitch) {
        c.onClient(mc -> {
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
            mc.player.yRotO = yaw;
            mc.player.xRotO = pitch;
            return null;
        });
        c.ticks(2);
    }

    /** Runs {@code p} inside the next frame's world render. */
    private static void frame(UiCase c, Consumer<LevelRenderContext> p) {
        probeFailed = null;
        probe = p;
        for (int i = 0; i < 100 && probe != null; i++) {
            c.ticks(1);
        }
        if (probeFailed != null) {
            throw new AssertionError("the world render probe failed", probeFailed);
        }
        if (probe != null) {
            throw new AssertionError("no world frame was drawn in 100 ticks");
        }
    }

    /** What the real context would be asked to draw: {@code draw} gets each geometry at once instead of later in the frame. */
    private interface Sink {
        void draw(PoseStack pose, RenderType type, SubmitNodeCollector.CustomGeometryRenderer geometry);
    }

    private static void render(LevelRenderContext real, Sink sink) {
        SubmitNodeCollector collector = proxy(SubmitNodeCollector.class, (self, m, a) -> switch (m.getName()) {
            case "order" -> self;
            case "submitCustomGeometry" -> {
                sink.draw((PoseStack) a[0], (RenderType) a[1], (SubmitNodeCollector.CustomGeometryRenderer) a[2]);
                yield null;
            }
            default -> throw new AssertionError("Breaker Aura submitted something else: " + m);
        });
        LevelRenderContext ctx = proxy(LevelRenderContext.class, (self, m, a) -> {
            if (m.getName().equals("submitNodeCollector")) {
                return collector;
            }
            try {
                return m.invoke(real, a);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
        Mod.staticCall(AURA, "onWorldRender", ctx);
    }

    private static <T> T proxy(Class<T> type, InvocationHandler h) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, h));
    }

    /** The picks one world render of Breaker Aura submits, by grid place, read back from the corners it draws. */
    private static Set<Integer> submitted(LevelRenderContext real, int bx, int bz) {
        Set<Integer> out = new HashSet<>();
        Vec3 cam = real.levelState().cameraRenderState.pos;
        VertexConsumer corners = proxy(VertexConsumer.class, (self, m, a) -> {
            if (m.getName().equals("addVertex")) {
                Vector3f v = a.length == 4 ? new Vector3f((Float) a[1], (Float) a[2], (Float) a[3])
                        : new Vector3f((Vector3fc) a[a.length - 1]);
                Matrix4fc pose = a[0] instanceof PoseStack.Pose p ? p.pose() : (Matrix4fc) a[0];
                pose.transformPosition(v);
                out.add(place(Math.round((v.x + cam.x - bx - 0.5) / 2), Math.round((v.z + cam.z - bz - 0.5) / 2)));
            }
            return m.getReturnType().isInstance(self) ? self : null;
        });
        render(real, (pose, type, geometry) -> geometry.render(pose.last(), corners));
        return out;
    }

    private static int place(long kx, long kz) {
        return (int) (kx * 1000 + kz);
    }

    /** The picks with any of 27 points of their box on the screen, by this frame's own camera: independent of the cull. */
    private static Set<Integer> onScreen(LevelRenderContext real, int bx, int y, int bz) {
        var state = real.levelState().cameraRenderState;
        Matrix4f view = new Matrix4f(state.projectionMatrix).mul(state.viewRotationMatrix);
        Set<Integer> out = new HashSet<>();
        Vector4f p = new Vector4f();
        for (Object o : (List<?>) Mod.staticCall(AURA, "selectedBlocks")) {
            BlockPos b = (BlockPos) o;
            if (Minecraft.getInstance().level.getBlockState(b).isAir()) {
                continue;
            }
            for (int i = 0; i < 27; i++) {
                p.set((float) (b.getX() + i % 3 / 2.0 - state.pos.x), (float) (y + i / 3 % 3 / 2.0 - state.pos.y),
                        (float) (b.getZ() + i / 9 / 2.0 - state.pos.z), 1f);
                view.transform(p);
                if (p.w > 0 && Math.abs(p.x) <= p.w && Math.abs(p.y) <= p.w) {
                    out.add(place((b.getX() - bx) / 2, (b.getZ() - bz) / 2));
                    break;
                }
            }
        }
        return out;
    }

    /** One world render of Breaker Aura with its vertices written for real, 60 times over. */
    private static String cost(LevelRenderContext real) {
        var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long[] ns = new long[60];
        long bytes = 0;
        try (ByteBufferBuilder memory = new ByteBufferBuilder(1 << 23)) {
            for (int i = 0; i < ns.length; i++) {
                long before = threads.getCurrentThreadAllocatedBytes();
                long t = System.nanoTime();
                render(real, (pose, type, geometry) -> {
                    BufferBuilder out = new BufferBuilder(memory, type.primitiveTopology(), type.format());
                    geometry.render(pose.last(), out);
                    MeshData mesh = out.build();
                    if (mesh != null) {
                        mesh.close();
                    }
                });
                ns[i] = System.nanoTime() - t;
                bytes = threads.getCurrentThreadAllocatedBytes() - before;
            }
        }
        Arrays.sort(ns);
        return String.format(Locale.ROOT, "median %.3f ms, worst %.3f ms, %d bytes a frame", ns[ns.length / 2] / 1e6,
                ns[ns.length - 1] / 1e6, bytes);
    }
}
