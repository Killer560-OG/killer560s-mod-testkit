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
        // Where the trips start: where he stands, and where the last warp of a trip to each of these tiles is made.
        List<Object> starts = new ArrayList<>();
        starts.add(ctx.computeOnClient(SimMapSlowAimTests::here));
        for (int tile : new int[]{0, 5, 14, 21, 30, 35}) {
            Object from = starts.get(0);
            Plan p = ctx.computeOnClient(mc -> plan(mc, from, tile, false, false));
            if (p != null) {
                starts.add(p.path.get(p.path.size() - 1));
            }
        }
        int planned = 0;
        int saving = 0;
        List<String> longer = new ArrayList<>();
        for (int from = 0; from < starts.size(); from++) {
            Object start = starts.get(from);
            for (int tile = 0; tile < 36; tile++) {
                int t = tile;
                Plan plain = ctx.computeOnClient(mc -> plan(mc, start, t, false, false));
                if (plain == null) {
                    continue;
                }
                planned++;
                // Only a trip the shortcut saves a warp on can be lengthened by losing it.
                if (plain.saved == 0) {
                    continue;
                }
                saving++;
                Plan slow = ctx.computeOnClient(mc -> plan(mc, start, t, true, true));
                if (slow == null) {
                    longer.add("start " + from + " tile " + t + " no plan on the slow grid");
                    continue;
                }
                System.out.println("[" + NAME + "] start " + from + " tile " + t + ": " + plain.path.size()
                        + " warp(s) without the center preference (" + plain.saved + " saved), " + slow.path.size()
                        + " with it on a slow grid (" + slow.saved + " saved)"
                        + (slow.leftOut > 0 ? ", a fragile shorter plan left out" : ""));
                // A plan left out for a hop that holds only at its exact aim is the one allowed reason to be longer.
                if (slow.path.size() > plain.path.size() && slow.leftOut == 0) {
                    longer.add("start " + from + " tile " + t + " " + slow.path.size() + " warps, not "
                            + plain.path.size());
                }
            }
        }
        System.out.println("[" + NAME + "] " + planned + " trip(s) from " + starts.size() + " start(s) planned, the"
                + " shortcut saves a warp on " + saving + ", " + longer.size() + " of them longer");
        if (planned < 40 || saving < 1) {
            failures.add("only " + planned + " trip(s) planned and " + saving + " with a warp saved - nothing tested");
        }
        if (!longer.isEmpty()) {
            failures.add("a slow read or the center preference added a warp: " + String.join(", ", longer));
        }
    }

    private record Plan(List<?> path, int saved, int leftOut) {
    }

    /** A start at his own position. */
    private static Object here(Minecraft mc) {
        try {
            var at = mc.player.position();
            return cls(PKG + "EtherSearch$Hop").getConstructor(double.class, double.class, double.class, int.class,
                    int.class, int.class, float.class, float.class).newInstance(at.x, at.y, at.z,
                    (int) Math.floor(at.x), (int) Math.floor(at.y - 0.2), (int) Math.floor(at.z), 0f, 0f);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("start", e);
        }
    }

    /** One plan of a whole tile on the live full graph, or null with none (or already there). */
    private static Plan plan(Minecraft mc, Object start, int tile, boolean preferred, boolean slowly) {
        try {
            Object graphs = get(cls(PKG + "EtherwarpPathfinder"), null, "graph");
            Object graph = get(graphs.getClass(), graphs, "full");
            Class<?> gridCls = cls(PKG + "EtherSearch$Grid");
            Class<?> cellCls = cls(PKG + "EtherSearch$CellTest");
            Class<?> goalCls = cls(PKG + "WarpGraph$Goal");
            var make = cls(PKG + "LevelEtherGrid").getDeclaredConstructor(net.minecraft.world.level.Level.class);
            make.setAccessible(true);
            Object grid = make.newInstance(mc.level);
            if (slowly) {
                Object real = grid;
                var flags = gridCls.getMethod("flags", int.class, int.class, int.class);
                flags.setAccessible(true);
                grid = Proxy.newProxyInstance(gridCls.getClassLoader(), new Class<?>[]{gridCls}, (p, m, a) -> {
                    if (!m.getName().equals("flags")) {
                        return null;
                    }
                    long until = System.nanoTime() + READ_NANOS;
                    while (System.nanoTime() < until) {
                        Thread.onSpinWait();
                    }
                    return flags.invoke(real, a);
                });
            }
            BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                    new Object[]{tile});
            Object region = Proxy.newProxyInstance(cellCls.getClassLoader(), new Class<?>[]{cellCls}, (p, m, a) ->
                    Math.abs((int) a[0] - c.getX()) <= 12 && Math.abs((int) a[2] - c.getZ()) <= 12
                            && Math.abs((int) a[1] - c.getY()) <= 10);
            Object goal = goalCls.getConstructor().newInstance();
            set(goalCls, goal, "x", c.getX());
            set(goalCls, goal, "y", c.getY());
            set(goalCls, goal, "z", c.getZ());
            set(goalCls, goal, "region", region);
            if (preferred) {
                set(goalCls, goal, "preferX", c.getX() + 0.5);
                set(goalCls, goal, "preferZ", c.getZ() + 0.5);
            }
            List<?> path = (List<?>) graph.getClass().getMethod("plan", gridCls, cls(PKG + "EtherSearch$Hop"),
                    goalCls, long.class, int.class).invoke(graph, grid, start, goal,
                    System.nanoTime() + 60_000_000_000L, 48);
            if (path == null || path.isEmpty()) {
                return null;
            }
            return new Plan(path, (Integer) get(graph.getClass(), graph, "shortcutSaved"),
                    (Integer) get(graph.getClass(), graph, "leftOut"));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("tile " + tile + ": " + e + (e.getCause() == null ? "" : " - " + e.getCause()),
                    e);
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
