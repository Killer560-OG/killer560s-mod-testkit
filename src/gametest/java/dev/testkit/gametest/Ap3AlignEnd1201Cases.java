package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.Ap3RuntimeTests.LANE_X0;
import static dev.testkit.gametest.Ap3RuntimeTests.node;
import static dev.testkit.gametest.Ap3RuntimeTests.onClient;

/**
 * mod ap3-eeend-jitter-1201 - killer560's 2026-12-01 EE3 end (14:57:24 and 14:59:41): his RUN stretch ended in RUN #116,
 * whose box he crossed while Fast Align #118 (entered through its 2x2 box) owned movement. #116 stayed queued, fired when
 * the align landed, and its walk (steered back at the align point) threw him back and forth 0.5 blocks every tick.
 * 1201-ap3-align-end-still: the chain ends on the align; for 20 ticks after it lands nothing may move him, press a key or
 * turn the camera. 1201-ap3-align-end-s3: his merged route, where two STOPWATCHes and the S3 RUNs follow the align; the
 * S3 RUN on the align point must drive (+x), never the RUN crossed on the way in (+z).
 */
final class Ap3AlignEnd1201Cases {

    private Ap3AlignEnd1201Cases() {
    }

    static void register(Session s) {
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            Scenario.skipped("1201-ap3-align-end-still", "AP3 is cheat-only (legit jar)");
            Scenario.skipped("1201-ap3-align-end-s3", "AP3 is cheat-only (legit jar)");
            return;
        }
        s.test("1201-ap3-align-end-still", c -> run(c, false));
        s.test("1201-ap3-align-end-s3", c -> run(c, true));
    }

    private static Object execField(String name) {
        return dev.testkit.gametest.mod.Mod.field("ap3.Ap3Executor", name);
    }

    private static void speed(Session c, double v) {
        c.server().command(String.format(Locale.ROOT, "attribute @p minecraft:movement_speed base set %.2f", v));
        c.server().sync(20);
    }

    private static Object named(Object n, String name) {
        Ap3RuntimeTests.set(n, "name", name);
        return n;
    }

    private static void run(Session c, boolean s3) {
        ClientGameTestContext ctx = c.ctx();
        double z = Ap3RuntimeTests.lane();
        double tx = LANE_X0 + 10.5;
        speed(c, 0.2);
        long mark = LogTap.mark();
        try {
            Object run1 = node("RUN", LANE_X0 + 3.0, z, -90f, 0f, 2.0, 2.0);
            Object run2 = node("RUN", LANE_X0 + 6.5, z, -90f, 0f, 2.0, 2.0);
            // His RUN #116: inside the align's 2x2 box, short of its point, heading off the line (+z here). The align
            // paths pass x 9.84 / 10.15 or 9.59 / 10.01 (1116-ap3-mover-queued-in-align), so x 9.7..10.3 is crossed.
            Object stale = node("RUN", tx - 0.5, z, 0f, 0f, 1.2, 0.6);
            Object swEe3 = named(node("STOPWATCH", tx, z, 0f, 0f, 2.0, 2.0), "ee3");
            Object align = node("FAST_ALIGN", tx, z, 0f, 0f, 2.0, 2.0);
            Object s3Run = null;
            if (s3) {
                Object swS3 = named(node("STOPWATCH", tx, z, 0f, 0f, 1.0, 1.0), "s3");
                s3Run = node("RUN", tx, z, -90f, 0f, 0.6, 0.6);
                Object s3Run2 = node("RUN", tx + 4.0, z, -90f, 0f, 0.6, 0.6);
                Ap3RuntimeTests.walkIntoRun(c, z, run1, run2, stale, swEe3, swS3, align, s3Run, s3Run2);
            } else {
                Ap3RuntimeTests.walkIntoRun(c, z, run1, run2, stale, swEe3, align);
            }
            boolean alignSeen = false;
            boolean staleQueued = false;
            int alignEnd = -1;
            StringBuilder trace = new StringBuilder();
            for (int t = 0; t < 200; t++) {
                ctx.waitTick();
                Object[] r = onClient(ctx, mc -> {
                    List<?> q = (List<?>) execField("queue");
                    return new Object[]{execField("activeNode") == align, q.contains(stale),
                            mc.player.getX(), mc.player.getZ()};
                });
                if ((Boolean) r[0]) {
                    alignSeen = true;
                    staleQueued |= (Boolean) r[1];
                    trace.append(String.format(Locale.ROOT, " (%.3f,%.3f q=%s)", r[2], r[3], r[1]));
                } else if (alignSeen) {
                    alignEnd = t;
                    break;
                }
            }
            if (!alignSeen) {
                throw new AssertionError("the Fast Align never ran - nothing was tested");
            }
            if (!staleQueued) {
                throw new AssertionError("the RUN short of the align point was never queued during the align - the case did"
                        + " not rebuild the 12-01 run; nothing was tested; align ticks:" + trace);
            }
            if (alignEnd < 0) {
                throw new AssertionError("the align never ended in 200 ticks");
            }
            c.note("align ticks:" + trace);
            if (s3) {
                checkS3(c, stale, s3Run);
            } else {
                checkStill(c, stale);
            }
            int drops = 0;
            for (String l : LogTap.since(mark)) {
                if (l.contains("dropped: crossed on the way into align")) {
                    drops++;
                }
            }
            c.note("drop lines: " + drops);
            if (drops == 0) {
                throw new AssertionError("no log line says the RUN crossed on the way into the align was dropped");
            }
        } finally {
            onClient(ctx, mc -> {
                Ap3RuntimeTests.staticCallStop();
                return null;
            });
            speed(c, 0.1);
        }
    }

    /** Chain end: 20 ticks of no key, no turn and no movement. */
    private static void checkStill(Session c, Object stale) {
        ClientGameTestContext ctx = c.ctx();
        double[] at = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getZ(), mc.player.getYRot()});
        double worst = 0;
        // The camera planner hands his own view back after an align (a bounded glide, 30 degrees a tick in the 12-01 run of
        // this case: -161.6, -131.6, -101.6, -90): allowed, but only one way and settled by tick 5. A flip (the 12-01 bug
        // went 106.88 / 16.88 every tick) or any turn after that fails.
        double[] yaws = new double[20];
        int keyTicks = 0;
        boolean staleHeld = false;
        StringBuilder trace = new StringBuilder();
        for (int t = 0; t < 20; t++) {
            ctx.waitTick();
            Object[] r = onClient(ctx, mc -> {
                var k = mc.player.input.keyPresses;
                return new Object[]{mc.player.getX(), mc.player.getZ(), (double) mc.player.getYRot(),
                        k.forward() || k.backward() || k.left() || k.right() || k.jump() || k.sprint(),
                        execField("holdNode") == stale && execField("holdDir") != null, String.valueOf(k)};
            });
            double d = Math.hypot((Double) r[0] - at[0], (Double) r[1] - at[1]);
            worst = Math.max(worst, d);
            yaws[t] = (Double) r[2];
            if ((Boolean) r[3]) {
                keyTicks++;
            }
            staleHeld |= (Boolean) r[4];
            if (t < 6) {
                trace.append(String.format(Locale.ROOT, " t%d (%.3f,%.3f yaw %.2f %s)", t, r[0], r[1], r[2], r[5]));
            }
        }
        double worstYaw = 0;
        for (int t = 6; t < 20; t++) {
            worstYaw = Math.max(worstYaw, Math.abs(yaws[t] - yaws[5]));
        }
        int reversals = 0;
        double lastStep = yaws[0] - at[2];
        for (int t = 1; t < 6; t++) {
            double step = yaws[t] - yaws[t - 1];
            if (Math.abs(step) > 0.01 && Math.abs(lastStep) > 0.01 && Math.signum(step) != Math.signum(lastStep)) {
                reversals++;
            }
            if (Math.abs(step) > 0.01) {
                lastStep = step;
            }
        }
        c.note(String.format(Locale.ROOT, "after the align: moved up to %.4f, yaw turned %.2f after tick 5, %d reversal(s) before, key ticks %d, stale RUN held %b;%s",
                worst, worstYaw, reversals, keyTicks, staleHeld, trace));
        if (staleHeld) {
            throw new AssertionError("the RUN crossed on the way into the align drove after it (the 12-01 back and forth)");
        }
        if (keyTicks > 0 || worst > 0.01 || worstYaw > 0.5 || reversals > 0) {
            throw new AssertionError(String.format(Locale.ROOT, "he did not stay still after the chain's last align:"
                    + " moved %.4f, yaw turned %.2f after tick 5, %d yaw reversal(s), %d tick(s) with keys", worst, worstYaw,
                    reversals, keyTicks));
        }
    }

    /** S3 follows: the RUN on the align point drives +x; the one crossed on the way in never holds. */
    private static void checkS3(Session c, Object stale, Object s3Run) {
        ClientGameTestContext ctx = c.ctx();
        double[] at = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getZ()});
        boolean staleHeld = false;
        Object firstHold = null;
        for (int t = 0; t < 10; t++) {
            ctx.waitTick();
            Object h = onClient(ctx, mc -> execField("holdDir") != null ? execField("holdNode") : null);
            staleHeld |= h == stale;
            if (firstHold == null) {
                firstHold = h;
            }
        }
        double[] end = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getZ()});
        double dx = end[0] - at[0];
        double dz = end[1] - at[1];
        c.note(String.format(Locale.ROOT, "after the align: first hold %s, stale RUN held %b, moved dx %.2f dz %.2f in 10 ticks",
                firstHold == s3Run ? "the S3 RUN" : firstHold == stale ? "the stale RUN" : String.valueOf(firstHold),
                staleHeld, dx, dz));
        if (staleHeld) {
            throw new AssertionError("the RUN crossed on the way into the align drove after it, not the S3 RUN");
        }
        if (firstHold != s3Run) {
            throw new AssertionError("the S3 RUN on the align point did not drive after the align: held " + firstHold);
        }
        if (dx < 1.0 || Math.abs(dz) > 0.5) {
            throw new AssertionError(String.format(Locale.ROOT, "he did not run the S3 RUN's +x heading: dx %.2f dz %.2f", dx, dz));
        }
    }
}
