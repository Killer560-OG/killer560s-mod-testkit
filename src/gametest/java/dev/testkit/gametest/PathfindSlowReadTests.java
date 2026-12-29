package dev.testkit.gametest;

import java.lang.reflect.Proxy;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * A slow PC must not lengthen a map trip. The floor graph plans three warps here (one onto a pillar, one onto a lip, one
 * onto the goal) and the exact-aim shortcut makes it two. The trip is planned again with slow block reads around the
 * goal: it is still two warps. No world: the graph plans on a grid of four blocks.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class PathfindSlowReadTests implements FabricClientGameTest {

    private static final String NAME = "1229-logic-pathfind-slowread";
    private static final String PKG = "com.killer560.hub.livemap.autoclear.";
    /** A: he stands here, out of range of everything but the pillar P. S: the lip beside the goal T. */
    private static final int[][] BLOCKS = {{-47, 100, 15}, {10, 100, 15}, {19, 91, 15}, {20, 90, 15}};

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        String failure = ctx.computeOnClient(mc -> run());
        if (failure != null) {
            throw new AssertionError(failure);
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static String run() {
        try {
            Class<?> gridCls = Class.forName(PKG + "EtherSearch$Grid");
            Class<?> ruleCls = Class.forName(PKG + "WarpGraph$LandingRule");
            Class<?> goalCls = Class.forName(PKG + "WarpGraph$Goal");
            Class<?> hopCls = Class.forName(PKG + "EtherSearch$Hop");
            Class<?> graphCls = Class.forName(PKG + "WarpGraph");
            long[] slow = {0};
            Object grid = Proxy.newProxyInstance(gridCls.getClassLoader(), new Class<?>[]{gridCls}, (p, m, a) -> {
                if (!m.getName().equals("flags")) {
                    return null;
                }
                if ((int) a[0] >= 17 && slow[0] > 0) {
                    long until = System.nanoTime() + slow[0];
                    while (System.nanoTime() < until) {
                        Thread.onSpinWait();
                    }
                }
                for (int[] b : BLOCKS) {
                    if (b[0] == (int) a[0] && b[1] == (int) a[1] && b[2] == (int) a[2]) {
                        return 1 << 4; // a full block
                    }
                }
                return 1 | 8; // air: passable
            });
            Object any = Proxy.newProxyInstance(ruleCls.getClassLoader(), new Class<?>[]{ruleCls}, (p, m, a) -> true);
            Object graph = graphCls.getConstructor(double.class, double.class, int.class, ruleCls, int.class, int.class)
                    .newInstance(61.0, 1.05, 1, any, 0, 200);
            Object start = hopCls.getConstructor(double.class, double.class, double.class, int.class, int.class,
                    int.class, float.class, float.class).newInstance(-46.5, 101.05, 15.5, -47, 100, 15, 0f, 0f);
            Object goal = goalCls.getConstructor().newInstance();
            goalCls.getField("x").set(goal, 20);
            goalCls.getField("y").set(goal, 90);
            goalCls.getField("z").set(goal, 15);
            var plan = graphCls.getMethod("plan", gridCls, hopCls, goalCls, long.class, int.class);
            var shortcut = graphCls.getField("shortcut");

            shortcut.set(graph, false);
            List<?> plain = (List<?>) plan.invoke(graph, grid, start, goal, deadline(), 48);
            shortcut.set(graph, true);
            List<?> fast = (List<?>) plan.invoke(graph, grid, start, goal, deadline(), 48);
            slow[0] = 3_000_000L;
            List<?> late = (List<?>) plan.invoke(graph, grid, start, goal, deadline(), 48);
            String got = "graph " + size(plain) + " warp(s), shortcut " + size(fast) + ", shortcut with slow reads "
                    + size(late);
            System.out.println("[" + NAME + "] " + got);
            if (size(plain) != 3 || size(fast) != 2) {
                return "the four blocks no longer show a warp the shortcut saves: " + got;
            }
            return size(late) == 2 ? null : "slow block reads lengthened the trip: " + got;
        } catch (ReflectiveOperationException e) {
            return "threw " + e + (e.getCause() == null ? "" : " - " + e.getCause());
        }
    }

    private static long deadline() {
        return System.nanoTime() + 120_000_000_000L;
    }

    private static int size(List<?> path) {
        return path == null ? -1 : path.size();
    }
}
