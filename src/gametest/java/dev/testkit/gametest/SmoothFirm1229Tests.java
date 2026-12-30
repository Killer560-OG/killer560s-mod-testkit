package dev.testkit.gametest;

import java.lang.reflect.Proxy;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * A smoothed warp between block centers on a diagonal runs exactly through block corners, with a block beside one of
 * them: a server reading the yaw a hundredth of a degree off lands elsewhere. The smoothed hop must hold. No world.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SmoothFirm1229Tests implements FabricClientGameTest {

    private static final String NAME = "1229-logic-smooth-firm";
    private static final String PKG = "com.killer560.hub.livemap.autoclear.";
    /** He stands on the first, warps to the second; the third touches the corner the straight line runs through. */
    private static final int[][] BLOCKS = {{0, 100, 0}, {8, 100, -8}, {3, 101, -4}};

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
            Class<?> hopCls = Class.forName(PKG + "EtherSearch$Hop");
            Class<?> searchCls = Class.forName(PKG + "EtherSearch");
            Object grid = Proxy.newProxyInstance(gridCls.getClassLoader(), new Class<?>[]{gridCls}, (p, m, a) -> {
                if (!m.getName().equals("flags")) {
                    return null;
                }
                for (int[] b : BLOCKS) {
                    if (b[0] == (int) a[0] && b[1] == (int) a[1] && b[2] == (int) a[2]) {
                        return 1 << 4; // a full block
                    }
                }
                return 1 | 8; // air: passable
            });
            var ctor = hopCls.getConstructor(double.class, double.class, double.class, int.class, int.class,
                    int.class, float.class, float.class);
            Object start = ctor.newInstance(0.5, 101.05, 0.5, 0, 100, 0, 0f, 0f);
            Object target = ctor.newInstance(8.5, 101.05, -7.5, 8, 100, -8, -135f, 9.5f);
            Object search = searchCls.getConstructor(gridCls).newInstance(grid);
            List<?> out = (List<?>) searchCls.getMethod("smooth", List.class, double.class, boolean.class)
                    .invoke(search, List.of(start, target), 61.0, false);
            if (out.size() != 1) {
                return "expected one warp, got " + out.size();
            }
            float yaw = hopCls.getField("yaw").getFloat(out.get(0));
            float pitch = hopCls.getField("pitch").getFloat(out.get(0));
            boolean holds = (boolean) searchCls.getMethod("holds", double.class, double.class, double.class, float.class,
                            float.class, int.class, int.class, int.class, double.class)
                    .invoke(search, 0.5, 101.05 + 1.27, 0.5, yaw, pitch, 8, 100, -8, 61.0);
            System.out.println("[" + NAME + "] smoothed aim " + yaw + " / " + pitch + ", holds " + holds);
            return holds ? null : "the smoothed aim " + yaw + " / " + pitch + " runs through a block edge";
        } catch (ReflectiveOperationException e) {
            return "threw " + e + (e.getCause() == null ? "" : " - " + e.getCause());
        }
    }
}
