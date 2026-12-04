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
            return;
        }
        s.test("1204-ap3-crystalgate-holds", c -> hold(c, false));
        s.test("1204-ap3-crystalgate-entity", c -> hold(c, true));
    }

    private static void line(Session c, int n) {
        c.server().command("tellraw @a \"" + n + "/2 Energy Crystals are now active!\"");
        c.server().sync(20);
        c.ctx().waitTicks(3);
    }

    private static void clear(ClientGameTestContext ctx) {
        onClient(ctx, mc -> ModUnderTest.staticCall(MAXOR, "reset"));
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
}
