package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import java.util.Locale;
import static dev.testkit.gametest.Ap3RuntimeTests.EXEC;
import static dev.testkit.gametest.Ap3RuntimeTests.LANE_X0;
import static dev.testkit.gametest.Ap3RuntimeTests.node;
import static dev.testkit.gametest.Ap3RuntimeTests.onClient;
import static dev.testkit.gametest.Ap3RuntimeTests.set;

/**
 * ap3phasewait-1204: the {@code phase} node suffix (killer560: "only work after a phase finishes ... any phase"): the node
 * does not fire until the NEXT P3 section or Maxor crystal phase finishes after he reached it.
 * <ul>
 *   <li>1204-ap3-phasewait-maxor: a phase already finished before he steps on the node does not count; one "2/2" line after does.</li>
 *   <li>1204-ap3-phasewait-section: a P3 section finishing while the node holds releases it.</li>
 *   <li>1204-ap3-phasewait-save: the key survives the route file; a plain node writes none and an old node reads off.</li>
 *   <li>1204-ap3-phasewait-command: {@code /ap3 add} takes the word "phase" and a node describes it.</li>
 * </ul>
 */
final class Ap3PhaseWait1204Cases {

    private static final String MAXOR = "com.killer560.hub.maxor.MaxorCrystalsFeature";
    private static final String COMMANDS = "com.killer560.hub.ap3.Ap3Commands";

    private Ap3PhaseWait1204Cases() {
    }

    static void register(Session s) {
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            for (String n : new String[]{"maxor", "section", "save", "command"}) {
                dev.testkit.gametest.Scenario.skipped("1204-ap3-phasewait-" + n, "AP3 is cheat-only (legit jar)");
            }
            return;
        }
        s.test("1204-ap3-phasewait-maxor", Ap3PhaseWait1204Cases::maxor);
        s.test("1204-ap3-phasewait-section", Ap3PhaseWait1204Cases::section);
        s.test("1204-ap3-phasewait-save", Ap3PhaseWait1204Cases::save);
        s.test("1204-ap3-phasewait-command", Ap3PhaseWait1204Cases::command);
    }

    private static void active(Session c, int n) {
        c.server().command("tellraw @a \"" + n + "/2 Energy Crystals are now active!\"");
        c.server().sync(20);
        c.ctx().waitTicks(3);
    }

    private static boolean gated(ClientGameTestContext ctx, Object n) {
        return onClient(ctx, mc -> ModUnderTest.staticCall(EXEC, "leapGateNode") == n);
    }

    private static double z(ClientGameTestContext ctx) {
        return onClient(ctx, mc -> mc.player.getZ());
    }

    /** Steps onto a lane Walk with phaseWait, checks it holds 30 ticks, runs {@code phase}, and checks it then walks. */
    private static void drive(Session c, Runnable phase, String what) {
        ClientGameTestContext ctx = c.ctx();
        double z = Ap3RuntimeTests.lane();
        double ax = LANE_X0 + 10.5;
        Object run = Ap3RuntimeTests.runNode(z);
        Object stop = node("STOP", ax, z, -90f, 0f, 3.0, 3.0);
        Object walk = node("WALK", ax, z, 0f, 0f, 3.0, 3.0);
        set(walk, "phaseWait", true);
        Ap3RuntimeTests.walkIntoRun(c, z, run, stop, walk);
        c.waitUntil("the phase gate to hold on the Walk", mc -> ModUnderTest.staticCall(EXEC, "leapGateNode") == walk, 60);
        double z0 = z(ctx);
        ctx.waitTicks(30);
        c.check(gated(ctx, walk), "the phase gate let go with no phase finished after it");
        c.check(Math.abs(z(ctx) - z0) < 0.05, "the Walk fired while no phase had finished");
        phase.run();
        double zEnd = z0;
        for (int k = 0; k < 80 && zEnd - z0 <= 2.0; k++) {
            ctx.waitTick();
            zEnd = z(ctx);
        }
        c.note(String.format(Locale.ROOT, "after %s: walked %+.2f, gate held %b", what, zEnd - z0, gated(ctx, walk)));
        c.check(zEnd - z0 > 2.0, "the phase Walk did not go after " + what);
    }

    private static void stop(ClientGameTestContext ctx) {
        onClient(ctx, mc -> {
            Ap3RuntimeTests.staticCallStop();
            return null;
        });
    }

    private static void maxor(Session c) {
        ClientGameTestContext ctx = c.ctx();
        onClient(ctx, mc -> ModUnderTest.staticCall(MAXOR, "reset"));
        try {
            active(c, 1); // finished BEFORE he reaches the node: must not release it
            drive(c, () -> active(c, 2), "one 2/2 line after he reached the node");
        } finally {
            stop(ctx);
            onClient(ctx, mc -> ModUnderTest.staticCall(MAXOR, "reset"));
        }
    }

    private static void section(Session c) {
        ClientGameTestContext ctx = c.ctx();
        onClient(ctx, mc -> ModUnderTest.staticCall("com.killer560.hub.secrets.DungeonState", "setRoomSim",
                new Class<?>[]{boolean.class}, new Object[]{true}));
        try {
            Ap3Gates1027Cases.completeThrough(c, 0); // Goldor's line: P3 running, section 1 not done
            drive(c, () -> {
                for (int i = 1; i <= 7; i++) {
                    c.server().command("tellraw @a \"Tester activated a terminal! (" + i + "/7)\"");
                }
                c.server().sync(20);
                ctx.waitTicks(3);
            }, "section 1's last terminal");
        } finally {
            stop(ctx);
            Ap3Gates1027Cases.f7(ctx, false);
        }
    }

    private static Object field(ClientGameTestContext ctx, Object n, String name) {
        return onClient(ctx, mc -> {
            try {
                return n.getClass().getField(name).get(n);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static void save(Session c) {
        ClientGameTestContext ctx = c.ctx();
        Object walk = node("WALK", 0.5, 0.5, 0f, 0f, 3.0, 3.0);
        set(walk, "phaseWait", true);
        Object back = onClient(ctx, mc -> {
            Object json = ModUnderTest.staticCall(Ap3RuntimeTests.STORE, "writeNode", new Class<?>[]{walk.getClass()}, new Object[]{walk});
            c.check(json.toString().contains("\"phaseWait\":true"), "the node file does not carry phaseWait: " + json);
            return ModUnderTest.staticCall(Ap3RuntimeTests.STORE, "readNode", new Class<?>[]{json.getClass(), int.class}, new Object[]{json, 2});
        });
        c.check(Boolean.TRUE.equals(field(ctx, back, "phaseWait")), "phaseWait did not survive the route file");
        Object plain = node("WALK", 0.5, 0.5, 0f, 0f, 3.0, 3.0);
        Object old = onClient(ctx, mc -> {
            Object json = ModUnderTest.staticCall(Ap3RuntimeTests.STORE, "writeNode", new Class<?>[]{plain.getClass()}, new Object[]{plain});
            c.check(!json.toString().contains("phaseWait"), "a node without the suffix writes phaseWait");
            return ModUnderTest.staticCall(Ap3RuntimeTests.STORE, "readNode", new Class<?>[]{json.getClass(), int.class}, new Object[]{json, 2});
        });
        c.check(Boolean.FALSE.equals(field(ctx, old, "phaseWait")), "an old node reads phaseWait on");
    }

    private static void command(Session c) {
        ClientGameTestContext ctx = c.ctx();
        Object spec = onClient(ctx, mc -> {
            try {
                Class<?> type = Class.forName("com.killer560.hub.ap3.Ap3Node$Type");
                Object walk = type.getField("WALK").get(null);
                return Class.forName(COMMANDS).getDeclaredMethod("parseSpec", type, String.class);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        java.lang.reflect.Method m = (java.lang.reflect.Method) spec;
        m.setAccessible(true);
        Object[] r = onClient(ctx, mc -> {
            try {
                Class<?> type = Class.forName("com.killer560.hub.ap3.Ap3Node$Type");
                Object walk = type.getField("WALK").get(null);
                return new Object[]{m.invoke(null, walk, "wait:50 phase"), m.invoke(null, walk, "wait:50")};
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        c.check(r[0] != null && Boolean.TRUE.equals(field(ctx, r[0], "phaseWait")), "/ap3 add walk phase did not set phaseWait");
        c.check(r[1] != null && Boolean.FALSE.equals(field(ctx, r[1], "phaseWait")), "a command without the word set phaseWait");
        Object walk = node("WALK", 0.5, 0.5, 0f, 0f, 3.0, 3.0);
        set(walk, "phaseWait", true);
        String text = onClient(ctx, mc -> {
            try {
                return String.valueOf(walk.getClass().getMethod("describe").invoke(walk));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        c.check(text.contains(" phase"), "the node text does not show the suffix: " + text);
    }
}
