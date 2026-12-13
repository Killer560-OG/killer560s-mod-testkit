package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.Ap3RuntimeTests.EXEC;
import static dev.testkit.gametest.Ap3RuntimeTests.lane;
import static dev.testkit.gametest.Ap3RuntimeTests.onClient;
import static dev.testkit.gametest.Ap3RuntimeTests.runNode;
import static dev.testkit.gametest.Ap3RuntimeTests.walkIntoRun;

/**
 * Mod answers-ap3jump-1212 (killer560 12-12, option A): AP3 cancels its route on an 8+ block jump only when it was his
 * own teleport. A server lagback onto a spot he stood on seconds ago is reported and the route carries on; a jump to a
 * new spot (a leap, an etherwarp, a boss teleport) still stops it as before.
 */
final class Ap3Lagback1212Cases {

    private Ap3Lagback1212Cases() {
    }

    static void register(Session s) {
        if (!Ap3Crystal1109Cases.cheatBuild()) { // AP3 does not run on a legit jar
            Scenario.skipped("1212-ap3-lagback-carries-on", "AP3 is cheat-only (legit jar)");
            Scenario.skipped("1212-ap3-bigjump-new-spot-stops", "AP3 is cheat-only (legit jar)");
            return;
        }
        s.testExpectingFlags("1212-ap3-lagback-carries-on", c -> jump(c, true));
        s.testExpectingFlags("1212-ap3-bigjump-new-spot-stops", c -> jump(c, false));
    }

    /** Runs 9+ blocks down a lane, then the server moves him 9+ blocks: back onto where the run began, or ahead. */
    private static void jump(Session c, boolean back) {
        ClientGameTestContext ctx = c.ctx();
        try {
            double z = lane();
            walkIntoRun(c, z, runNode(z));
            double[] p0 = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
            double x = p0[0];
            for (int i = 0; i < 50 && x - p0[0] < 9.0; i++) {
                ctx.waitTick();
                x = onClient(ctx, mc -> mc.player.getX());
            }
            if (x - p0[0] < 9.0) {
                throw new AssertionError(String.format(Locale.ROOT, "AP3's run went only %.2f blocks - no 8+ jump to test", x - p0[0]));
            }
            long mark = LogTap.mark();
            double tx = back ? p0[0] : x + 9.0;
            c.server().command(String.format(Locale.ROOT, "tp @p %.5f %.5f %.5f", tx, p0[1], p0[2]));
            boolean landed = false;
            for (int i = 0; i < 20 && !landed; i++) {
                ctx.waitTick();
                landed = onClient(ctx, mc -> Math.abs(mc.player.getX() - tx) < 0.6);
            }
            ctx.waitTicks(5);
            boolean running = onClient(ctx, mc -> (Boolean) ModUnderTest.staticCall(EXEC, "isRunning"));
            double after = onClient(ctx, mc -> mc.player.getX());
            List<String> log = LogTap.since(mark);
            boolean lagLine = log.stream().anyMatch(s -> s.contains("server lagback, carrying on"));
            c.note(String.format(Locale.ROOT, "%s: ran %.2f, landed=%s, running after=%s, moved %.2f since the jump, lagback line=%s",
                    back ? "lagback" : "new spot", x - p0[0], landed, running, after - tx, lagLine));
            if (!landed) {
                throw new AssertionError("the server move never reached the client - the case proves nothing");
            }
            if (back && (!running || !lagLine || after - tx < 0.5)) {
                throw new AssertionError("a lagback onto his own recent spot stopped AP3 (running=" + running
                        + ", lagback line=" + lagLine + String.format(Locale.ROOT, ", moved %.2f)", after - tx));
            }
            if (!back && (running || lagLine)) {
                throw new AssertionError("a 9-block jump to a new spot must still stop AP3 (running=" + running
                        + ", lagback line=" + lagLine + ")");
            }
        } finally {
            onClient(ctx, mc -> {
                ModUnderTest.staticCall(EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"test end"});
                return null;
            });
        }
    }
}
