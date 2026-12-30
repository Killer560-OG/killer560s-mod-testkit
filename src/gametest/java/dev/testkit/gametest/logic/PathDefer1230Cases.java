package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * <b>1230-logic-path-defer</b> (mod pathsearch-1230): the full graph knows only the near side of a wall and the quick one
 * the whole floor. The wall goes and a trip is asked for: it goes on the quick graph without re-checking the full one
 * first, with the warps the quick graph gives. Origin: every listed node is re-checked before the trip (1.9 s on his Mac).
 */
final class PathDefer1230Cases {
    private static final String AC = "livemap.autoclear.";
    private static final int Y = 64;
    private static final int HALF_Z = 90;
    private static volatile boolean open;
    private static volatile boolean slow;

    private PathDefer1230Cases() {
    }

    private static boolean wall(int x, int z) {
        return Math.abs(z) > HALF_Z || x < -90 || x > 180 || x == 0 && !open;
    }

    private static boolean pillar(int x, int y, int z) {
        return y == Y && Math.floorMod(x, 3) == 0 && Math.floorMod(z, 3) == 0 && !wall(x, z);
    }

    private static Object proxy(Class<?> type, InvocationHandler h) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, h);
    }

    static void run(LogicCase c) throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "pathdefer-worker");
            t.setDaemon(true);
            return t;
        });
        try {
            Class<?> gridI = Mod.cls(AC + "EtherSearch$Grid");
            Class<?> ruleI = Mod.cls(AC + "WarpGraph$LandingRule");
            Class<?> tilesI = Mod.cls(AC + "WarpGraph$Tiles");
            Class<?> wgc = Mod.cls(AC + "WarpGraph");
            Class<?> fgc = Mod.cls(AC + "FloorGraphs");
            Class<?> hopC = Mod.cls(AC + "EtherSearch$Hop");
            Class<?> goalC = Mod.cls(AC + "WarpGraph$Goal");
            Object grid = proxy(gridI, (p, m, a) -> {
                if (!m.getName().equals("flags")) {
                    return m.isDefault() ? InvocationHandler.invokeDefault(p, m, a) : null;
                }
                if (slow) {
                    // Slow enough that the 20 ms look on the graph as it is never finds the way.
                    long end = System.nanoTime() + 2_000L;
                    while (System.nanoTime() < end) {
                        Thread.onSpinWait();
                    }
                }
                return wall((int) a[0], (int) a[2]) || pillar((int) a[0], (int) a[1], (int) a[2]) ? 1 << 4 : 9;
            });
            Supplier<Object> grids = () -> grid;
            Object rule = proxy(ruleI, (p, m, a) -> m.getName().equals("ok")
                    ? pillar((int) a[1], (int) a[2], (int) a[3]) : null);
            Object tiles = proxy(tilesI, (p, m, a) -> switch (m.getName()) {
                case "tileOf" -> -1;
                case "cellOf" -> Math.max(0, Math.min(15, ((int) a[0] + 90) / 18));
                case "count" -> 16;
                default -> null;
            });
            Constructor<?> wc = wgc.getDeclaredConstructor(double.class, double.class, int.class, ruleI, int.class, int.class);
            wc.setAccessible(true);
            int quickBucket = fgc.getField("QUICK_BUCKET").getInt(null);
            Object[] f = new Object[6];
            for (int i = 0; i < 6; i += 3) {
                f[i] = wc.newInstance(57.0, 1.05, 2, rule, Y - 20, Y + 45);
                f[i + 1] = wc.newInstance(57.0, 1.05, quickBucket, rule, Y - 20, Y + 45);
                wgc.getMethod("setTiles", tilesI).invoke(f[i], tiles);
                wgc.getMethod("setTiles", tilesI).invoke(f[i + 1], tiles);
                f[i + 2] = fgc.getConstructor(wgc, wgc).newInstance(f[i], f[i + 1]);
            }
            Object full = f[0];
            Object quick = f[1];
            Object floor = f[2];
            Vec3 seed = new Vec3(-44.5, Y + 2.05, 0.5);
            java.lang.reflect.Method warm = fgc.getMethod("warm", gridI, Supplier.class, ExecutorService.class, int.class,
                    double.class, double.class, double.class, long.class, BooleanSupplier.class);
            java.lang.reflect.Method warmOne = wgc.getMethod("warm", gridI, Supplier.class, ExecutorService.class, int.class,
                    double.class, double.class, double.class, long.class, BooleanSupplier.class);
            BooleanSupplier never = () -> false;
            long end = System.nanoTime() + 120_000_000_000L;
            open = false;
            while (System.nanoTime() < end && (boolean) warm.invoke(floor, grid, grids, workers, 2, seed.x, seed.y, seed.z,
                    50_000_000L, never)) {
                // the near side of the wall
            }
            open = true;
            wgc.getMethod("blocksChanged", int.class, int.class, int.class, int.class, int.class, int.class)
                    .invoke(full, 0, Y - 20, -HALF_Z, 0, Y + 45, HALF_Z);
            for (Object[] q : new Object[][]{{quick}, {f[4]}}) {
                while (System.nanoTime() < end && (boolean) warmOne.invoke(q[0], grid, grids, workers, 2, seed.x, seed.y,
                        seed.z, 50_000_000L, never)) {
                    // the whole floor, on the quick graph alone
                }
            }
            java.lang.reflect.Method warmDone = wgc.getMethod("warmDone");
            int known = (int) wgc.getMethod("warmedNodes").invoke(full);
            int all = (int) wgc.getMethod("nodeCount").invoke(quick);
            c.check("the full graph was warm on the near side only", (boolean) wgc.getMethod("warmedOnce").invoke(full)
                    && (boolean) warmDone.invoke(quick) && known < 1.3 * all, known + " full, " + all + " quick node(s)");

            java.lang.reflect.Method plan = fgc.getMethod("plan", gridI, Supplier.class, ExecutorService.class, int.class,
                    hopC, goalC, goalC, long.class, long.class, int.class);
            Constructor<?> hop = hopC.getDeclaredConstructor(double.class, double.class, double.class, int.class, int.class,
                    int.class, float.class, float.class);
            hop.setAccessible(true);
            Object from = hop.newInstance(-83.5, Y + 2.05, 0.5, -84, Y, 0, 0f, 0f);
            Constructor<?> gc = goalC.getDeclaredConstructor();
            gc.setAccessible(true);
            BlockPos to = new BlockPos(150, Y, 0);
            Object goal = gc.newInstance();
            for (String[] axis : new String[][]{{"x", "" + to.getX()}, {"y", "" + to.getY()}, {"z", "" + to.getZ()}}) {
                java.lang.reflect.Field field = goalC.getField(axis[0]);
                field.setInt(goal, Integer.parseInt(axis[1]));
            }
            java.lang.reflect.Field rechecked = wgc.getField("revalNodesTotal");
            long before = rechecked.getLong(full);
            slow = true;
            long t0 = System.nanoTime();
            List<?> path = (List<?>) plan.invoke(floor, grid, grids, workers, 2, from, goal, null, t0, 20_000_000_000L, 64);
            double ms = (System.nanoTime() - t0) / 1e6;
            slow = false;
            long atReturn = rechecked.getLong(full) - before;
            Object used = fgc.getField("used").get(floor);
            boolean fullWarm = (boolean) warmDone.invoke(full);
            wgc.getMethod("applyChanges", gridI).invoke(full, grid);
            long listed = rechecked.getLong(full) - before;
            c.note(String.format(java.util.Locale.ROOT, "RESULT trip %d warp(s) in %.1f ms; %d of %d node(s) re-checked"
                    + " before it", path == null ? -1 : path.size(), ms, atReturn, listed));
            c.check("there is a real re-check to wait for", listed > 600, listed + " node(s)");
            c.check("the trip went on the quick graph", used == quick && !fullWarm);
            c.check("it did not re-check the full graph first", atReturn * 2 < listed, atReturn + " of " + listed);
            List<?> ref = (List<?>) plan.invoke(f[5], grid, grids, workers, 2, from, goal, null, System.nanoTime(),
                    20_000_000_000L, 64);
            c.check("with the warps the quick graph gives", path != null && ref != null && path.size() == ref.size(),
                    (path == null ? -1 : path.size()) + " against " + (ref == null ? -1 : ref.size()));
        } finally {
            slow = false;
            workers.shutdownNow();
        }
    }
}
