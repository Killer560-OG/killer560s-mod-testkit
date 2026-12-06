package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/**
 * 1204-logic-ap3-modelzero (mod ap3model-zero-1201). Vanilla LivingEntity.aiStep zeroes a PLAYER's horizontal velocity
 * only when its whole length is under 0.003 (horizontalDistanceSqr < 9e-6), never one axis alone. Ap3RouteMath.step
 * used to zero each axis separately: vx=vz=0.0025 (length 0.0035) was stopped dead, vx=0.1 lost a 0.0025 vz.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class Ap3ModelZero1204LogicTests implements FabricClientGameTest {
    private static final String NAME = "1204-logic-ap3-modelzero";
    private static final String P = "com.killer560.hub.ap3.";

    private static Object field(Object o, String f) throws ReflectiveOperationException {
        Field x = o.getClass().getDeclaredField(f);
        x.setAccessible(true);
        return x.get(o);
    }

    private static void set(Object o, String f, Object v) throws ReflectiveOperationException {
        Field x = o.getClass().getDeclaredField(f);
        x.setAccessible(true);
        x.set(o, v);
    }

    /** One step from (vx, vz) with no keys; returns {dx, dz} moved. */
    private static double[] run(double vx, double vz) throws ReflectiveOperationException {
        Class<?> rm = Class.forName(P + "Ap3RouteMath");
        Class<?> dp = Class.forName(P + "Ap3DiscretePlanner");
        Class<?> trig = Class.forName(P + "Ap3DiscretePlanner$Trig");
        Class<?> modelCls = Class.forName(P + "Ap3DiscretePlanner$Model");
        Class<?> stateCls = Class.forName(P + "Ap3RouteMath$RouteState");
        Class<?> actCls = Class.forName(P + "Ap3DiscretePlanner$Action");
        Class<?> shapes = Class.forName(P + "Ap3RouteCollide$Shapes");
        Constructor<?> mc = modelCls.getDeclaredConstructor();
        mc.setAccessible(true);
        Object m = mc.newInstance();
        set(m, "baseSpeedAttr", 0.1);
        set(m, "blockFriction", 0.6f);
        set(m, "onGround", true);
        set(m, "sneakMul", 0.3);
        set(m, "trig", Proxy.newProxyInstance(trig.getClassLoader(), new Class<?>[]{trig}, (p, me, a) ->
                me.getName().equals("cos") ? (Object) (float) Math.cos((Float) a[0]) : (Object) (float) Math.sin((Float) a[0])));
        Constructor<?> sc = stateCls.getDeclaredConstructor();
        sc.setAccessible(true);
        Object s = sc.newInstance();
        set(s, "vx", vx);
        set(s, "vz", vz);
        set(s, "onGround", true);
        Field nf = dp.getDeclaredField("NONE");
        nf.setAccessible(true);
        Method step = rm.getDeclaredMethod("step", stateCls, actCls, float.class, boolean.class, modelCls);
        step.setAccessible(true);
        step.invoke(null, s, nf.get(null), 0f, false, m);
        return new double[]{(double) field(s, "x"), (double) field(s, "z")};
    }

    private static void check(List<String> problems) throws ReflectiveOperationException {
        double[] a = run(0.0025, 0.0025);
        if (!(a[0] > 0.002 && a[1] > 0.002)) {
            problems.add("0.0025/0.0025 (length 0.0035) was zeroed: moved " + a[0] + "," + a[1]);
        }
        double[] b = run(0.1, 0.0025);
        if (!(b[1] > 0.002)) {
            problems.add("vz 0.0025 beside vx 0.1 was zeroed: dz " + b[1]);
        }
        double[] c = run(0.002, 0.0);
        if (c[0] != 0.0 || c[1] != 0.0) {
            problems.add("length 0.002 was not zeroed: moved " + c[0] + "," + c[1]);
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        ctx.runOnClient(mc -> {
            try {
                check(problems);
            } catch (ReflectiveOperationException | RuntimeException | Error e) {
                problems.add("threw " + e);
            }
        });
        if (!problems.isEmpty()) {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", problems));
            throw new AssertionError(String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
