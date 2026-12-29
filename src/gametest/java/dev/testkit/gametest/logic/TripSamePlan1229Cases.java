package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.List;

/**
 * 1229-logic-trip-same-plan: the trip cache names a tile's center as the clicked block, a press names the tile's block
 * nearest him. Equal graph paths shortcut differently, so the cached trip took a warp more (147: 14 against 13). The same
 * tile asked either way has to get the same plan. Geometry: {@link PathfindBenchCases#prefer}'s lip and center landings.
 * The pass that takes the first landing ({@code anyLanding}) is where the clicked block broke ties, so it is run alone too.
 */
final class TripSamePlan1229Cases {

    private static final String AC = "livemap.autoclear.";
    private static final int LIP_X = 20;
    private static final int CENTER_X = 38;

    private TripSamePlan1229Cases() {
    }

    static void samePlan(LogicCase c) throws Exception {
        Object grid = PathfindBenchCases.stub(Mod.cls(AC + "EtherSearch$Grid"), a -> PathfindBenchCases.stone((int) a[0],
                (int) a[1], (int) a[2]) || (int) a[0] == 30 && (int) a[2] >= 4 && (int) a[2] <= 22
                && (int) a[1] > PathfindBenchCases.TY && (int) a[1] <= PathfindBenchCases.TY + 20 ? 1 << 4 : 9);
        String press = plan(grid, LIP_X, false);
        String cache = plan(grid, CENTER_X, false);
        String firstPress = plan(grid, LIP_X, true);
        String firstCache = plan(grid, CENTER_X, true);
        c.check("its first-landing pass picks the same landing whichever block of the tile is asked", firstCache.equals(firstPress),
                "cache " + firstCache + ", press " + firstPress);
        c.check("asked as a press asks it (the block nearest him) the tile is 1 warp", press.startsWith("1 "), press);
        c.check("asked as the trip cache asks it (the tile's center) it is the same plan", cache.equals(press),
                "cache " + cache + ", press " + press);
        c.note("press " + press + ", cache " + cache);
    }

    /** "warps onto x" for the two-landing tile, with {@code clickedX} as the goal's block. */
    private static String plan(Object grid, int clickedX, boolean firstPassOnly) throws Exception {
        Object g = PathfindBenchCases.graph(grid, !firstPassOnly);
        Object start = Mod.cls(AC + "EtherSearch$Hop").getDeclaredConstructor(double.class, double.class, double.class,
                int.class, int.class, int.class, float.class, float.class).newInstance(PathfindBenchCases.SX,
                PathfindBenchCases.SY, PathfindBenchCases.SZ, 10, PathfindBenchCases.TY + 11, 12, 0f, 0f);
        Class<?> gc = Mod.cls(AC + "WarpGraph$Goal");
        Constructor<?> k = gc.getDeclaredConstructor();
        k.setAccessible(true);
        Object goal = k.newInstance();
        gc.getField("x").setInt(goal, clickedX);
        gc.getField("y").setInt(goal, PathfindBenchCases.TY);
        gc.getField("z").setInt(goal, 12);
        gc.getField("tile").setInt(goal, 0);
        gc.getField("region").set(goal, PathfindBenchCases.stub(Mod.cls(AC + "EtherSearch$CellTest"),
                a -> (int) a[1] == PathfindBenchCases.TY && (int) a[2] == 12
                        && ((int) a[0] == LIP_X || (int) a[0] == CENTER_X)));
        gc.getField("preferX").setDouble(goal, CENTER_X + 0.5);
        gc.getField("preferZ").setDouble(goal, 12.5);
        if (firstPassOnly) {
            Field any = g.getClass().getDeclaredField("anyLanding");
            any.setAccessible(true);
            any.setBoolean(g, true);
        }
        List<?> path = (List<?>) PathfindBenchCases.method(g.getClass(), firstPassOnly ? "planCut" : "plan", 5).invoke(g, grid, start, goal,
                System.nanoTime() + 2_000_000_000L, 16);
        return path == null ? "no plan" : path.size() + " warp(s) onto x " + Mod.field(g, "lastLandX");
    }
}
