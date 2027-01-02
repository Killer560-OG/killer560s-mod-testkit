package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.Ap3RuntimeTests.LANE_X0;
import static dev.testkit.gametest.Ap3RuntimeTests.node;
import static dev.testkit.gametest.Ap3RuntimeTests.onClient;
import static dev.testkit.gametest.Ap3RuntimeTests.set;
import static dev.testkit.gametest.SimKit.logSince;

/**
 * mod ap3-blink-1026 - AP3's Blink Charge and Blink Release nodes, in the 63-ap3 session's lanes (cheat jar, GrimAC on;
 * Session.test fails any flag). killer560, 2026-10-26: "add a blink node to ap3. there should be a /ap3 add blinkcharge and
 * /ap3 add blinkrelease. for both if i do /ap3 add blinkcharge 3 it should charge 3 packets while frozen then
 * /blinkrelease 3 would release 3. if no number have it go to the max. it should freeze on that node though for the
 * charge".
 *
 * <p>Every case: a RUN carries him (+x) into a Blink Charge box that also holds a second RUN (it takes over once the
 * charge is done), then on into Blink Release boxes, then a Stop. His real keys are read (no key hooks): the Charge key is
 * unbound in some cases and bound (never pressed) in others, so the nodes are shown to work either way.
 * <ul>
 *   <li>1026-ap3-blink-3: charge 3, release 3. Exactly 3 banked (never more), he stood still on the node while it banked,
 *       one shot of exactly 3 ticks, and the shot moved him 3 times the step he was making each tick just before it
 *       (within 3%), along +x; the server agrees where he ends up; no shot set back.</li>
 *   <li>1026-ap3-blink-max: charge with no number banks the Charge Ticks setting (20); release with no number fires all 20.</li>
 *   <li>1026-ap3-blink-split: charge 10, release 4, release 6: two shots, 4 then 6 ticks, the bank 6 between them and the
 *       charge over after; a third release with nothing banked fires nothing and says why.</li>
 *   <li>1225-ap3-blink-split-stall: the same with a silent server just before the first release: he waits on its node.</li>
 *   <li>1026-ap3-blink-off: Blink switched off: see Ap3BlinkOff1109Cases (the nodes are invisible).</li>
 * </ul>
 */
final class Ap3Blink1026Cases {

    private static final String CHARGE = "blink.BlinkCharge";
    private static final String CFG = "blink.BlinkConfig";
    private static final String EXEC_SHORT = "ap3.Ap3Executor";
    private static final int KEY_V = 86;

    private Ap3Blink1026Cases() {
    }

    static void register(Session s) {
        s.test("1026-ap3-blink-3", c -> chargeRelease(c, 3, new int[]{3}, false));
        s.test("1026-ap3-blink-max", c -> chargeRelease(c, 0, new int[]{0}, true));
        // blinkbreak-1205: on Hypixel (forced) a charge node of 20, and one with no number at Charge Ticks 20, bank 18.
        s.test("1205-ap3-blink-hypcap-20", c -> hypCap(c, 20));
        s.test("1205-ap3-blink-hypcap-max", c -> hypCap(c, 0));
        s.test("1026-ap3-blink-split", c -> chargeRelease(c, 10, new int[]{4, 6}, true));
        // The connection goes silent for 750 ms just before the first release: AP3 must hold him on its node until the
        // bank is covered again. Longer than any gap Charge takes for jitter (400 ms). It starts ~500 ms before he gets there
        // and must still be on then: a burst of late pings covers the bank at once.
        s.test("1225-ap3-blink-split-stall", c -> chargeRelease(c, 6, new int[]{2, 4}, true, 750L));
        // 1026-ap3-blink-off: Blink off now makes the node invisible (killer560 2026-11-09), see Ap3BlinkOff1109Cases.
        s.test("1026-ap3-blink-off", c -> Ap3BlinkOff1109Cases.run(c));
        // killer560, 2026-10-27: "the blink should always be saved through leaps and teleports and stuff like that"; the
        // next shot must draw no flag (killer560 2026-11-11: a kept-teleport flag is a bug to fix).
        s.test("1026-ap3-blink-leap", Ap3Blink1026Cases::chargeLeapRelease);
        s.test("1201-ap3-blink-leap-end", c -> chargeStopNothingHeld(c, "you leapt"));
        s.test("1201-ap3-blink-chain-end", c -> chargeStopNothingHeld(c, "the chain is done"));
        // killer560, 2026-10-27 (field report): "if I teleport to someone up there (a leap) that's when it tends to fail".
        // Charge 20, leap, and the release right away (his S2: the release node is where the leap lands) or a little later:
        // the shot must fire all 20, the server must follow the whole shot, and GrimAC must say nothing.
        s.test("1027-ap3-blink-leap-now", c -> leapThenRelease(c, 0));
        s.test("1027-ap3-blink-leap-10", c -> leapThenRelease(c, 10));
        s.test("1027-ap3-blink-leap-40", c -> leapThenRelease(c, 40));
        s.test("1027-ap3-blink-leap-route", Ap3Blink1026Cases::leapRoute);
    }

    /**
     * 1027-ap3-blink-leap-route: the whole AP3 route - Blink Charge 20, a leap (AP3 stops), then a new chain where the
     * leap landed: Run, Blink Release (all), Run, Stop. The lane's own teleport lands ~150 ms after the leap, so that
     * confirm's batch covers only a few ticks and the bank is cut to them (blinktp-1111; keeping more draws Timer); the
     * release fires what the bank holds along the run, the server follows all of it, GrimAC silent.
     */
    private static void leapRoute(Session c) {
        ClientGameTestContext ctx = c.ctx();
        double z = Ap3RuntimeTests.lane();
        c.server().command("attribute @p minecraft:movement_speed base set 0.10");
        c.server().sync(20);
        boolean gate = onClient(ctx, mc -> {
            Mod.staticCall("blink.BlinkFeature", "end", "test setup");
            Mod.staticCall(CHARGE, "reset", "test setup");
            boolean g = (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled");
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            Mod.setField("blink.BlinkFeature", "keyHeldForTest", null);
            Mod.setField(CHARGE, "keyHeldForTest", null);
            Mod.set(CFG, "setEnabled", true);
            Mod.set(CFG, "setChargeMode", Mod.enumValue(CFG + "$Mode", "TOGGLE"));
            Mod.set(CFG, "setChargeTicks", 20);
            Mod.set(CFG, "setChargeKeyCode", -1);
            Mod.set(CFG, "setChatMessages", false);
            return g;
        });
        long mark = LogTap.mark();
        try {
            double cx = LANE_X0 + 10.5;
            Object run = Ap3RuntimeTests.runNode(z);
            Object charge = node("BLINK_CHARGE", cx, z, 0f, 0f, 2.0, 2.0);
            set(charge, "blinkTicks", 20);
            Object hold = node("BLINK_CHARGE", cx + 30, z, 0f, 0f, 2.0, 2.0);
            Ap3RuntimeTests.walkIntoRun(c, z, run, charge, node("RUN", cx, z, -90f, 0f, 2.0, 2.0), hold,
                    node("BLINK_RELEASE", cx, z + 40, 0f, 0f, 2.0, 2.0)); // a release follows: the leap keeps the charge
            Sample s = null;
            for (int t = 0; t < 200; t++) {
                ctx.waitTick();
                s = sample(ctx, t);
                if (s.banked() >= 20 && !"BLINK_CHARGE".equals(s.active())) {
                    break;
                }
            }
            c.check(s != null && s.banked() == 20, "the charge node never banked 20");
            double z2 = z + 12;
            long shots0 = s.shots();
            c.server().command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f -90 0", LANE_X0 + 3.5, Ap3RuntimeTests.FLOOR + 1, z2));
            ctx.waitTicks(3);
            onClient(ctx, mc -> {
                ModUnderTest.staticCall(Ap3RuntimeTests.EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"you leapt"});
                return null;
            });
            Object run2 = Ap3RuntimeTests.runNode(z2);
            Object rel = node("BLINK_RELEASE", LANE_X0 + 4.5, z2, 0f, 0f, 2.0, 2.0);
            Object run3 = node("RUN", LANE_X0 + 6.5, z2, -90f, 0f, 2.0, 2.0);
            Ap3RuntimeTests.walkIntoRun(c, z2, run2, rel, run3, node("STOP", LANE_X0 + 40.5, z2, 0f, 0f, 2.0, 2.0));
            Sample fired = null;
            double[] from = null;
            for (int t = 0; t < 160; t++) {
                double[] p0 = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
                ctx.waitTick();
                Sample x = sample(ctx, t);
                if (x.shots() > shots0) {
                    fired = x;
                    from = p0;
                    break;
                }
            }
            ctx.waitTicks(80);
            // compared only once he stands still: a moving player reads a tick or two of lag on a loaded server (0.28 a tick)
            int still = 0;
            for (int t = 0; t < 200 && still < 10; t++) {
                double[] a = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getZ()});
                ctx.waitTick();
                double[] b = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getZ()});
                still = Math.hypot(b[0] - a[0], b[1] - a[1]) < 1.0e-4 ? still + 1 : 0;
            }
            c.check(still >= 10, "he never stood still after the route");
            int ticks = onClient(ctx, mc -> ((Number) Mod.staticCall(CHARGE, "lastReleaseTicks")).intValue());
            double shotBlocks = onClient(ctx, mc -> ((Number) Mod.staticCall(CHARGE, "lastReleaseBlocks")).doubleValue());
            double[] client = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
            double[] srv = BlinkTests.serverPos(c.server(), ctx, BlinkTests.playerName(ctx));
            double gap = Math.hypot(srv[0] - client[0], srv[2] - client[2]);
            List<String> waited = logSince(mark, "the bank is covered after");
            c.note(String.format(Locale.ROOT, "route after the leap: fired %s, %d tick(s), %.2f blocks; client (%.2f, %.2f) server"
                    + " (%.2f, %.2f) gap %.2f; %s", fired != null, ticks, shotBlocks, client[0], client[2], srv[0], srv[2], gap,
                    waited.isEmpty() ? "no wait line" : waited.get(0)));
            for (String l : logSince(mark, "[Blink]")) {
                c.note("  " + l);
            }
            c.check(fired != null && ticks >= 1 && shotBlocks > 0.2 * ticks, "the release did not fire along the run: " + ticks
                    + ", " + shotBlocks);
            c.check(gap < 0.5, String.format(Locale.ROOT, "client and server disagree after the route: %.2f", gap));
        } finally {
            onClient(ctx, mc -> {
                Ap3RuntimeTests.staticCallStop();
                Mod.staticCall(CHARGE, "reset", "test teardown");
                Mod.set(CFG, "setEnabled", false);
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                return null;
            });
        }
    }

    private static void leapThenRelease(Session c, int delay) {
        ClientGameTestContext ctx = c.ctx();
        double z = Ap3RuntimeTests.lane();
        c.server().command("attribute @p minecraft:movement_speed base set 0.10");
        c.server().sync(20);
        boolean gate = onClient(ctx, mc -> {
            Mod.staticCall("blink.BlinkFeature", "end", "test setup");
            Mod.staticCall(CHARGE, "reset", "test setup");
            boolean g = (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled");
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            Mod.setField("blink.BlinkFeature", "keyHeldForTest", null);
            Mod.setField(CHARGE, "keyHeldForTest", null);
            Mod.set(CFG, "setEnabled", true);
            Mod.set(CFG, "setChargeMode", Mod.enumValue(CFG + "$Mode", "TOGGLE"));
            Mod.set(CFG, "setChargeTicks", 20);
            Mod.set(CFG, "setChargeKeyCode", -1);
            Mod.set(CFG, "setChatMessages", false);
            return g;
        });
        long mark = LogTap.mark();
        try {
            double cx = LANE_X0 + 10.5;
            Object run = Ap3RuntimeTests.runNode(z);
            Object charge = node("BLINK_CHARGE", cx, z, 0f, 0f, 2.0, 2.0);
            set(charge, "blinkTicks", 20);
            Object hold = node("BLINK_CHARGE", cx + 30, z, 0f, 0f, 2.0, 2.0);
            Ap3RuntimeTests.walkIntoRun(c, z, run, charge, node("RUN", cx, z, -90f, 0f, 2.0, 2.0), hold,
                    node("BLINK_RELEASE", cx, z + 40, 0f, 0f, 2.0, 2.0)); // a release follows: the leap keeps the charge
            Sample s = null;
            for (int t = 0; t < 200; t++) {
                ctx.waitTick();
                s = sample(ctx, t);
                if (s.banked() >= 20 && !"BLINK_CHARGE".equals(s.active())) {
                    break;
                }
            }
            c.check(s != null && s.banked() == 20, "the charge node never banked 20: " + (s == null ? "-" : s.banked()));
            double z2 = z + 12;
            long shots0 = s.shots();
            WireCapture.start();
            c.server().command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f -90 0", LANE_X0 + 0.5, Ap3RuntimeTests.FLOOR + 1, z2));
            for (int t = 0; t < 20; t++) {
                ctx.waitTick();
                if (onClient(ctx, mc -> Math.abs(mc.player.getZ() - z2) < 0.6)) {
                    break;
                }
            }
            onClient(ctx, mc -> {
                ModUnderTest.staticCall(Ap3RuntimeTests.EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"you leapt"});
                return null;
            });
            if (delay > 0) {
                ctx.waitTicks(delay);
            }
            double[] srv0 = new double[]{LANE_X0 + 0.5, 0, z2};
            double[] from = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
            // The release where the leap landed, as his S2's Blink Release node asks it (BlinkCharge.shootFor, what the node
            // calls), walking on (+x) - no lane walk-in, which would teleport him again and wait.
            // He stands where the leap put him (his log: speed 0 at the release). Since mod campaign-blink-1027 the shot waits
            // until GrimAC covers the kept bank; the walk key goes down the tick it is about to fire.
            long asked = System.currentTimeMillis();
            boolean coveredNow = onClient(ctx, mc -> {
                try {
                    return ((Number) Mod.staticCall(CHARGE, "unbacked")).intValue() == 0;
                } catch (RuntimeException | AssertionError e) {
                    return true;
                }
            });
            if (coveredNow) {
                ctx.getInput().holdKey(o -> o.keyUp); // it fires at the next tick start
            }
            onClient(ctx, mc -> {
                Mod.staticCall(CHARGE, "shootFor", "AP3", 20);
                return null;
            });
            int waitedTicks = 0;
            boolean hasWait = Mod.has(CHARGE) && onClient(ctx, mc -> {
                try {
                    Mod.staticCall(CHARGE, "shotWaiting");
                    return true;
                } catch (RuntimeException | AssertionError e) {
                    return false;
                }
            });
            for (int t = 0; t < 100 && hasWait; t++) {
                ctx.waitTick();
                boolean waiting = onClient(ctx, mc -> (Boolean) Mod.staticCall(CHARGE, "shotWaiting"));
                boolean ready = onClient(ctx, mc -> ((Number) Mod.staticCall(CHARGE, "unbacked")).intValue() == 0);
                waitedTicks = t + 1;
                if (!waiting || ready) {
                    break;
                }
            }
            ctx.getInput().holdKey(o -> o.keyUp);
            c.note(String.format(Locale.ROOT, "the shot waited about %d tick(s) (%d ms) for cover", waitedTicks,
                    System.currentTimeMillis() - asked));
            Sample fired = null;
            for (int t = 0; t < 120; t++) {
                ctx.waitTick();
                Sample x = sample(ctx, t);
                if (x.shots() > shots0) {
                    fired = x;
                    break;
                }
            }
            ctx.waitTicks(4);
            ctx.getInput().releaseKey(o -> o.keyUp);
            ctx.waitTicks(60);
            shotOnWire(c, 20, 6);
            int ticks = onClient(ctx, mc -> ((Number) Mod.staticCall(CHARGE, "lastReleaseTicks")).intValue());
            double[] client = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
            double[] srv1 = BlinkTests.serverPos(c.server(), ctx, BlinkTests.playerName(ctx));
            double gap = Math.hypot(srv1[0] - client[0], srv1[2] - client[2]);
            long setBack = onClient(ctx, mc -> ((Number) Mod.staticCall(CHARGE, "shotsSetBack")).longValue());
            c.note(String.format(Locale.ROOT, "leap, release %d tick(s) after: fired %s, %d tick(s); client went %.2f along x, "
                    + "server %.2f; client/server gap %.2f; shots set back so far %d", delay, fired != null, ticks,
                    client[0] - from[0], srv1[0] - srv0[0], gap, setBack));
            for (String l : logSince(mark, "[Blink]")) {
                c.note("  " + l);
            }
            c.check(fired != null && ticks == 20, "the release did not fire 20 after the leap: " + ticks);
            c.check(gap < 0.5 && srv1[0] - srv0[0] > 5.0, String.format(Locale.ROOT, "the server did not follow the shot: "
                    + "server moved %.2f, gap %.2f", srv1[0] - srv0[0], gap));
        } finally {
            onClient(ctx, mc -> {
                Ap3RuntimeTests.staticCallStop();
                Mod.staticCall(CHARGE, "reset", "test teardown");
                Mod.set(CFG, "setEnabled", false);
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                return null;
            });
        }
    }

    /**
     * Since {@code WireCapture.start()} the leap's confirm went out behind {@code answers} or more held ping answers, and its
     * shot went out whole: {@code ticks} or more tick ends at once.
     */
    private static void shotOnWire(Session c, int ticks, int answers) {
        WireCapture.stop();
        List<WireCapture.Sent> sent = WireCapture.snapshot();
        List<BlinkTests.WireShot> shots = BlinkTests.wireShots(sent);
        List<Integer> held = BlinkTests.heldAtTeleports(sent);
        c.note("wire: " + shots + ", answers behind each confirm " + held);
        c.check(BlinkTests.keptTeleports(sent, answers) >= 1, "no teleport behind " + answers + " held answers on the wire: " + held);
        c.check(shots.stream().anyMatch(w -> w.ticks() >= ticks), "no shot of " + ticks + " tick(s) on the wire: " + shots);
    }

    /** One tick's reading, taken between client ticks. */
    private record Sample(int t, double x, double y, double z, String active, int banked, long shots, long shotTicks,
                          boolean charging, String owner, long oldestAnswerMs, boolean releaseWaiting, long atMs) {
    }

    private static Sample sample(ClientGameTestContext ctx, int t) {
        return onClient(ctx, mc -> {
            Object n = Mod.field(EXEC_SHORT, "activeNode");
            return new Sample(t, mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    n == null ? "none" : String.valueOf(Ap3RuntimeTests.field(n, "type")),
                    ((Number) Mod.staticCall(CHARGE, "banked")).intValue(),
                    ((Number) Mod.staticCall(CHARGE, "shots")).longValue(),
                    ((Number) Mod.staticCall(CHARGE, "shotTicks")).longValue(),
                    (Boolean) Mod.staticCall(CHARGE, "isActive"),
                    (String) Mod.staticCall(CHARGE, "owner"),
                    ((Number) Mod.staticCall(CHARGE, "oldestAnswerAgeMs")).longValue(),
                    (Boolean) Mod.field(EXEC_SHORT, "releaseWaiting"), System.nanoTime() / 1_000_000L);
        });
    }

    /**
     * @param chargeTicks the charge node's number, 0 = none (the max)
     * @param releases    each release node's number in order, 0 = none (all)
     * @param keyBound    his Charge key bound (to V, never pressed) instead of unbound
     */
    /** Hypixel's bank limit (mod blinkbreak-1205, BlinkCharge.HYPIXEL_MAX_TICKS), 0 = not forced. */
    private static int hypLimit;

    private static void hypCap(Session c, int chargeTicks) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: AP3 Blink is cheat-only");
            return;
        }
        Object max = onClient(c.ctx(), mc -> {
            try {
                return Mod.field(CHARGE, "HYPIXEL_MAX_TICKS");
            } catch (Throwable e) {
                return null;
            }
        });
        c.check(max != null, "the jar has no BlinkCharge.HYPIXEL_MAX_TICKS: a 20-tick charge banks 20 on Hypixel, where "
                + "it is pulled back (before blinkbreak-1205)");
        hypLimit = ((Number) max).intValue();
        c.check(hypLimit == 17, "Hypixel banks " + hypLimit + ": a full shot there is " + (hypLimit + 1)
                + " move packets, want 18 (19 banked were re-synced on Hypixel, blinkset-1213)");
        onClient(c.ctx(), mc -> {
            Mod.setField(CHARGE, "hypixelForTest", Boolean.TRUE);
            return null;
        });
        try {
            chargeRelease(c, chargeTicks, new int[]{0}, true);
        } finally {
            hypLimit = 0;
            onClient(c.ctx(), mc -> {
                Mod.setField(CHARGE, "hypixelForTest", null);
                return null;
            });
        }
    }

    private static void chargeRelease(Session c, int chargeTicks, int[] releases, boolean keyBound) {
        chargeRelease(c, chargeTicks, releases, keyBound, 0L);
    }

    /** {@code stallMs}: the connection holds everything that long, 2.7 blocks before the first release (0: no stall). */
    private static void chargeRelease(Session c, int chargeTicks, int[] releases, boolean keyBound, long stallMs) {
        ClientGameTestContext ctx = c.ctx();
        double z = Ap3RuntimeTests.lane();
        c.server().command("attribute @p minecraft:movement_speed base set 0.10");
        c.server().sync(20);
        boolean gate = onClient(ctx, mc -> {
            Mod.staticCall("blink.BlinkFeature", "end", "test setup");
            Mod.staticCall(CHARGE, "reset", "test setup");
            boolean g = (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled");
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            // His real keys are read: no key hooks.
            Mod.setField("blink.BlinkFeature", "keyHeldForTest", null);
            Mod.setField(CHARGE, "keyHeldForTest", null);
            Mod.set(CFG, "setEnabled", true);
            Mod.set(CFG, "setChargeMode", Mod.enumValue(CFG + "$Mode", "TOGGLE"));
            Mod.set(CFG, "setChargeTicks", 20);
            Mod.set(CFG, "setChargeKeyCode", keyBound ? KEY_V : -1);
            Mod.set(CFG, "setChatMessages", false);
            return g;
        });
        double cx = LANE_X0 + 10.5;
        Object run = Ap3RuntimeTests.runNode(z);
        Object charge = node("BLINK_CHARGE", cx, z, 0f, 0f, 2.0, 2.0);
        set(charge, "blinkTicks", chargeTicks);
        Object run2 = node("RUN", cx, z, -90f, 0f, 2.0, 2.0);
        List<Object> chain = new ArrayList<>(List.of(charge, run2));
        double[] relX = new double[releases.length + 1];
        for (int i = 0; i < releases.length; i++) {
            relX[i] = cx + 9 + i * 8;
            Object r = node("BLINK_RELEASE", relX[i], z, 0f, 0f, 2.0, 2.0);
            set(r, "blinkTicks", releases[i]);
            chain.add(r);
        }
        boolean emptyRelease = releases.length > 1;
        double lastX = cx + 9 + releases.length * 8;
        if (emptyRelease) {
            // One more after the bank is spent: it must fire nothing and say why.
            chain.add(node("BLINK_RELEASE", lastX, z, 0f, 0f, 2.0, 2.0));
            lastX += 6;
        }
        chain.add(node("STOP", lastX, z, 0f, 0f, 2.0, 2.0));
        // A shot the previous case fired is judged 40 ticks later, and this case's own start teleport lands inside that window
        // (quarsweep-1116: blink-split read "1 shot set back" after blink-max's shot): let the old verdict in before the baseline.
        ctx.waitTicks(45);
        long mark = LogTap.mark();
        long shots0 = onClient(ctx, mc -> ((Number) Mod.staticCall(CHARGE, "shots")).longValue());
        long setback0 = onClient(ctx, mc -> ((Number) Mod.staticCall(CHARGE, "shotsSetBack")).longValue());
        long stalls0 = onClient(ctx, mc -> ((Number) Mod.staticCall(CHARGE, "stallsSeen")).longValue());
        List<Sample> samples = new ArrayList<>();
        try {
            Ap3RuntimeTests.walkIntoRun(c, z, run, chain.toArray());
            int t = 0;
            int chargeTarget = chargeTicks > 0 ? chargeTicks : 20;
            if (hypLimit > 0) {
                chargeTarget = Math.min(chargeTarget, hypLimit);
            }
            boolean done = false;
            boolean stallDue = stallMs > 0;
            for (; t < 400 && !done; t++) {
                ctx.waitTick();
                Sample s = sample(ctx, t);
                samples.add(s);
                if (stallDue && s.banked() == chargeTarget && s.x() > cx + 6) {
                    stallDue = false;
                    ctx.runOnClient(mc -> dev.testkit.harness.LagSpike.start(stallMs));
                }
                done = "STOP".equals(s.active()) || (!(Boolean) onClient(ctx, mc -> (Boolean) dev.testkit.gametest.ModUnderTest
                        .staticCall(Ap3RuntimeTests.EXEC, "isRunning")) && t > 20);
            }
            ctx.waitTicks(20);
            for (String l : logSince(mark, "[AP3] blink")) {
                c.note("  " + l);
            }
            for (String l : logSince(mark, "release asked")) {
                c.note("  " + l);
            }
            for (String l : logSince(mark, "charge SHOT")) {
                c.note("  " + l);
            }

            // ---- the charge: frozen on the node, exactly the target banked, never more
            Sample firstBank = null;
            Sample chargeEnd = null;
            int maxBank = 0;
            for (Sample s : samples) {
                if ("AP3".equals(s.owner())) {
                    maxBank = Math.max(maxBank, s.banked());
                }
                if ("BLINK_CHARGE".equals(s.active()) && s.banked() > 0 && firstBank == null) {
                    firstBank = s;
                }
                if (firstBank != null && chargeEnd == null && !"BLINK_CHARGE".equals(s.active())) {
                    chargeEnd = s;
                }
            }
            c.check(firstBank != null, "the charge node never banked a tick");
            c.check(chargeEnd != null, "the charge node never finished");
            double still = 0;
            int stillTicks = 0;
            for (Sample s : samples) {
                if (s.t() >= firstBank.t() && s.t() < chargeEnd.t()) {
                    still = Math.max(still, Math.hypot(s.x() - firstBank.x(), s.z() - firstBank.z()));
                    stillTicks++;
                }
            }
            int bankAtEnd = chargeEnd.banked();
            c.note(String.format(Locale.ROOT, "charge: banking from tick %d to %d (%d ticks), moved at most %.6f meanwhile; bank "
                    + "when it finished %d, most banked %d", firstBank.t(), chargeEnd.t(), stillTicks, still, bankAtEnd, maxBank));
            c.check(still < 1e-6, String.format(Locale.ROOT, "he moved %.6f blocks while the charge banked", still));
            c.check(bankAtEnd == chargeTarget, "the charge finished with " + bankAtEnd + " banked, expected " + chargeTarget);
            c.check(maxBank == chargeTarget, "the bank reached " + maxBank + ", expected at most " + chargeTarget);
            c.check(logSince(mark, ": charged - " + chargeTarget + " tick(s) banked").size() == 1,
                    "no \"charged - " + chargeTarget + " tick(s) banked\" line");

            // ---- the ping answers keep their delay while he runs charged (a 2026-10-26 bug held them all while moving)
            long delay = Math.min(1050, 50L * chargeTarget - 10);
            long oldest = 0;
            for (Sample s : samples) {
                if (s.t() >= chargeEnd.t() && s.charging()) {
                    // Answers leave only from the client thread: time it stood still inside the answer's age is not the delay's.
                    long stood = 0;
                    for (int i = samples.indexOf(s); i > 0 && samples.get(i).atMs() > s.atMs() - s.oldestAnswerMs(); i--) {
                        long gap = samples.get(i).atMs() - samples.get(i - 1).atMs();
                        stood += gap > 100 ? gap - 50 : 0;
                    }
                    if (stood > 0 && s.oldestAnswerMs() > delay + 300) {
                        c.note("a " + s.oldestAnswerMs() + " ms old answer: the client stood still " + stood + " ms of that");
                    }
                    oldest = Math.max(oldest, s.oldestAnswerMs() - stood);
                }
            }
            c.note("oldest waiting ping answer while running charged: " + oldest + " ms (delay " + delay + " ms)");
            c.check(oldest <= delay + 300 + stallMs, "a ping answer waited " + oldest + " ms while he ran charged (delay " + delay + ")");

            // ---- the releases: one shot each, of exactly the asked ticks, 1 tick's step times that
            List<Integer> shotIdx = new ArrayList<>();
            for (int i = 1; i < samples.size(); i++) {
                if (samples.get(i).shots() > samples.get(i - 1).shots()) {
                    shotIdx.add(i);
                }
            }
            long shots = samples.get(samples.size() - 1).shots() - shots0;
            c.note("shots: " + shots + " at sample(s) " + shotIdx);
            c.check(shots == releases.length, "expected " + releases.length + " shot(s), saw " + shots);
            // ap3grp2-1110: under server lag Charge sends its held answers early and the bank is no longer covered; AP3
            // then holds him on the node until it is, so the shot fires from a standstill (k2, 26.3: "no server ping for
            // 172 ms"). That release cannot show a running step; it must still run exactly the asked ticks. Read from AP3's
            // own state, not its log text: the line was reworded and the exception never applied again.
            long stalls = onClient(ctx, mc -> ((Number) Mod.staticCall(CHARGE, "stallsSeen")).longValue()) - stalls0;
            int bankLeft = chargeTarget;
            for (int r = 0; r < releases.length && r < shotIdx.size(); r++) {
                int i = shotIdx.get(r);
                int heldTicks = 0;
                for (Sample w : samples.subList(r == 0 ? 0 : shotIdx.get(r - 1), i)) {
                    heldTicks += w.releaseWaiting() ? 1 : 0;
                }
                boolean heldForCover = heldTicks > 0;
                if (heldForCover) {
                    c.note("release " + (r + 1) + ": AP3 held him on the node " + heldTicks + " tick(s) until the kept bank was "
                            + "covered (" + stalls + " server stall(s) seen) - its running step is not judged");
                    c.check(stalls > 0, "AP3 held him on release " + (r + 1) + "'s node for " + heldTicks
                            + " tick(s) and the server never stalled");
                }
                c.check(stallMs == 0 || r > 0 || heldForCover, "the server was silent for " + stallMs + " ms right before release 1 "
                        + "and AP3 did not hold him on its node (" + stalls + " stall(s) seen)");
                Sample a = samples.get(i - 2);
                Sample b = samples.get(i - 1);
                Sample s = samples.get(i);
                int want = releases[r] > 0 ? releases[r] : bankLeft;
                long ran = s.shotTicks() - b.shotTicks();
                double step = Math.hypot(b.x() - a.x(), b.z() - a.z());
                double moved = s.x() - b.x();
                // The shot's ticks plus the tick's own move: want + 1 steps at a steady run.
                double expect = (want + 1) * step;
                // Still speeding up at the release (sprinting, under full speed): the shot's ticks may run up to full sprint.
                double most = (want + 1) * (step > 0.26 ? Math.max(step, 0.2806) : step);
                c.note(String.format(Locale.ROOT, "release %d (asked %s): %d tick(s) ran, bank %d -> %d; step before %.5f, the "
                                + "shot tick moved %.5f along x (expected %.5f = %d x step), z drift %.5f", r + 1,
                        releases[r] > 0 ? String.valueOf(releases[r]) : "all", ran, b.banked(), s.banked(), step, moved, expect,
                        want + 1, s.z() - b.z()));
                c.check(ran == want, "release " + (r + 1) + " ran " + ran + " tick(s), expected " + want);
                c.check(b.banked() == bankLeft && s.banked() == bankLeft - want, "release " + (r + 1) + ": bank " + b.banked()
                        + " -> " + s.banked() + ", expected " + bankLeft + " -> " + (bankLeft - want));
                c.check(heldForCover || step > 0.15, String.format(Locale.ROOT, "he was not running when release %d fired "
                        + "(step %.4f)", r + 1, step));
                c.check(heldForCover || moved >= 0.97 * expect && moved <= 1.03 * most, String.format(Locale.ROOT, "release %d moved %.4f in its tick, "
                        + "expected %.4f (%d ticks of %.4f)", r + 1, moved, expect, want + 1, step));
                bankLeft -= want;
            }
            Sample last = samples.get(samples.size() - 1);
            c.check(!last.charging(), "Charge is still on after the bank was spent");
            List<String> asked = logSince(mark, "blinkrelease #");
            c.check(!asked.isEmpty() && logSince(mark, "blinkrelease #").stream().anyMatch(l -> l.contains("fired ")),
                    "no blinkrelease \"fired\" line");
            if (emptyRelease) {
                List<String> nothing = logSince(mark, "nothing fired");
                c.note("empty release: " + (nothing.isEmpty() ? "(no line)" : nothing.get(nothing.size() - 1)));
                c.check(nothing.stream().anyMatch(l -> l.contains("[AP3] blinkrelease")), "the release with nothing banked "
                        + "did not say why nothing fired");
            }

            // ---- the server agrees, nothing set back
            ctx.waitTicks(10);
            String name = BlinkTests.playerName(ctx);
            double[] sp = BlinkTests.serverPos(c.server(), ctx, name);
            double[] cp = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
            double gap = Math.sqrt(Math.pow(sp[0] - cp[0], 2) + Math.pow(sp[1] - cp[1], 2) + Math.pow(sp[2] - cp[2], 2));
            long setbacks = onClient(ctx, mc -> ((Number) Mod.staticCall(CHARGE, "shotsSetBack")).longValue()) - setback0;
            c.note(String.format(Locale.ROOT, "end: client (%.3f, %.3f, %.3f), server (%.3f, %.3f, %.3f), gap %.4f; setbacks %d",
                    cp[0], cp[1], cp[2], sp[0], sp[1], sp[2], gap, setbacks));
            c.check(gap < 0.05, String.format(Locale.ROOT, "the server has him %.3f from the client", gap));
            c.check(setbacks == 0, setbacks + " shot(s) set back");
        } finally {
            onClient(ctx, mc -> {
                Ap3RuntimeTests.staticCallStop();
                Mod.staticCall(CHARGE, "reset", "test teardown");
                Mod.set(CFG, "setEnabled", false);
                Mod.set(CFG, "setChargeKeyCode", -1);
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                return null;
            });
        }
    }

    /**
     * 1201-ap3-blink-leap-end / -chain-end (blink-release-path-1201, his 26.3 2026-12-01 14:55): Blink Charge 10 banks, then
     * AP3 stops (a leap, or the chain ending) with NO later Blink Release in the chain. The charge must end and every held
     * answer go out: nothing held afterwards, not handed to his Toggle Charge key. Then a second chain's Run and Align
     * run with nothing held on any tick (a kept hold made his Boom time out and Fast Align fail).
     */
    private static void chargeStopNothingHeld(Session c, String reason) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: AP3 Blink is cheat-only");
            return;
        }
        ClientGameTestContext ctx = c.ctx();
        double z = Ap3RuntimeTests.lane();
        c.server().command("attribute @p minecraft:movement_speed base set 0.10");
        c.server().sync(20);
        boolean gate = onClient(ctx, mc -> {
            Mod.staticCall("blink.BlinkFeature", "end", "test setup");
            Mod.staticCall(CHARGE, "reset", "test setup");
            boolean g = (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled");
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            Mod.setField("blink.BlinkFeature", "keyHeldForTest", null);
            Mod.setField(CHARGE, "keyHeldForTest", null);
            Mod.set(CFG, "setEnabled", true);
            Mod.set(CFG, "setChargeMode", Mod.enumValue(CFG + "$Mode", "TOGGLE"));
            Mod.set(CFG, "setChargeTicks", 20);
            Mod.set(CFG, "setChargeKeyCode", -1);
            Mod.set(CFG, "setChatMessages", false);
            return g;
        });
        long mark = LogTap.mark();
        try {
            double cx = LANE_X0 + 10.5;
            Object charge = node("BLINK_CHARGE", cx, z, 0f, 0f, 2.0, 2.0);
            set(charge, "blinkTicks", 10);
            Object hold = node("BLINK_CHARGE", cx + 30, z, 0f, 0f, 2.0, 2.0);
            Ap3RuntimeTests.walkIntoRun(c, z, Ap3RuntimeTests.runNode(z), charge, node("RUN", cx, z, -90f, 0f, 2.0, 2.0), hold);
            Sample s = null;
            for (int t = 0; t < 120; t++) {
                ctx.waitTick();
                s = sample(ctx, t);
                if (s.banked() >= 10 && !"BLINK_CHARGE".equals(s.active())) {
                    break;
                }
            }
            c.check(s != null && s.banked() == 10, "the charge node never banked 10: " + (s == null ? "-" : s.banked()));
            c.check(s != null && s.oldestAnswerMs() > 100, "nothing was held while charging (the case would prove nothing): "
                    + (s == null ? "-" : s.oldestAnswerMs()));
            if ("you leapt".equals(reason)) {
                c.server().command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f -90 0", LANE_X0 + 0.5,
                        Ap3RuntimeTests.FLOOR + 1, z + 12));
                ctx.waitTicks(3);
            }
            onClient(ctx, mc -> {
                ModUnderTest.staticCall(Ap3RuntimeTests.EXEC, "stop", new Class<?>[]{String.class}, new Object[]{reason});
                return null;
            });
            ctx.waitTicks(2);
            Sample after = sample(ctx, -1);
            c.note("after the stop (" + reason + "): charging " + after.charging() + ", bank " + after.banked() + ", owner "
                    + after.owner() + ", oldest held answer " + after.oldestAnswerMs() + " ms");
            c.check(!after.charging(), "the charge outlived AP3 with no Blink Release ahead: bank " + after.banked()
                    + ", owner " + after.owner());
            c.check(logSince(mark, "handed back to the Charge key by AP3").isEmpty(), "handed back to his Toggle key");
            // A second chain: Run, then Align on its spot; nothing may be held on any tick.
            double z2 = "you leapt".equals(reason) ? z + 12 : z;
            onClient(ctx, mc -> {
                Mod.staticCall("blink.BlinkFeature", "end", "test: back to the lane start");
                return null;
            });
            Ap3RuntimeTests.walkIntoRun(c, z2, Ap3RuntimeTests.runNode(z2), node("RUN", cx, z2, -90f, 0f, 2.0, 2.0),
                    node("ALIGN", cx + 6, z2, -90f, 0f, 1.0, 1.0));
            long worst = 0;
            boolean charged = false;
            for (int t = 0; t < 60; t++) {
                ctx.waitTick();
                Sample x = sample(ctx, t);
                worst = Math.max(worst, x.oldestAnswerMs());
                charged |= x.charging();
            }
            c.note("second chain: worst held answer " + worst + " ms, charging on any tick " + charged);
            c.check(!charged && worst < 200, "answers held after AP3's charge ended: worst " + worst + " ms, charging "
                    + charged);
        } finally {
            onClient(ctx, mc -> {
                Ap3RuntimeTests.staticCallStop();
                Mod.staticCall(CHARGE, "reset", "test teardown");
                Mod.set(CFG, "setEnabled", false);
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                return null;
            });
        }
    }

    /**
     * 1026-ap3-blink-leap: Blink Charge 10 banks 10, then he leaps (a server teleport 12 blocks away and AP3 stopping
     * "you leapt"). The charge survives with its bank (handed back to his key, cap 10); a later chain's Blink Release 10
     * fires 10 after the leap, whole on the wire, the server moves him and GrimAC says nothing.
     */
    private static void chargeLeapRelease(Session c) {
        ClientGameTestContext ctx = c.ctx();
        double z = Ap3RuntimeTests.lane();
        c.server().command("attribute @p minecraft:movement_speed base set 0.10");
        c.server().sync(20);
        boolean gate = onClient(ctx, mc -> {
            Mod.staticCall("blink.BlinkFeature", "end", "test setup");
            Mod.staticCall(CHARGE, "reset", "test setup");
            boolean g = (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled");
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            Mod.setField("blink.BlinkFeature", "keyHeldForTest", null);
            Mod.setField(CHARGE, "keyHeldForTest", null);
            Mod.set(CFG, "setEnabled", true);
            Mod.set(CFG, "setChargeMode", Mod.enumValue(CFG + "$Mode", "TOGGLE"));
            Mod.set(CFG, "setChargeTicks", 20);
            Mod.set(CFG, "setChargeKeyCode", -1);
            Mod.set(CFG, "setChatMessages", false);
            return g;
        });
        long mark = LogTap.mark();
        try {
            double cx = LANE_X0 + 10.5;
            Object run = Ap3RuntimeTests.runNode(z);
            Object charge = node("BLINK_CHARGE", cx, z, 0f, 0f, 2.0, 2.0);
            set(charge, "blinkTicks", 10);
            Object hold = node("BLINK_CHARGE", cx + 30, z, 0f, 0f, 2.0, 2.0);
            Ap3RuntimeTests.walkIntoRun(c, z, run, charge, node("RUN", cx, z, -90f, 0f, 2.0, 2.0), hold,
                    node("BLINK_RELEASE", cx, z + 40, 0f, 0f, 2.0, 2.0)); // a release follows: the leap keeps the charge
            Sample s = null;
            for (int t = 0; t < 200; t++) {
                ctx.waitTick();
                s = sample(ctx, t);
                if (s.banked() >= 10 && !"BLINK_CHARGE".equals(s.active())) {
                    break;
                }
            }
            c.check(s != null && s.banked() == 10, "the charge node never banked 10: " + (s == null ? "-" : s.banked()));
            c.note("charged: bank " + s.banked() + ", owner " + s.owner() + ", active " + s.active());
            // The leap: a server teleport 12 blocks across, and AP3 stopping as it does on "you leapt".
            double z2 = z + 12;
            WireCapture.start();
            c.server().command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f -90 0", LANE_X0 + 0.5, Ap3RuntimeTests.FLOOR + 1, z2));
            ctx.waitTicks(3);
            onClient(ctx, mc -> {
                ModUnderTest.staticCall(Ap3RuntimeTests.EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"you leapt"});
                return null;
            });
            ctx.waitTicks(10);
            Sample after = sample(ctx, -1);
            c.note("after the leap: charging " + after.charging() + ", bank " + after.banked() + ", owner " + after.owner());
            c.check(after.charging() && after.banked() == 10, "the leap dropped the charge: charging " + after.charging()
                    + ", bank " + after.banked());
            c.check(after.owner() == null, "the charge was not handed back to his key: owner " + after.owner());
            c.check(!logSince(mark, "handed back to the Charge key by AP3").isEmpty(), "no hand-back line");
            // A later chain's Blink Release 10.
            long shots0 = after.shots();
            Object run2 = Ap3RuntimeTests.runNode(z2);
            Object rel = node("BLINK_RELEASE", cx, z2, 0f, 0f, 2.0, 2.0);
            set(rel, "blinkTicks", 10);
            double[] from = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
            Ap3RuntimeTests.walkIntoRun(c, z2, run2, rel, node("STOP", cx + 12, z2, 0f, 0f, 2.0, 2.0));
            double[] srv0 = BlinkTests.serverPos(c.server(), ctx, BlinkTests.playerName(ctx));
            Sample fired = null;
            for (int t = 0; t < 200; t++) {
                ctx.waitTick();
                Sample x = sample(ctx, t);
                if (x.shots() > shots0) {
                    fired = x;
                    break;
                }
            }
            ctx.waitTicks(20);
            shotOnWire(c, 10, 4);
            int ticks = onClient(ctx, mc -> ((Number) Mod.staticCall(CHARGE, "lastReleaseTicks")).intValue());
            double[] srv1 = BlinkTests.serverPos(c.server(), ctx, BlinkTests.playerName(ctx));
            double serverMoved = Math.hypot(srv1[0] - srv0[0], srv1[2] - srv0[2]);
            c.note(String.format(Locale.ROOT, "release after the leap: fired %s, %d tick(s); server moved %.2f blocks from the "
                    + "lane start", fired != null, ticks, serverMoved));
            for (String l : logSince(mark, "[Blink]")) {
                c.note("  " + l);
            }
            c.check(fired != null && ticks == 10, "Blink Release 10 did not fire 10 after the leap: " + ticks);
            // The kept bank's shot after the leap must land clean (killer560 2026-11-11: kept-teleport flags are bugs).
            c.note(String.format(Locale.ROOT, "server moved %.2f after the release (0 = GrimAC set the shot back)", serverMoved));
        } finally {
            onClient(ctx, mc -> {
                Ap3RuntimeTests.staticCallStop();
                Mod.staticCall(CHARGE, "reset", "test teardown");
                Mod.set(CFG, "setEnabled", false);
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                return null;
            });
        }
    }

    private static String activeTypeOn() {
        Object n = Mod.field(EXEC_SHORT, "activeNode");
        return n == null ? "none" : String.valueOf(Ap3RuntimeTests.field(n, "type"));
    }

}
