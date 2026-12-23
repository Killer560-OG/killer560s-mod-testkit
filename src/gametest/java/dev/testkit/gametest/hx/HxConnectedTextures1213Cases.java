package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.renderer.v1.Renderer;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.client.renderer.v1.model.FabricBlockStateModel;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static dev.testkit.gametest.hx.HxKit.*;

/** Connected Textures (connected-textures-1213): the meshes of joined blocks differ on/off, a lone block's do not. */
final class HxConnectedTextures1213Cases {

    private static final String CT = "connectedtextures.ConnectedTexturesConfig";
    private static final String CORE = "connectedtextures.ConnectedTextures";
    private static final int Z = -416;

    private HxConnectedTextures1213Cases() {
    }

    static void register(Session s) {
        s.test("1213-hx-ctm-mesh", HxConnectedTextures1213Cases::mesh);
        s.test("1213-hx-ctm-chunks", HxConnectedTextures1213Cases::chunks);
        s.test("1223-hx-ctm-oldworld", HxConnectedTextures1213Cases::oldWorld);
    }

    /** A 3x2 glass wall, a lone glass block, a pane row, a sandstone column and a bookshelf row in front of the player. */
    private static void build(Session c) {
        c.server().command(String.format("fill -425 151 %d -413 154 %d air", Z, Z));
        c.server().command(String.format("fill -422 151 %d -420 152 %d glass", Z, Z));
        c.server().command(String.format("setblock -424 151 %d glass", Z));
        c.server().command(String.format("fill -418 151 %d -416 151 %d glass_pane", Z, Z));
        c.server().command(String.format("fill -418 153 %d -416 153 %d bookshelf", Z, Z));
        c.server().command(String.format("fill -414 151 %d -414 152 %d sandstone", Z, Z));
        for (int i = 0; i < 60; i++) {
            boolean ready = c.onClient(mc -> mc.level != null
                    && mc.level.getBlockState(new BlockPos(-414, 152, Z)).getBlock().toString().contains("sandstone")
                    && mc.level.getBlockState(new BlockPos(-417, 153, Z)).getBlock().toString().contains("bookshelf"));
            if (ready) {
                return;
            }
            c.ctx().waitTicks(1);
        }
        c.check(false, "the test blocks never reached the client");
    }

    private static void clear(Session c) {
        c.server().command(String.format("fill -425 151 %d -413 154 %d air", Z, Z));
    }

    /** Every quad the block's model emits at {@code p}: face ordinal then x,y,z,u,v per vertex. */
    private static List<float[]> quads(Session c, BlockPos p) {
        return c.onClient(mc -> {
            BlockState st = mc.level.getBlockState(p);
            List<float[]> out = new ArrayList<>();
            QuadEmitter e = Renderer.get().quadEmitter(q -> {
                float[] f = new float[21];
                f[0] = q.lightFace().ordinal();
                for (int i = 0; i < 4; i++) {
                    f[1 + i * 5] = q.x(i);
                    f[2 + i * 5] = q.y(i);
                    f[3 + i * 5] = q.z(i);
                    f[4 + i * 5] = q.u(i);
                    f[5 + i * 5] = q.v(i);
                }
                out.add(f);
            });
            ((FabricBlockStateModel) mc.getModelManager().getBlockStateModelSet().get(st))
                    .emitQuads(e, mc.level, p, st, RandomSource.create(42L), d -> false);
            return out;
        });
    }

    /** Median-ish cost of one emitQuads call at {@code p}: the best of 5 rounds of 2000 calls. */
    private static long emitCost(Session c, BlockPos p) {
        return c.onClient(mc -> {
            BlockState st = mc.level.getBlockState(p);
            FabricBlockStateModel m = (FabricBlockStateModel) mc.getModelManager().getBlockStateModelSet().get(st);
            QuadEmitter e = Renderer.get().quadEmitter(q -> { });
            RandomSource r = RandomSource.create(42L);
            long best = Long.MAX_VALUE;
            for (int round = 0; round < 5; round++) {
                long t0 = System.nanoTime();
                for (int i = 0; i < 2000; i++) {
                    m.emitQuads(e, mc.level, p, st, r, d -> false);
                }
                best = Math.min(best, (System.nanoTime() - t0) / 2000);
            }
            return best;
        });
    }

    private static String sig(List<float[]> qs) {
        StringBuilder sb = new StringBuilder().append(qs.size()).append(':');
        for (float[] f : qs) {
            for (float v : f) {
                sb.append(String.format(Locale.ROOT, "%.5f,", v));
            }
        }
        return sb.toString();
    }

    /** Smallest and largest u over the quads on {@code face}. */
    private static float[] uRange(List<float[]> qs, Direction face) {
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (float[] f : qs) {
            if ((int) f[0] != face.ordinal()) continue;
            for (int i = 0; i < 4; i++) {
                lo = Math.min(lo, f[4 + i * 5]);
                hi = Math.max(hi, f[4 + i * 5]);
            }
        }
        return new float[] {lo, hi};
    }

    private static void mesh(Session c) throws Exception {
        try (Settings s = new Settings(c).with(CT, "Enabled", false)) {
            build(c);
            BlockPos glass = new BlockPos(-421, 151, Z), lone = new BlockPos(-424, 151, Z), pane = new BlockPos(-417, 151, Z);
            BlockPos shelf = new BlockPos(-417, 153, Z), sand = new BlockPos(-414, 151, Z);
            BlockPos[] all = {glass, lone, pane, shelf, sand};
            List<List<float[]>> off = new ArrayList<>();
            for (BlockPos p : all) off.add(quads(c, p));
            c.onClient(mc -> {
                Mod.set(CT, "setEnabled", true);
                return null;
            });
            List<List<float[]>> on = new ArrayList<>();
            for (BlockPos p : all) on.add(quads(c, p));
            c.note("quads off/on glass " + off.get(0).size() + "/" + on.get(0).size() + ", lone " + off.get(1).size() + "/"
                    + on.get(1).size() + ", pane " + off.get(2).size() + "/" + on.get(2).size() + ", bookshelf "
                    + off.get(3).size() + "/" + on.get(3).size() + ", sandstone " + off.get(4).size() + "/" + on.get(4).size());
            c.note("frames " + Mod.staticCall(CORE, "measuredBorders"));
            c.check(on.get(0).size() > off.get(0).size() && !sig(on.get(0)).equals(sig(off.get(0))),
                    "the middle glass of the wall meshed the same with Connected Textures on");
            c.check(sig(on.get(1)).equals(sig(off.get(1))), "a lone glass block changed with Connected Textures on");
            c.check(!sig(on.get(2)).equals(sig(off.get(2))), "the middle pane of the row meshed the same with Connected Textures on");
            c.check(!sig(on.get(4)).equals(sig(off.get(4))), "the lower sandstone of the column meshed the same with Connected Textures on");
            // The wall's north face joins on both sides: no quad may sample the sprite's outer columns any more.
            float[] uo = uRange(off.get(0), Direction.NORTH), un = uRange(on.get(0), Direction.NORTH);
            float edge = (uo[1] - uo[0]) / 64f;
            c.note(String.format(Locale.ROOT, "north u off %.5f..%.5f on %.5f..%.5f", uo[0], uo[1], un[0], un[1]));
            c.check(un[0] > uo[0] + edge && un[1] < uo[1] - edge, "the joined glass face still samples its side frame");
            long nsOn = emitCost(c, glass);
            c.onClient(mc -> {
                Mod.set(CT, "setEnabled", false);
                return null;
            });
            long nsOff = emitCost(c, glass);
            c.note("mesh cost of the middle glass block, ns per block: off " + nsOff + ", on " + nsOn);
            c.check(sig(quads(c, glass)).equals(sig(off.get(0))), "the glass did not go back to its plain mesh when switched off");
        } finally {
            clear(c);
        }
    }

    private static void shot(Session c, String name) {
        java.nio.file.Path p = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(name));
        dev.testkit.harness.Report.screenshot(name, p);
        c.note("screenshot " + p);
    }

    /** How many falling blocks the feature keeps: of the world we are in, or of worlds already left. */
    private static int kept(Minecraft mc, boolean ofThisWorld) {
        int n = 0;
        for (Object o : ((Map<?, ?>) Mod.field("connectedtextures.FallingSheet", "FALLING")).values()) {
            if ((((Entity) o).level() == mc.level) == ofThisWorld) {
                n++;
            }
        }
        return n;
    }

    /** A falling block holds its whole world: one kept after the world is left keeps that world in memory, switch on or off. */
    private static void oldWorld(Session c) throws Exception {
        try (Settings s = new Settings(c).with(CT, "Enabled", false)) {
            for (int x = -424; x <= -414; x += 2) {
                c.server().command(String.format("summon falling_block %d 165 %d {BlockState:{Name:\"minecraft:sand\"}}", x, Z));
            }
            c.waitUntil("the falling blocks reached the feature", mc -> kept(mc, true) >= 5, 100);
            WeakReference<Object> left = c.onClient(mc -> new WeakReference<>(mc.level));
            c.ctx().waitTicks(60); // all of them land
            HxRejoin1111Cases.awayAndBack(c, -419.5, 151, -419.5);
            c.check(!c.onClient(mc -> left.get() == mc.level), "the world did not change");
            int old = -1;
            for (int i = 0; i < 20 && old != 0; i++) {
                old = c.onClient(mc -> {
                    System.gc();
                    return kept(mc, false);
                });
                c.ctx().waitTicks(5);
            }
            c.note("the world that was left is " + (left.get() == null ? "gone from memory" : "still held by something"));
            c.check(old == 0, old + " falling blocks of a world already left are still kept, and each one holds that whole world");
        } finally {
            clear(c);
        }
    }

    /** The real chunk mesher goes through the feature after the switch, and stops going through it when off. */
    private static void chunks(Session c) throws Exception {
        try (Settings s = new Settings(c).with(CT, "Enabled", false)) {
            build(c);
            c.onClient(mc -> {
                mc.player.setYRot(0f);
                mc.player.setXRot(10f);
                return null;
            });
            c.ctx().waitTicks(20);
            long a = (Long) Mod.staticCall(CORE, "splitCount");
            c.onClient(mc -> {
                Mod.set(CT, "setEnabled", true);
                return null;
            });
            long b = a;
            for (int i = 0; i < 100 && b == a; i++) {
                c.ctx().waitTicks(1);
                b = (Long) Mod.staticCall(CORE, "splitCount");
            }
            c.note("faces split by the mesher after switching on: " + (b - a));
            c.check(b > a, "switching on did not re-mesh the glass through Connected Textures");
            c.ctx().waitTicks(20);
            shot(c, "1213-hx-ctm-on");
            c.onClient(mc -> {
                Mod.set(CT, "setEnabled", false);
                return null;
            });
            c.ctx().waitTicks(20);
            shot(c, "1213-hx-ctm-off");
            long d = (Long) Mod.staticCall(CORE, "splitCount");
            c.server().command(String.format("setblock -419 151 %d glass", Z));
            c.ctx().waitTicks(40);
            long e = (Long) Mod.staticCall(CORE, "splitCount");
            c.check(e == d, "faces were still split after switching off (" + (e - d) + ")");
        } finally {
            clear(c);
        }
    }
}
