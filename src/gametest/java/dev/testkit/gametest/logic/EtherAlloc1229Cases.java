package dev.testkit.gametest.logic;

import com.sun.management.ThreadMXBean;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Random;

/**
 * 1229-logic-ether-alloc (mod etheralloc-1229): the etherwarp warm-up made 3.7 GB of garbage in 30 s, half of it an
 * array in the aim's block test and much of the rest a 140 KB window in every block reader. The block test must answer as
 * before and allocate nothing; a block reader must cost a few KB.
 */
final class EtherAlloc1229Cases {

    private static final String AC = "livemap.autoclear.";
    private static final int CALLS = 5000;

    static ClientGameTestContext ctx;

    private EtherAlloc1229Cases() {
    }

    static void alloc(LogicCase c) throws Exception {
        ThreadMXBean mx = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        try {
            slab(c, mx);
        } catch (Exception | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(40);
            long[] bytes = new long[1];
            ctx.runOnClient(mc -> {
                try {
                    Constructor<?> make = Mod.cls(AC + "LevelEtherGrid").getDeclaredConstructor(net.minecraft.world.level.Level.class);
                    make.setAccessible(true);
                    Method flags = Mod.cls(AC + "LevelEtherGrid").getMethod("flags", int.class, int.class, int.class);
                    flags.setAccessible(true);
                    int x = mc.player.getBlockX();
                    int y = mc.player.getBlockY() - 1;
                    int z = mc.player.getBlockZ();
                    // The first reader fills the section for every later one.
                    int first = (int) flags.invoke(make.newInstance(mc.level), x, y, z);
                    long before = mx.getCurrentThreadAllocatedBytes();
                    int sum = 0;
                    for (int i = 0; i < 20; i++) {
                        sum += (int) flags.invoke(make.newInstance(mc.level), x, y, z);
                    }
                    bytes[0] = (mx.getCurrentThreadAllocatedBytes() - before) / 20;
                    c.check("a block reader reads the ground under him as solid", (first & 1) == 0 && sum == 20 * first,
                            first + " " + sum);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            c.check("a new block reader and its first block cost under 40 KB", bytes[0] < 40_000, bytes[0] + " B");
            c.note("RESULT ether alloc: " + bytes[0] + " B per block reader");
        }
    }

    private static void slab(LogicCase c, ThreadMXBean mx) throws Throwable {
        Method m = Mod.cls(AC + "EtherSearch").getDeclaredMethod("segmentThroughBlock", double.class, double.class,
                double.class, double.class, double.class, double.class, int.class, int.class, int.class);
        m.setAccessible(true);
        MethodHandle through = MethodHandles.lookup().unreflect(m);
        Random r = new Random(1229);
        double[][] in = new double[CALLS][6];
        int[][] at = new int[CALLS][3];
        boolean[] want = new boolean[CALLS];
        for (int i = 0; i < CALLS; i++) {
            for (int k = 0; k < 3; k++) {
                at[i][k] = r.nextInt(5) - 2;
                in[i][k] = r.nextInt(9) - 4 + 0.5;
                // A third of the axes parallel, the case the slab test treats on its own.
                in[i][k + 3] = r.nextInt(3) == 0 ? in[i][k] : r.nextInt(9) - 4 + r.nextDouble();
            }
            want[i] = expected(in[i], at[i]);
        }
        boolean[] got = new boolean[CALLS];
        for (int i = 0; i < 200; i++) {
            got[i] = (boolean) through.invokeExact(in[i][0], in[i][1], in[i][2], in[i][3], in[i][4], in[i][5], at[i][0], at[i][1], at[i][2]);
        }
        long before = mx.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < CALLS; i++) {
            got[i] = (boolean) through.invokeExact(in[i][0], in[i][1], in[i][2], in[i][3], in[i][4], in[i][5], at[i][0], at[i][1], at[i][2]);
        }
        long bytes = mx.getCurrentThreadAllocatedBytes() - before;
        int wrong = 0;
        int hits = 0;
        for (int i = 0; i < CALLS; i++) {
            wrong += got[i] != want[i] ? 1 : 0;
            hits += got[i] ? 1 : 0;
        }
        c.check("the block test answers as the plain one does", wrong == 0 && hits > 100 && hits < CALLS - 100,
                wrong + " wrong, " + hits + " through");
        c.check(CALLS + " block tests allocate under 60 KB", bytes < 60_000, bytes + " B");
        c.note("RESULT ether alloc: " + bytes + " B for " + CALLS + " block tests");
    }

    /** The segment against the block shrunk by a hair, as the mod has always tested it. */
    private static boolean expected(double[] p, int[] cell) {
        double t0 = 0.0;
        double t1 = 1.0;
        for (int a = 0; a < 3; a++) {
            double d = p[a + 3] - p[a];
            double lo = cell[a] + 1e-6;
            double hi = cell[a] + 1 - 1e-6;
            if (Math.abs(d) < 1e-12) {
                if (!(p[a] > lo && p[a] < hi)) {
                    return false;
                }
                continue;
            }
            double ta = (lo - p[a]) / d;
            double tb = (hi - p[a]) / d;
            t0 = Math.max(t0, Math.min(ta, tb));
            t1 = Math.min(t1, Math.max(ta, tb));
            if (!(t0 < t1)) {
                return false;
            }
        }
        return true;
    }
}
