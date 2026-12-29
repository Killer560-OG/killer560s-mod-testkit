package dev.testkit.gametest;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * A slow PC must not lengthen a map trip, and the tile center preference never adds a warp. Every tile of a sim floor is
 * planned twice on the live floor graph: without the preference on the real grid, and with it on a grid whose every block
 * read takes a microsecond. Only the exact-aim work (the plan's shortcut) reads blocks on a warm graph, so a shortcut cut
 * off by the clock shows up as a plan one warp longer.
 */
public class SimMapSlowAimTests extends SimMapWarpTests {

    private static final String NAME = "95-sim-map-slowaim";
    private static final String PKG = "com.killer560.hub.livemap.autoclear.";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    /** Each block read of the slow grid. */
    private static final long READ_NANOS = 1_000L;

    @Override
    String name() {
        return NAME;
    }

    @Override
    void body(ClientGameTestContext ctx, long mark0, List<String> failures) {
        if (!takeVoid(ctx, failures)) {
            return;
        }
        openGate(ctx);
        // No precomputed trip may search the graph while this does.
        ctx.runOnClient(mc -> set(cls(PKG + "TripCache"), null, "testDisabled", true));
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"),
                "setInteractiveMapEnabled", true));
        try {
            if (!awaitGraph(ctx)) {
                failures.add("the floor graph was not warm and idle after 90 s");
                return;
            }
            sweep(ctx, failures);
        } finally {
            ctx.runOnClient(mc -> set(cls(PKG + "TripCache"), null, "testDisabled", false));
        }
    }

    private static boolean awaitGraph(ClientGameTestContext ctx) {
        for (int i = 0; i < 1800; i++) {
            boolean warm = ctx.computeOnClient(mc -> {
                Object g = get(cls(PKG + "EtherwarpPathfinder"), null, "graph");
                Object full = g == null ? null : get(g.getClass(), g, "full");
                return full != null && (Boolean) ModUnderTest.call(g, "idle", new Class<?>[]{}, new Object[]{})
                        && (Integer) ModUnderTest.call(full, "warmedNodes", new Class<?>[]{}, new Object[]{}) >= 3000;
            });
            if (warm) {
                ctx.waitTicks(20);
                return true;
            }
            ctx.waitTicks(1);
        }
        return false;
    }

    private static void sweep(ClientGameTestContext ctx, List<String> failures) {
        int planned = 0;
        int saving = 0;
        List<String> longer = new ArrayList<>();
        for (int tile = 0; tile < 36; tile++) {
            int t = tile;
            int[] r = ctx.computeOnClient(mc -> trip(mc, t));
            if (r == null) {
                continue;
            }
            planned++;
            saving += r[2] > 0 ? 1 : 0;
            System.out.println("[" + NAME + "] tile " + t + ": " + r[0] + " warp(s) without the center preference, "
                    + r[1] + " with it on a slow grid (shortcut saved " + r[2] + " / " + r[3] + ")"
                    + (r[4] > 0 ? ", a fragile shorter plan left out" : ""));
            // A plan left out for a hop that holds only at its exact aim is the one allowed reason to be longer.
            if (r[1] > r[0] && r[4] == 0) {
                longer.add("tile " + t + " " + r[1] + " warps, not " + r[0]);
            }
        }
        System.out.println("[" + NAME + "] " + planned + " tile(s) planned, the shortcut saved a warp on " + saving
                + ", " + longer.size() + " trip(s) longer");
        if (planned < 10 || saving < 1) {
            failures.add("only " + planned + " tile(s) planned and " + saving + " with a warp saved - nothing tested");
        }
        if (!longer.isEmpty()) {
            failures.add("a slow read or the center preference added a warp: " + String.join(", ", longer));
        }
    }

    /** {plain warps, slow preferred warps, plain saved, slow saved, left out} for one tile, or null with no plan. */
    private static int[] trip(Minecraft mc, int tile) {
        try {
            Object graphs = get(cls(PKG + "EtherwarpPathfinder"), null, "graph");
            Object graph = get(graphs.getClass(), graphs, "full");
            Class<?> gridCls = cls(PKG + "EtherSearch$Grid");
            Class<?> cellCls = cls(PKG + "EtherSearch$CellTest");
            Class<?> goalCls = cls(PKG + "WarpGraph$Goal");
            Class<?> hopCls = cls(PKG + "EtherSearch$Hop");
            var make = cls(PKG + "LevelEtherGrid").getDeclaredConstructor(net.minecraft.world.level.Level.class);
            make.setAccessible(true);
            Object real = make.newInstance(mc.level);
            var flags = gridCls.getMethod("flags", int.class, int.class, int.class);
            Object slow = Proxy.newProxyInstance(gridCls.getClassLoader(), new Class<?>[]{gridCls}, (p, m, a) -> {
                if (!m.getName().equals("flags")) {
                    return null;
                }
                long until = System.nanoTime() + READ_NANOS;
                while (System.nanoTime() < until) {
                    Thread.onSpinWait();
                }
                return flags.invoke(real, a);
            });
            BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                    new Object[]{tile});
            Object region = Proxy.newProxyInstance(cellCls.getClassLoader(), new Class<?>[]{cellCls}, (p, m, a) ->
                    Math.abs((int) a[0] - c.getX()) <= 12 && Math.abs((int) a[2] - c.getZ()) <= 12
                            && Math.abs((int) a[1] - c.getY()) <= 10);
            var at = mc.player.position();
            Object start = hopCls.getConstructor(double.class, double.class, double.class, int.class, int.class,
                    int.class, float.class, float.class).newInstance(at.x, at.y, at.z, (int) Math.floor(at.x),
                    (int) Math.floor(at.y - 0.2), (int) Math.floor(at.z), 0f, 0f);
            var plan = graph.getClass().getMethod("plan", gridCls, hopCls, goalCls, long.class, int.class);
            int[] r = new int[5];
            for (int pass = 0; pass < 2; pass++) {
                Object goal = goalCls.getConstructor().newInstance();
                set(goalCls, goal, "x", c.getX());
                set(goalCls, goal, "y", c.getY());
                set(goalCls, goal, "z", c.getZ());
                set(goalCls, goal, "region", region);
                if (pass == 1) {
                    set(goalCls, goal, "preferX", c.getX() + 0.5);
                    set(goalCls, goal, "preferZ", c.getZ() + 0.5);
                }
                List<?> path = (List<?>) plan.invoke(graph, pass == 0 ? real : slow, start, goal,
                        System.nanoTime() + 60_000_000_000L, 48);
                if (path == null || path.isEmpty()) {
                    return null;
                }
                r[pass] = path.size();
                r[2 + pass] = (Integer) get(graph.getClass(), graph, "shortcutSaved");
                if (pass == 1) {
                    r[4] = (Integer) get(graph.getClass(), graph, "leftOut");
                }
            }
            return r;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("tile " + tile + ": " + e + (e.getCause() == null ? "" : " - " + e.getCause()), e);
        }
    }

    private static Class<?> cls(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new AssertionError(name, e);
        }
    }

    private static Object get(Class<?> c, Object on, String name) {
        try {
            var f = c.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(on);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(name, e);
        }
    }

    private static void set(Class<?> c, Object on, String name, Object value) {
        try {
            var f = c.getDeclaredField(name);
            f.setAccessible(true);
            f.set(on, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(name, e);
        }
    }
}
