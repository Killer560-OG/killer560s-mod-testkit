package dev.testkit.gametest;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * The tile center preference never adds a warp: every tile of a sim floor, from several starts, planned on the live floor
 * graph with and without it.
 */
public class SimMapWarpSweepTests extends SimMapWarpTests {

    private static final String NAME = "95-sim-map-warp-sweep";
    private static final String PKG = "com.killer560.hub.livemap.autoclear.";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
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
        starts.add(ctx.computeOnClient(SimMapWarpSweepTests::here));
        for (int tile : new int[]{0, 5, 14, 21, 30, 35}) {
            Object from = starts.get(0);
            Plan p = ctx.computeOnClient(mc -> plan(mc, from, tile, false));
            if (p != null) {
                starts.add(p.path.get(p.path.size() - 1));
            }
        }
        int planned = 0;
        int moved = 0;
        List<String> longer = new ArrayList<>();
        for (int from = 0; from < starts.size(); from++) {
            Object start = starts.get(from);
            for (int tile = 0; tile < 36; tile++) {
                int t = tile;
                Plan plain = ctx.computeOnClient(mc -> plan(mc, start, t, false));
                Plan centered = plain == null ? null : ctx.computeOnClient(mc -> plan(mc, start, t, true));
                if (plain == null) {
                    continue;
                }
                planned++;
                if (centered == null) {
                    longer.add("start " + from + " tile " + t + " no plan with the preference");
                    continue;
                }
                moved += centered.end.equals(plain.end) ? 0 : 1;
                // Edges with no firm aim are banned as searches meet them, so a plan made first can use what no later one
                // may: a shorter plain count stands only if plain still finds it after the preferred plan.
                if (centered.path.size() > plain.path.size()) {
                    plain = ctx.computeOnClient(mc -> plan(mc, start, t, false));
                    if (plain == null) {
                        continue;
                    }
                }
                // A hop that holds only at its exact aim is the one allowed reason to be longer: left out by this plan, or
                // the plain one ran out of firm-up attempts and kept it while this one is firm.
                if (centered.path.size() > plain.path.size() && centered.leftOut == 0 && (!plain.fragile || centered.fragile)) {
                    longer.add("start " + from + " tile " + t + " " + centered.path.size() + " warps, not "
                            + plain.path.size());
                }
            }
        }
        System.out.println("[" + NAME + "] " + planned + " trip(s) from " + starts.size() + " start(s), the preference"
                + " changed the last aim of " + moved + ", " + longer.size() + " longer with it");
        if (planned < 40 || moved < 1) {
            failures.add("only " + planned + " trip(s) planned and " + moved + " changed - nothing tested");
        }
        if (!longer.isEmpty()) {
            failures.add("the center preference added a warp: " + String.join(", ", longer));
        }
    }

    private record Plan(List<?> path, String end, int leftOut, boolean fragile) {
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
    private static Plan plan(Minecraft mc, Object start, int tile, boolean preferred) {
        try {
            Object graphs = get(cls(PKG + "EtherwarpPathfinder"), null, "graph");
            Object graph = get(graphs.getClass(), graphs, "full");
            Class<?> gridCls = cls(PKG + "EtherSearch$Grid");
            Class<?> cellCls = cls(PKG + "EtherSearch$CellTest");
            Class<?> goalCls = cls(PKG + "WarpGraph$Goal");
            var make = cls(PKG + "LevelEtherGrid").getDeclaredConstructor(net.minecraft.world.level.Level.class);
            make.setAccessible(true);
            Object grid = make.newInstance(mc.level);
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
            Object last = path.get(path.size() - 1);
            var hop = last.getClass();
            return new Plan(path, hop.getField("yaw").get(last) + " " + hop.getField("pitch").get(last),
                    (Integer) get(graph.getClass(), graph, "leftOut"), (Boolean) get(graph.getClass(), graph, "fragileLeft"));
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
