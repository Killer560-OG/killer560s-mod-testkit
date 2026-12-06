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
 * ap3crystalgate-1204: a node held by crystals:<n> keeps him on its pad. An align whose box he is standing in must not
 * walk him off while the gate holds, and an End Crystal entity appearing next to him is not a placement.
 * <ul>
 *   <li>1204-ap3-crystalgate-holds: gate on a Run with crystals:2 plus a Fast Align 1 block ahead: after one "2/2" line
 *       (one phase of two) he has not moved and the gate still holds; the second "2/2" releases it and the align then runs.</li>
 *   <li>1204-ap3-crystalgate-entity: End Crystals summoned beside him change nothing: the gate holds and he stays put.</li>
 * </ul>
 */
final class Ap3CrystalGate1204Cases {

    private static final String MAXOR = "com.killer560.hub.maxor.MaxorCrystalsFeature";

    private Ap3CrystalGate1204Cases() {
    }

    static void register(Session s) {
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            dev.testkit.gametest.Scenario.skipped("1204-ap3-crystalgate-holds", "AP3 is cheat-only (legit jar)");
            dev.testkit.gametest.Scenario.skipped("1204-ap3-crystalgate-entity", "AP3 is cheat-only (legit jar)");
            dev.testkit.gametest.Scenario.skipped("1204-ap3-crystalgate-292", "AP3 is cheat-only (legit jar)");
            dev.testkit.gametest.Scenario.skipped("1204-ap3-fwdback", "AP3 is cheat-only (legit jar)");
            dev.testkit.gametest.Scenario.skipped("1204-ap3-fwdback-hands", "AP3 is cheat-only (legit jar)");
            return;
        }
        s.test("1204-ap3-crystalgate-holds", c -> hold(c, false));
        s.test("1204-ap3-crystalgate-entity", c -> hold(c, true));
        s.test("1204-ap3-crystalgate-292", Ap3CrystalGate1204Cases::his292);
        s.test("1204-ap3-fwdback", c -> fwdBack(c, false));
        s.test("1204-ap3-fwdback-hands", c -> fwdBack(c, true));
    }

    private static void line(Session c, int n) {
        c.server().command("tellraw @a \"" + n + "/2 Energy Crystals are now active!\"");
        c.server().sync(20);
        c.ctx().waitTicks(3);
    }

    private static void clear(ClientGameTestContext ctx) {
        onClient(ctx, mc -> ModUnderTest.staticCall(MAXOR, "reset"));
    }

    /** The node waits in the executor's queue (render thread only). */
    private static boolean queued(Object node) {
        try {
            java.lang.reflect.Field f = Class.forName(EXEC).getDeclaredField("queue");
            f.setAccessible(true);
            for (Object q : (java.util.List<?>) f.get(null)) {
                if (q == node) {
                    return true;
                }
            }
            return false;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot read Ap3Executor.queue", e);
        }
    }

    private static double[] pos(ClientGameTestContext ctx) {
        return onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getZ()});
    }

    private static void hold(Session c, boolean entityOnly) {
        ClientGameTestContext ctx = c.ctx();
        double z = Ap3RuntimeTests.lane();
        double ax = LANE_X0 + 10.5;
        double alignX = ax + 1.0;
        clear(ctx);
        try {
            Object run = Ap3RuntimeTests.runNode(z);
            Object stop = node("STOP", ax, z, -90f, 0f, 3.0, 3.0);
            Object gated = node("WALK", ax, z, 0f, 0f, 3.0, 3.0);
            set(gated, "crystalWait", 2);
            Object align = node("FAST_ALIGN", alignX, z, 0f, 0f, 3.0, 3.0);
            Ap3RuntimeTests.walkIntoRun(c, z, run, stop, gated, align);
            c.waitUntil("the crystal gate to hold on the Walk", mc -> ModUnderTest.staticCall(EXEC, "leapGateNode") == gated, 60);
            ctx.waitTicks(4);
            double[] p0 = pos(ctx);
            c.note(String.format(Locale.ROOT, "gate reached at x %.3f (align point %.3f)", p0[0], alignX));
            if (entityOnly) {
                for (int k = 0; k < 3; k++) {
                    c.server().command(String.format(Locale.ROOT,
                            "summon minecraft:end_crystal %.2f %d %.2f {ShowBottom:0b}", p0[0] + 1.0 + k, Ap3RuntimeTests.FLOOR + 1, p0[1]));
                }
                c.server().sync(20);
                ctx.waitTicks(25);
            } else {
                line(c, 1);
                ctx.waitTicks(10);
                line(c, 2);
                ctx.waitTicks(20);
            }
            double[] p1 = pos(ctx);
            boolean held = onClient(ctx, mc -> ModUnderTest.staticCall(EXEC, "leapGateNode") == gated);
            double moved = Math.hypot(p1[0] - p0[0], p1[1] - p0[1]);
            c.note(String.format(Locale.ROOT, "after %s: gate still on the Walk %s, moved %.3f, x %.3f",
                    entityOnly ? "3 End Crystal entities beside him" : "one 2/2 line (phase 1 of 2)", held, moved, p1[0]));
            c.check(held, "the crystal gate let go (" + (entityOnly ? "an End Crystal entity" : "one phase of two") + " counted)");
            c.check(moved < 0.05, String.format(Locale.ROOT, "the route moved him %.3f blocks off the pad while the gate held", moved));
            if (entityOnly) {
                return;
            }
            line(c, 1);
            ctx.waitTicks(8);
            line(c, 2);
            c.waitUntil("the gate to release on the second 2/2", mc -> ModUnderTest.staticCall(EXEC, "leapGateNode") == null, 20);
            double endX = p1[0];
            for (int k = 0; k < 60 && Math.abs(endX - alignX) > 0.05; k++) {
                ctx.waitTick();
                endX = pos(ctx)[0];
            }
            c.note(String.format(Locale.ROOT, "after phase 2: x %.3f (align point %.3f)", endX, alignX));
            c.check(Math.abs(endX - alignX) <= 0.05, "the align behind the gate never ran after the release");
        } finally {
            onClient(ctx, mc -> {
                Ap3RuntimeTests.staticCallStop();
                return null;
            });
            clear(ctx);
        }
    }

    /**
     * overnight-crystalgate (killer560 12-03: "why does my 292 run node keep running without crystals being placed, it needs
     * to wait on 2"): his Brute Combined crystal pad (a Run, 0.5 wide, crystals:2), a Fast Align behind it with
     * a Run on it, and the five Run nodes behind the pad (his #289-#293), shifted onto the lane. The gate itself stops
     * him (a Stop ahead of the pad would park him short of a 0.5 box). No crystal is placed. The Fast Align's box is then
     * widened over the spot he waits on (a step of his own would stop the route, and a box he runs into fires ahead of the
     * pad), so the align is queued behind the gate, checked in the executor's queue, and it must not walk him on; one 2/2
     * line is one phase of two and holds too; the second releases and the route runs on.
     */
    private static void his292(Session c) {
        ClientGameTestContext ctx = c.ctx();
        double z = Ap3RuntimeTests.lane();
        double px = LANE_X0 + 10.5;
        double sx = px - 51.8, sz = z - 40.8;
        clear(ctx);
        try {
            Object run = Ap3RuntimeTests.runNode(z);
            Object pad = node("RUN", px, z, -33.75f, 0f, 0.5, 0.5);
            set(pad, "crystalWait", 2);
            double[][] after = {{52.2285, 41.4516, -22.5}, {52.7686, 42.5232, -28.5}, {53.4331, 43.7954, -22.5},
                    {54.0944, 45.2106, -11.25}, {54.6078, 46.7484, -12.75}};
            double alignX = px + 2.5;
            Object align = node("FAST_ALIGN", alignX, z, 0f, 0f, 1.0, 1.0);
            Object onAlign = node("RUN", alignX, z, -90f, 0f, 0.6, 0.6);
            java.util.List<Object> rest = new java.util.ArrayList<>(java.util.List.of(pad, align, onAlign));
            for (double[] r : after) {
                rest.add(node("RUN", r[0] + sx, r[1] + sz, (float) r[2], 0f, 0.6, 0.6));
            }
            Ap3RuntimeTests.walkIntoRun(c, z, run, rest.toArray());
            c.waitUntil("the crystal gate to hold on his pad", mc -> ModUnderTest.staticCall(EXEC, "leapGateNode") == pad, 60);
            ctx.waitTicks(10);
            double[] rest0 = pos(ctx);
            c.check(Math.abs(rest0[0] - px) < 0.75, String.format(Locale.ROOT, "the gate did not stop him at the pad (x %.3f, pad %.3f)", rest0[0], px));
            onClient(ctx, mc -> {
                set(align, "length", 6.0);
                set(align, "width", 6.0);
                return null;
            });
            ctx.waitTicks(3);
            c.check(onClient(ctx, mc -> Ap3RuntimeTests.contains(align, mc.player.position())),
                    "he is not in the widened Fast Align's box: nothing below would mean anything");
            double[] p0 = pos(ctx);
            c.note(String.format(Locale.ROOT, "gate stopped him at x %.3f (pad %.3f); the Fast Align (point %.3f) now holds him in its box",
                    rest0[0], px, alignX));
            ctx.waitTicks(100);
            double[] p1 = pos(ctx);
            boolean held = onClient(ctx, mc -> ModUnderTest.staticCall(EXEC, "leapGateNode") == pad);
            double moved = Math.hypot(p1[0] - p0[0], p1[1] - p0[1]);
            c.note(String.format(Locale.ROOT, "no crystal placed, 100 ticks with the Fast Align waiting: gate held %s, moved %.3f", held, moved));
            c.check(held, "the crystal gate let go with no crystal placed");
            c.check(moved < 0.05, String.format(Locale.ROOT, "the Fast Align and Run nodes behind the gate moved him %.3f blocks with no crystal placed", moved));
            c.check(Math.abs(p1[0] - alignX) > 0.5, String.format(Locale.ROOT, "the Fast Align behind the gate put him on its point (x %.3f) with no crystal placed", p1[0]));
            c.check(onClient(ctx, mc -> queued(align)), "the Fast Align never fired behind the gate: the hold above proved nothing");
            line(c, 1);
            ctx.waitTicks(20);
            boolean held1 = onClient(ctx, mc -> ModUnderTest.staticCall(EXEC, "leapGateNode") == pad);
            c.check(held1, "the gate let go after ONE phase of two");
            c.check(Math.hypot(pos(ctx)[0] - p0[0], pos(ctx)[1] - p0[1]) < 0.05, "he ran on after ONE phase of two");
            line(c, 2);
            ctx.waitTicks(4);
            line(c, 1);
            ctx.waitTicks(4);
            line(c, 2);
            c.waitUntil("the gate to release on the second phase", mc -> ModUnderTest.staticCall(EXEC, "leapGateNode") == null, 20);
            double far = 0;
            for (int k = 0; k < 80 && far < 2.0; k++) {
                ctx.waitTick();
                double[] q = pos(ctx);
                far = Math.hypot(q[0] - p0[0], q[1] - p0[1]);
            }
            c.note(String.format(Locale.ROOT, "after two phases he ran %.2f blocks on", far));
            c.check(far >= 2.0, "the route never ran on after both phases were done");
        } finally {
            onClient(ctx, mc -> {
                Ap3RuntimeTests.staticCallStop();
                return null;
            });
            clear(ctx);
        }
    }

    /**
     * ap3fwdback-1204 (killer560's route 3 start): Fast Align A and a stopwatch-less pad, Run G (crystals:2) on the same
     * spot, Fast Align B 1.5 blocks ahead (wait 100 ms), Run C on B. He clicks the wait away, runs ahead, B aligns him,
     * and then C must run: no node behind him may pull him back to the pad (A fired from 1.5 blocks out and C was lost).
     */
    private static void fwdBack(Session c, boolean hands) {
        ClientGameTestContext ctx = c.ctx();
        double z = Ap3RuntimeTests.lane();
        double px = LANE_X0 + 10.5, bx = px + 1.5;
        clear(ctx);
        try {
            Object a = node("FAST_ALIGN", px, z, 0f, 0f, 1.0, 1.0);
            Object g = node("RUN", px, z, -90f, 0f, 0.5, 0.5);
            set(g, "crystalWait", 2);
            Object b = node("FAST_ALIGN", bx, z, 0f, 0f, 1.0, 1.0);
            set(b, "waitAfterMs", 100);
            Object run = node("RUN", bx, z, -11.25f, 0f, 0.6, 0.6);
            onClient(ctx, mc -> {
                ModUnderTest.staticCall(EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"test lane"});
                ModUnderTest.staticCall(Ap3RuntimeTests.FEATURE, "setForceDungeon", new Class<?>[]{boolean.class}, new Object[]{true});
                Ap3RuntimeTests.setChain();
                return null;
            });
            c.server().command("kill @e[type=item]");
            c.server().command("item replace entity @p hotbar.0 with minecraft:air");
            Ap3RuntimeTests.jumpTo(c, LANE_X0 + 0.5, Ap3RuntimeTests.FLOOR + 1, z, "-90 0", LANE_X0 - 8, LANE_X0 + 48 + 8);
            c.server().command("effect give @p minecraft:speed 999 1 true"); // his speed: about 0.4 blocks a tick in a run
            ctx.waitTicks(5);
            // his real neighbors (Brute Combined #245-#247 before the pad, #291-#294 after route 3's start), shifted onto the lane
            double sx = px - 51.8, sz = z - 40.8;
            double[][] around = {{49.6984, 42.5491, 168.75}, {50.0288, 42.0157, -123.75}, {50.8577, 41.2912, -120.75}};
            double[][] after = {{53.4522, 41.565, -22.5}, {53.8339, 42.7033, 0}, {54.0423, 44.1048, 22.5}, {53.8576, 45.5906, -33.75}};
            java.util.List<Object> chain = new java.util.ArrayList<>();
            for (double[] r : around) {
                chain.add(node("RUN", r[0] + sx, r[1] + sz, (float) r[2], 0f, 0.6, 0.6));
            }
            Object watch = node("STOPWATCH", px, z, 0f, 0f, 1.0, 1.0);
            chain.addAll(java.util.List.of(a, watch, g, b, run));
            for (double[] r : after) {
                chain.add(node("RUN", r[0] + sx, r[1] + sz, (float) r[2], 0f, 0.6, 0.6));
            }
            Object[] all = chain.toArray();
            onClient(ctx, mc -> {
                Ap3RuntimeTests.setChain(all);
                return null;
            });
            ctx.waitTicks(2);
            ctx.getInput().holdKey(o -> o.keyUp);
            for (int i = 0; i < 80 && !onClient(ctx, mc -> Ap3RuntimeTests.contains(a, mc.player.position())); i++) {
                ctx.waitTick();
            }
            ctx.getInput().releaseKey(o -> o.keyUp); // hands off in the first align's box: it aligns him, then the gate engages
            c.waitUntil("the crystal gate to hold on the pad", mc -> ModUnderTest.staticCall(EXEC, "leapGateNode") == g, 60);
            c.check(onClient(ctx, mc -> ModUnderTest.staticCall(EXEC, "leapGateNode") == g), "the crystal gate never held on the pad");
            ctx.waitTicks(20);
            double[] p0 = pos(ctx);
            c.check(Math.abs(p0[0] - px) < 0.3, String.format(Locale.ROOT, "he left the pad while the gate held (x %.3f)", p0[0]));
            ctx.getInput().pressKey(o -> o.keyAttack);
            ctx.waitTicks(2);
            ctx.getInput().releaseKey(o -> o.keyAttack);
            if (hands) {
                ctx.getInput().holdKey(o -> o.keyUp); // he walks along with W held while the route moves him
            }
            double maxX = p0[0], zEnd = z;
            double[] last = p0;
            boolean regated = false;
            for (int t = 0; t < 120; t++) {
                ctx.waitTick();
                last = pos(ctx);
                if (hands && t == 25) {
                    ctx.getInput().releaseKey(o -> o.keyUp);
                }
                maxX = Math.max(maxX, last[0]);
                regated |= t > 5 && onClient(ctx, mc -> ModUnderTest.staticCall(EXEC, "leapGateNode") == g);
            }
            c.note(String.format(Locale.ROOT, "after the click: max x %.3f (B at %.3f), end (%.3f, %.3f), pad %.3f, gate held again %b",
                    maxX, bx, last[0], last[1], px, regated));
            c.check(maxX > bx - 0.3, "he never ran ahead to the second align");
            c.check(Math.hypot(last[0] - px, last[1] - z) > 2.5,
                    String.format(Locale.ROOT, "he ended %.2f blocks from the pad: pulled back, the Run behind the second align never ran",
                            Math.hypot(last[0] - px, last[1] - z)));
            c.check(!regated, "the crystal gate held again after the click skipped it");
        } finally {
            c.server().command("effect clear @p minecraft:speed");
            onClient(ctx, mc -> {
                Ap3RuntimeTests.staticCallStop();
                return null;
            });
            clear(ctx);
        }
    }
}
