package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.Consumer;

import static dev.testkit.gametest.BlinkTests.CFG;
import static dev.testkit.gametest.BlinkTests.CHARGE;
import static dev.testkit.gametest.BlinkTests.FEATURE;
import static dev.testkit.gametest.BlinkTests.MODE;
import static dev.testkit.gametest.BlinkTests.SURFACE_Y;
import static dev.testkit.gametest.BlinkTests.arena;
import static dev.testkit.gametest.BlinkTests.armed;
import static dev.testkit.gametest.BlinkTests.chargeOff;
import static dev.testkit.gametest.BlinkTests.chargeOn;
import static dev.testkit.gametest.BlinkTests.charging;
import static dev.testkit.gametest.BlinkTests.check;
import static dev.testkit.gametest.BlinkTests.cnum;
import static dev.testkit.gametest.BlinkTests.firstChecks;
import static dev.testkit.gametest.BlinkTests.flat;
import static dev.testkit.gametest.BlinkTests.holdDown;
import static dev.testkit.gametest.BlinkTests.holdUp;
import static dev.testkit.gametest.BlinkTests.holding;
import static dev.testkit.gametest.BlinkTests.num;
import static dev.testkit.gametest.BlinkTests.playerName;
import static dev.testkit.gametest.BlinkTests.pressCharge;
import static dev.testkit.gametest.BlinkTests.releaseKeys;
import static dev.testkit.gametest.BlinkTests.setUp;
import static dev.testkit.gametest.BlinkTests.tearDown;

/**
 * 1027-blink-c-* (the GrimAC campaign, 2026-10-27; owner: "Do lots of tests on inventory walk, zpew, and blink. Make sure
 * nothing flags; test them under every circumstance imaginable."). Combinations and long runs on top of 1025/1026:
 * Charge and Hold interleaved at every tick count, shots into every terrain at every speed, shots in the air, shots that
 * split over two ticks, a shot at every delay after a kept teleport, menus in every state, and a 30-minute mixed session
 * that watches the ping-answer queue and memory. Latency from -PblinkCampaignLatency (ms, the whole case).
 *
 * <p>Every row first proves Blink acted (bank, ticks shot, the client's and the server's own position). A row is bad if it
 * did not act or GrimAC said anything, except rows marked expected: a shot fired within the same second as a hold while
 * charging (both spend GrimAC's one lag allowance, see {@link #interleaveNow}); those record what GrimAC said.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class BlinkCampaign1027Tests implements FabricClientGameTest {

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError first = null;
        for (Consumer<ClientGameTestContext> c : List.<Consumer<ClientGameTestContext>>of(
                BlinkCampaign1027Tests::interleave, BlinkCampaign1027Tests::interleaveNow, BlinkCampaign1027Tests::order,
                BlinkCampaign1027Tests::terrain, BlinkCampaign1027Tests::air, BlinkCampaign1027Tests::split,
                BlinkCampaign1027Tests::slowServer, BlinkCampaign1027Tests::jitter, BlinkCampaign1027Tests::p3simAlerts, BlinkCampaign1027Tests::menus, BlinkCampaign1027Tests::keepDelay, BlinkCampaign1027Tests::tpSprint,
                BlinkCampaign1027Tests::mixed, BlinkCampaign1027Tests::farBlock)) {
            try {
                c.accept(ctx);
            } catch (AssertionError e) {
                first = first == null ? e : first;
            } catch (RuntimeException e) {
                // A dropped connection fails its own case; the later cases still run.
                first = first == null ? new AssertionError(e) : first;
            }
        }
        if (first != null) {
            throw first;
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Helpers

    /** One row per sub-case: flags since the last mark, then a new mark. Expected rows record, never fail on flags. */
    static final class Rows {
        final List<String> rows = new ArrayList<>();
        final List<String> bad = new ArrayList<>();
        int flagged;
        int expectedFlagged;

        void add(TestServer server, Scenario scenario, String label, boolean ok, String detail, boolean expected) {
            List<String> flags = scenario.flags();
            if (!flags.isEmpty()) {
                if (expected) {
                    expectedFlagged++;
                } else {
                    flagged++;
                }
            }
            String row = String.format(Locale.ROOT, "%-34s %s %s; %s", label, ok ? "acted" : "DID NOT ACT", detail,
                    flags.isEmpty() ? "clean" : flags.size() + " flag(s)" + (expected ? " (expected)" : "") + ": "
                            + firstChecks(flags));
            rows.add(row);
            scenario.log(row);
            if (!ok || (!flags.isEmpty() && !expected)) {
                bad.add(label + (ok ? "" : " (did not act)") + (!flags.isEmpty() && !expected ? " (flagged)" : ""));
            }
            server.mark();
        }

        void add(TestServer server, Scenario scenario, String label, boolean ok, String detail) {
            add(server, scenario, label, ok, detail, false);
        }

        void finish(Scenario scenario, String name) {
            scenario.log("SUMMARY " + name + ": " + rows.size() + " row(s), " + flagged + " flagged, " + expectedFlagged
                    + " expected-flagged, bad " + bad);
            for (String r : rows) {
                scenario.log("  " + r);
            }
            check(!rows.isEmpty(), name + " ran no rows");
            check(bad.isEmpty(), name + ": " + bad);
        }
    }

    private static int latency() {
        return Integer.getInteger("testkit.blinkCampaignLatency", 0);
    }

    /** Installs the case's latency (if any) and says so in the log. */
    private static void installLatency(ClientGameTestContext ctx, Scenario scenario) {
        int ms = latency();
        ctx.runOnClient(mc -> {
            Latency.remove();
            if (ms > 0) {
                Latency.install(ms);
            }
        });
        scenario.log("latency " + ms + " ms");
        ctx.waitTicks(20);
    }

    private static void removeLatency(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> Latency.remove());
    }

    private static void tp(TestServer server, ClientGameTestContext ctx, double x, double y, double z, float yaw) {
        server.command(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %.1f 0", playerName(ctx), x, y, z, yaw));
        ctx.waitTicks(20 + latency() / 25);
    }

    /** BlinkTests.serverPos (tagged, reads 1500 lines). */
    static double[] serverPos(TestServer server, ClientGameTestContext ctx, String name) {
        return BlinkTests.serverPos(server, ctx, name);
    }

    private static double[] here(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
    }

    private static double dist3(double[] a, double[] b) {
        return Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]));
    }

    private static double gap(TestServer server, ClientGameTestContext ctx) {
        ctx.waitTicks(10 + latency() / 25);
        return dist3(here(ctx), serverPos(server, ctx, playerName(ctx)));
    }

    private static void face(ClientGameTestContext ctx, float yaw) {
        ctx.runOnClient(mc -> {
            mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(yaw - mc.player.getYRot()));
            mc.player.setXRot(0f);
        });
    }

    private static void ticks(ClientGameTestContext ctx, String charge, String hold) {
        ctx.runOnClient(mc -> {
            if (charge != null) {
                Mod.set(CFG, "setChargeTicks", Integer.parseInt(charge));
            }
            if (hold != null) {
                Mod.set(CFG, "setHoldTicks", Integer.parseInt(hold));
            }
        });
    }

    /** Waits until the bank holds {@code n} (or {@code max} ticks pass). */
    private static long waitBank(ClientGameTestContext ctx, long n, int max) {
        for (int i = 0; i < max && cnum(ctx, "banked") < n; i++) {
            ctx.waitTicks(1);
        }
        return cnum(ctx, "banked");
    }

    /**
     * A shot fired the way he fires it: movement keys down and the Charge key pressed in the same tick. {@code jump} holds
     * jump too. Returns {client moved over the firing tick and the next (a split's second half), shots made, ticks shot}.
     */
    private static double[] shoot(ClientGameTestContext ctx, boolean sprint, boolean jump) {
        long shots0 = cnum(ctx, "shots");
        long ticks0 = cnum(ctx, "shotTicks");
        double[] a = here(ctx);
        ctx.getInput().holdKey(o -> o.keyUp);
        if (sprint) {
            ctx.getInput().holdKey(o -> o.keySprint);
        }
        if (jump) {
            ctx.getInput().holdKey(o -> o.keyJump);
        }
        ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.TRUE));
        ctx.waitTicks(1);
        ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.FALSE));
        if (waiting(ctx)) {
            // Since mod campaign-blink-1027 a shot the lag allowance does not cover yet (after a teleport or a hold) waits
            // for cover; he stands still meanwhile (moving ticks are not covered), then walks the tick it fires.
            ctx.getInput().releaseKey(o -> o.keyUp);
            ctx.getInput().releaseKey(o -> o.keySprint);
            ctx.getInput().releaseKey(o -> o.keyJump);
            for (int i = 0; i < 100 && waiting(ctx) && !coveredNow(ctx); i++) {
                ctx.waitTicks(1);
            }
            ctx.getInput().holdKey(o -> o.keyUp);
            if (sprint) {
                ctx.getInput().holdKey(o -> o.keySprint);
            }
            if (jump) {
                ctx.getInput().holdKey(o -> o.keyJump);
            }
            a = here(ctx);
        }
        ctx.waitTicks(1);
        // A split shot's rest runs the tick after next (mod campaign-blink-1027): keep the keys down until it has.
        for (int i = 0; i < 4 && ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(CHARGE, "shotPending")); i++) {
            ctx.waitTicks(1);
        }
        double[] b = here(ctx);
        releaseKeys(ctx);
        return new double[]{dist3(a, b), cnum(ctx, "shots") - shots0, cnum(ctx, "shotTicks") - ticks0};
    }

    private static long cnumOr(ClientGameTestContext ctx, String getter) {
        return ctx.computeOnClient(mc -> {
            try {
                return ((Number) Mod.staticCall(CHARGE, getter)).longValue();
            } catch (RuntimeException | AssertionError e) {
                return -1L;
            }
        });
    }

    static void netStall(ClientGameTestContext ctx, int ms) {
        ctx.runOnClient(mc -> {
            try {
                java.lang.reflect.Field f = net.minecraft.network.Connection.class.getDeclaredField("channel");
                f.setAccessible(true);
                io.netty.channel.Channel ch = (io.netty.channel.Channel) f.get(mc.getConnection().getConnection());
                ch.eventLoop().execute(() -> {
                    try {
                        Thread.sleep(ms);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException("netStall: no Connection.channel", e);
            }
        });
    }

    private static boolean waiting(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Boolean) Mod.staticCall(CHARGE, "shotWaiting");
            } catch (RuntimeException | AssertionError e) {
                return false;
            }
        });
    }

    private static boolean coveredNow(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ((Number) Mod.staticCall(CHARGE, "unbacked")).intValue() == 0);
    }

    /** A sprinting hold with the Hold key down until Hold Ticks releases it. Returns {moved, held ticks, released}. */
    private static double[] holdRun(ClientGameTestContext ctx, boolean sprint, int limit) {
        ctx.getInput().holdKey(o -> o.keyUp);
        if (sprint) {
            ctx.getInput().holdKey(o -> o.keySprint);
        }
        ctx.waitTicks(3);
        long holds0 = num(ctx, "releasedHolds");
        double[] a = here(ctx);
        holdDown(ctx);
        ctx.waitTicks(2);
        for (int i = 0; i < limit + 8 && holding(ctx); i++) {
            ctx.waitTicks(1);
        }
        holdUp(ctx);
        double[] b = here(ctx);
        releaseKeys(ctx);
        ctx.waitTicks(2);
        boolean released = num(ctx, "releasedHolds") > holds0;
        return new double[]{dist3(a, b), num(ctx, "lastHoldTicks"), released ? 1 : 0};
    }

    private static int[] intList(String prop, String def) {
        String s = System.getProperty(prop, def);
        String[] parts = s.split(",");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = Integer.parseInt(parts[i].trim());
        }
        return out;
    }

    private static boolean full() {
        return Boolean.getBoolean("testkit.blinkCampaignFull");
    }

    private static int[] chargeCounts() {
        return full() ? range(1, 20) : intList("testkit.blinkCampaignCharges", "1,2,3,5,8,10,12,15,18,20");
    }

    private static int[] holdCounts() {
        return full() ? range(1, 20) : intList("testkit.blinkCampaignHolds", "1,3,5,10,15,20");
    }

    private static int[] range(int a, int b) {
        int[] r = new int[b - a + 1];
        for (int i = 0; i < r.length; i++) {
            r[i] = a + i;
        }
        return r;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 1. Charge and Hold interleaved

    /**
     * 1027-blink-c-interleave: Charge Ticks C x Hold Ticks H. Charge to C, a sprinting hold of H while charging (the bank is
     * kept), then he stands C + 8 ticks and fires sprinting. The shot must run C ticks, the server must follow it and GrimAC
     * must say nothing. On mod 3011406a this shot drew Timer/TimerLimit and was half set back (1026-blink-both (a)): the
     * hold sent the waiting answers early, so GrimAC no longer covered the kept bank.
     */
    private static void interleave(ClientGameTestContext ctx) {
        int x = -11000;
        int z = -6000;
        String name = "1027-blink-c-interleave";
        Scenario.runExpectingFlags(ctx, name, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            installLatency(ctx, scenario);
            boolean gate = setUp(ctx, 20);
            Rows rows = new Rows();
            try {
                int lane = 0;
                for (int c : chargeCounts()) {
                    for (int h : holdCounts()) {
                        double lz = z - 30.5 + 6 * (lane++ % 11);
                        ticks(ctx, String.valueOf(c), String.valueOf(h));
                        tp(server, ctx, x - 20.5, SURFACE_Y, lz, -90f);
                        server.mark();
                        chargeOn(ctx);
                        long bank = waitBank(ctx, c, c + 30);
                        double[] hr = holdRun(ctx, true, h);
                        long bankAfterHold = cnum(ctx, "banked");
                        ctx.waitTicks(c + 8);
                        long unbacked = Mod.has("blink.BlinkCharge") ? unbacked(ctx) : -1;
                        long setBack0 = cnum(ctx, "shotsSetBack");
                        double[] srv0 = serverPos(server, ctx, playerName(ctx));
                        double[] s = shoot(ctx, true, false);
                        ctx.waitTicks(20);
                        double[] srv1 = serverPos(server, ctx, playerName(ctx));
                        double g = gap(server, ctx);
                        chargeOff(ctx);
                        long setBack = cnum(ctx, "shotsSetBack") - setBack0;
                        rows.add(server, scenario, "C" + c + " H" + h, bank == c && hr[2] == 1 && hr[1] == h && bankAfterHold == c
                                        && s[2] == c && g < 0.5 && setBack == 0 && flat(srv0, srv1) > 0.2 * c,
                                String.format(Locale.ROOT, "bank %d, hold %d tick(s) %.2f blocks, bank after %d, not backed before "
                                                + "the shot %d, shot %d tick(s) %.2f blocks, server moved %.2f, gap %.2f, %d set back",
                                        bank, (int) hr[1], hr[0], bankAfterHold, unbacked, (long) s[2], s[0], flat(srv0, srv1), g,
                                        setBack));
                    }
                }
            } finally {
                removeLatency(ctx);
                chargeOff(ctx);
                tearDown(ctx, gate);
            }
            rows.finish(scenario, name);
        });
    }

    private static long unbacked(ClientGameTestContext ctx) {
        try {
            return cnum(ctx, "unbacked");
        } catch (RuntimeException | AssertionError e) {
            return -1;
        }
    }

    /**
     * 1027-blink-c-interleave-now: the same, but the shot goes the tick after the hold's release. A hold and a bank share
     * GrimAC's one lag allowance (the client may be at most ~1.1 s behind real time; the hold spends H ticks of it and the
     * waiting answers it sends bring the allowance to the present), so this shot is not covered: recorded, not failed.
     */
    private static void interleaveNow(ClientGameTestContext ctx) {
        int x = -11100;
        int z = -6000;
        String name = "1027-blink-c-interleave-now";
        Scenario.runExpectingFlags(ctx, name, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            installLatency(ctx, scenario);
            boolean gate = setUp(ctx, 20);
            Rows rows = new Rows();
            try {
                int lane = 0;
                for (int c : new int[]{2, 5, 10, 20}) {
                    for (int h : new int[]{2, 5, 10, 20}) {
                        double lz = z - 30.5 + 6 * (lane++ % 11);
                        ticks(ctx, String.valueOf(c), String.valueOf(h));
                        tp(server, ctx, x - 20.5, SURFACE_Y, lz, -90f);
                        server.mark();
                        chargeOn(ctx);
                        long bank = waitBank(ctx, c, c + 30);
                        double[] hr = holdRun(ctx, true, h);
                        double[] srv0 = serverPos(server, ctx, playerName(ctx));
                        double[] s = shoot(ctx, true, false);
                        ctx.waitTicks(40);
                        double[] srv1 = serverPos(server, ctx, playerName(ctx));
                        double g = gap(server, ctx);
                        chargeOff(ctx);
                        ctx.waitTicks(20);
                        rows.add(server, scenario, "now C" + c + " H" + h, bank == c && hr[2] == 1 && s[2] == c,
                                String.format(Locale.ROOT, "bank %d, hold %d tick(s), shot %d tick(s) %.2f blocks, server moved "
                                        + "%.2f, gap %.2f", bank, (int) hr[1], (long) s[2], s[0], flat(srv0, srv1), g), true);
                    }
                }
            } finally {
                removeLatency(ctx);
                chargeOff(ctx);
                tearDown(ctx, gate);
            }
            rows.finish(scenario, name);
        });
    }

    /**
     * 1027-blink-c-order: the other orders, Charge Ticks 5/10/20 - (a) a hold first, then a fresh charge and its shot; (b) a
     * shot, then a hold the very next tick; (c) the Charge key fired and the Hold key down in the same tick (the shot runs,
     * then the hold holds what follows); (d) Charge switched on in the middle of a hold, then the shot after it; (e) Hold-mode
     * Charge key and Hold key down together, the Charge key let go first (it fires inside the hold), the Hold key after.
     * Rows after a hold wait for the bank to be backed again (C + 8 still ticks) before shooting.
     */
    private static void order(ClientGameTestContext ctx) {
        int x = -11200;
        int z = -6000;
        String name = "1027-blink-c-order";
        Scenario.runExpectingFlags(ctx, name, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            installLatency(ctx, scenario);
            boolean gate = setUp(ctx, 20);
            Rows rows = new Rows();
            try {
                int lane = 0;
                for (int c : new int[]{5, 10, 20}) {
                    ticks(ctx, String.valueOf(c), "10");
                    // (a)
                    tp(server, ctx, x - 20.5, SURFACE_Y, z - 30.5 + 6 * (lane++ % 11), -90f);
                    server.mark();
                    double[] hr = holdRun(ctx, true, 10);
                    ctx.waitTicks(5);
                    chargeOn(ctx);
                    long bank = waitBank(ctx, c, c + 30);
                    double[] s = shoot(ctx, true, false);
                    ctx.waitTicks(10);
                    chargeOff(ctx);
                    double g = gap(server, ctx);
                    rows.add(server, scenario, "(a) hold, then charge C" + c, hr[2] == 1 && bank == c && s[2] == c && g < 0.5,
                            String.format(Locale.ROOT, "hold %d tick(s), bank %d, shot %d tick(s) %.2f, gap %.2f", (int) hr[1],
                                    bank, (long) s[2], s[0], g));
                    // (b)
                    tp(server, ctx, x - 20.5, SURFACE_Y, z - 30.5 + 6 * (lane++ % 11), -90f);
                    server.mark();
                    chargeOn(ctx);
                    bank = waitBank(ctx, c, c + 30);
                    long holds0 = num(ctx, "releasedHolds");
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.getInput().holdKey(o -> o.keySprint);
                    ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.TRUE));
                    ctx.waitTicks(1);
                    ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.FALSE));
                    long shotTicks = cnum(ctx, "lastShotTicks");
                    holdDown(ctx);
                    for (int i = 0; i < 20 && (holding(ctx) || num(ctx, "releasedHolds") == holds0); i++) {
                        ctx.waitTicks(1);
                    }
                    holdUp(ctx);
                    releaseKeys(ctx);
                    ctx.waitTicks(5);
                    chargeOff(ctx);
                    g = gap(server, ctx);
                    rows.add(server, scenario, "(b) shot, hold next tick C" + c, bank == c && shotTicks == c
                                    && num(ctx, "releasedHolds") > holds0 && g < 0.5,
                            String.format(Locale.ROOT, "bank %d, shot %d tick(s), hold %d tick(s), gap %.2f", bank, shotTicks,
                                    num(ctx, "lastHoldTicks"), g));
                    // (c)
                    tp(server, ctx, x - 20.5, SURFACE_Y, z - 30.5 + 6 * (lane++ % 11), -90f);
                    server.mark();
                    chargeOn(ctx);
                    bank = waitBank(ctx, c, c + 30);
                    holds0 = num(ctx, "releasedHolds");
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.getInput().holdKey(o -> o.keySprint);
                    ctx.runOnClient(mc -> {
                        Mod.setField(CHARGE, "keyHeldForTest", Boolean.TRUE);
                        Mod.setField(FEATURE, "keyHeldForTest", Boolean.TRUE);
                    });
                    ctx.waitTicks(1);
                    ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.FALSE));
                    shotTicks = cnum(ctx, "lastShotTicks");
                    for (int i = 0; i < 20 && holding(ctx); i++) {
                        ctx.waitTicks(1);
                    }
                    holdUp(ctx);
                    releaseKeys(ctx);
                    ctx.waitTicks(5);
                    chargeOff(ctx);
                    g = gap(server, ctx);
                    rows.add(server, scenario, "(c) fire + hold same tick C" + c, bank == c && shotTicks == c
                                    && num(ctx, "releasedHolds") > holds0 && g < 0.5,
                            String.format(Locale.ROOT, "bank %d, shot %d tick(s), hold %d tick(s), gap %.2f", bank, shotTicks,
                                    num(ctx, "lastHoldTicks"), g));
                    // (d)
                    tp(server, ctx, x - 20.5, SURFACE_Y, z - 30.5 + 6 * (lane++ % 11), -90f);
                    server.mark();
                    holds0 = num(ctx, "releasedHolds");
                    holdDown(ctx);
                    ctx.waitTicks(4);
                    pressCharge(ctx);
                    boolean chargingInHold = charging(ctx) && holding(ctx);
                    for (int i = 0; i < 20 && holding(ctx); i++) {
                        ctx.waitTicks(1);
                    }
                    holdUp(ctx);
                    bank = waitBank(ctx, c, c + 40);
                    ctx.waitTicks(c + 8);
                    s = shoot(ctx, true, false);
                    ctx.waitTicks(10);
                    chargeOff(ctx);
                    g = gap(server, ctx);
                    rows.add(server, scenario, "(d) charge on inside a hold C" + c, chargingInHold
                                    && num(ctx, "releasedHolds") > holds0 && bank == c && s[2] == c && g < 0.5,
                            String.format(Locale.ROOT, "charging inside the hold %s, bank %d, shot %d tick(s) %.2f, gap %.2f",
                                    chargingInHold, bank, (long) s[2], s[0], g));
                    // (e)
                    tp(server, ctx, x - 20.5, SURFACE_Y, z - 30.5 + 6 * (lane++ % 11), -90f);
                    server.mark();
                    ctx.runOnClient(mc -> Mod.set(CFG, "setChargeMode", Mod.enumValue(MODE, "HOLD")));
                    ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.TRUE));
                    bank = waitBank(ctx, c, c + 30);
                    holds0 = num(ctx, "releasedHolds");
                    long shots0 = cnum(ctx, "shots");
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.getInput().holdKey(o -> o.keySprint);
                    holdDown(ctx);
                    ctx.waitTicks(3);
                    ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.FALSE));
                    ctx.waitTicks(4);
                    long shotsInHold = cnum(ctx, "shots") - shots0;
                    boolean wasHolding = holding(ctx);
                    holdUp(ctx);
                    releaseKeys(ctx);
                    ctx.waitTicks(5);
                    // Since mod campaign-blink-1027 a shot inside a hold waits for the hold to end and the bank to be
                    // covered again; he stands meanwhile.
                    for (int i = 0; i < 80 && waiting(ctx); i++) {
                        ctx.waitTicks(1);
                    }
                    if (shotsInHold == 0) {
                        shotsInHold = cnum(ctx, "shots") - shots0;
                    }
                    ctx.runOnClient(mc -> Mod.set(CFG, "setChargeMode", Mod.enumValue(MODE, "TOGGLE")));
                    chargeOff(ctx);
                    g = gap(server, ctx);
                    // A shot inside a hold: the hold sent the waiting answers at its start and the shot's ticks join its
                    // burst, so hold + shot exceed GrimAC's one lag allowance (Timer). Recorded, not failed.
                    // The shot's ticks count toward Hold Ticks, so the hold lets go inside the shot (wasHolding is then false).
                    rows.add(server, scenario, "(e) Hold-mode fire inside a hold C" + c, bank == c && shotsInHold == 1
                                    && num(ctx, "releasedHolds") > holds0,
                            String.format(Locale.ROOT, "bank %d, %d shot(s) (%d tick(s)), gap %.2f", bank,
                                    shotsInHold, cnum(ctx, "lastShotTicks"), g));
                }
            } finally {
                removeLatency(ctx);
                ctx.runOnClient(mc -> Mod.set(CFG, "setChargeMode", Mod.enumValue(MODE, "TOGGLE")));
                chargeOff(ctx);
                tearDown(ctx, gate);
            }
            rows.finish(scenario, name);
        });
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 2. Terrain x speed, the air, splits

    private record Terrain(String name, String kind, double minMove) {
    }

    private static final List<Terrain> TERRAINS = List.of(
            new Terrain("flat", "flat", 1.0),
            new Terrain("wall", "wall", 0.2),
            new Terrain("edge", "edge", 1.0),
            new Terrain("stairs", "stairs", 0.8),
            new Terrain("slabs", "slabs", 0.8),
            new Terrain("water", "water", 0.2),
            new Terrain("ladder", "ladder", 0.1),
            new Terrain("cobweb", "cobweb", 0.0),
            new Terrain("ice", "ice", 1.0),
            new Terrain("soul sand", "soulsand", 0.3));

    private record Speed(String name, boolean sprint, String effect, int amp) {
    }

    private static final List<Speed> SPEEDS = List.of(
            new Speed("walk", false, null, 0),
            new Speed("sprint", true, null, 0),
            new Speed("speed I", true, "minecraft:speed", 0),
            new Speed("speed II", true, "minecraft:speed", 1),
            new Speed("speed III", true, "minecraft:speed", 2),
            new Speed("speed IV", true, "minecraft:speed", 3),
            new Speed("slowness II", true, "minecraft:slowness", 1));

    /** Builds terrain {@code kind} from x0 + 3 (ahead of where he stands) along the lane z (3 wide). */
    private static void buildTerrain(TestServer s, String kind, int x0, int z) {
        int y = SURFACE_Y;
        int fy = y - 1;
        int a = x0 + 3;
        int b = x0 + 30;
        String box = "%d %d %d %d %d %d";
        switch (kind) {
            case "wall" -> s.command("fill " + String.format(Locale.ROOT, box, a + 1, y, z - 1, a + 1, y + 3, z + 1) + " minecraft:stone");
            case "edge" -> {
                s.command("fill " + String.format(Locale.ROOT, box, a, fy - 6, z - 1, b, fy, z + 1) + " minecraft:air");
                s.command("fill " + String.format(Locale.ROOT, box, a, fy - 7, z - 1, b, fy - 7, z + 1) + " minecraft:stone");
            }
            case "stairs" -> {
                for (int i = 0; i < 8; i++) {
                    s.command("fill " + String.format(Locale.ROOT, box, a + i, y + i, z - 1, a + i, y + i, z + 1)
                            + " minecraft:stone_brick_stairs[facing=east]");
                    if (i > 0) {
                        s.command("fill " + String.format(Locale.ROOT, box, a + i, y, z - 1, a + i, y + i - 1, z + 1) + " minecraft:stone");
                    }
                }
                s.command("fill " + String.format(Locale.ROOT, box, a + 8, y, z - 1, b, y + 7, z + 1) + " minecraft:stone");
            }
            case "slabs" -> {
                for (int i = 0; i < 27; i += 2) {
                    s.command("fill " + String.format(Locale.ROOT, box, a + i, y, z - 1, a + i, y, z + 1) + " minecraft:stone_slab");
                }
            }
            case "water" -> s.command("fill " + String.format(Locale.ROOT, box, a, fy - 2, z - 1, b, fy, z + 1) + " minecraft:water");
            case "ladder" -> {
                s.command("fill " + String.format(Locale.ROOT, box, a + 1, y, z - 1, a + 1, y + 14, z + 1) + " minecraft:stone");
                s.command("fill " + String.format(Locale.ROOT, box, a, y, z, a, y + 14, z) + " minecraft:ladder[facing=west]");
            }
            case "cobweb" -> s.command("fill " + String.format(Locale.ROOT, box, a, y, z - 1, b, y, z + 1) + " minecraft:cobweb");
            case "ice" -> s.command("fill " + String.format(Locale.ROOT, box, x0 - 2, fy, z - 1, b, fy, z + 1) + " minecraft:ice");
            case "soulsand" -> s.command("fill " + String.format(Locale.ROOT, box, a, fy, z - 1, b, fy, z + 1) + " minecraft:soul_sand");
            default -> { }
        }
    }

    /**
     * 1027-blink-c-terrain: a 20-tick shot from flat ground into each terrain (a wall, an edge with a 6-block drop, stairs
     * up, slabs, water, a ladder, cobwebs, ice, soul sand, and flat as the control) at every speed (walk, sprint, Speed
     * I-IV, Slowness II). Speed III/IV shots run more than 9.5 blocks and split over two ticks.
     */
    private static void terrain(ClientGameTestContext ctx) {
        int x = -11300;
        int z = -6000;
        String name = "1027-blink-c-terrain";
        Scenario.runExpectingFlags(ctx, name, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            int x0 = x - 30;
            for (int i = 0; i < TERRAINS.size(); i++) {
                buildTerrain(server, TERRAINS.get(i).kind(), x0, z - 33 + 7 * i);
            }
            ctx.waitTicks(20);
            installLatency(ctx, scenario);
            boolean gate = setUp(ctx, 20);
            Rows rows = new Rows();
            String player = playerName(ctx);
            try {
                for (Speed sp : SPEEDS) {
                    if (sp.effect() != null) {
                        server.command("effect give " + player + " " + sp.effect() + " 600 " + sp.amp() + " true");
                    }
                    for (int i = 0; i < TERRAINS.size(); i++) {
                        Terrain t = TERRAINS.get(i);
                        tp(server, ctx, x0 + 0.5, SURFACE_Y, z - 33 + 7 * i + 0.5, -90f);
                        server.mark();
                        long stalls0 = cnum(ctx, "stallsSeen");
                        chargeOn(ctx);
                        long bank = waitBank(ctx, 20, 50);
                        // A stalled machine pauses banking: that bank measures the load, so fill it once more.
                        if (bank < 20 && BlinkTests.stalledSince(ctx, stalls0)) {
                            scenario.log(t.name() + " / " + sp.name() + ": server stall at bank " + bank + ", charging again");
                            chargeOff(ctx);
                            ctx.waitTicks(20);
                            chargeOn(ctx);
                            bank = waitBank(ctx, 20, 50);
                        }
                        long split0 = cnum(ctx, "shots");
                        double[] a = here(ctx);
                        double[] s = shoot(ctx, sp.sprint(), false);
                        ctx.waitTicks(3);
                        long shotsMade = cnum(ctx, "shots") - split0;
                        double moved = dist3(a, here(ctx));
                        ctx.waitTicks(20);
                        chargeOff(ctx);
                        double g = gap(server, ctx);
                        rows.add(server, scenario, t.name() + " / " + sp.name(), bank == 20 && s[2] == 20 && moved >= t.minMove()
                                        && g < 0.6, String.format(Locale.ROOT, "bank %d, %d tick(s) in %d shot(s), moved %.2f, gap %.2f",
                                bank, (long) s[2], shotsMade, moved, g));
                    }
                    if (sp.effect() != null) {
                        server.command("effect clear " + player);
                        ctx.waitTicks(5);
                    }
                }
            } finally {
                server.command("effect clear " + player);
                removeLatency(ctx);
                releaseKeys(ctx);
                chargeOff(ctx);
                tearDown(ctx, gate);
            }
            rows.finish(scenario, name);
        });
    }

    /**
     * 1027-blink-c-farblock: a wall 4 blocks from his box that the server opens while Charge holds the answers. GrimAC has
     * the gap only when the held answer goes, so the client must not show it sooner (a shot through it runs into blocks
     * GrimAC still has). Each row proves the change was held and applied after the shot.
     */
    private static void farBlock(ClientGameTestContext ctx) {
        int x = -12700;
        int z = -6000;
        String name = "1027-blink-c-farblock";
        Scenario.runExpectingFlags(ctx, name, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            int x0 = x - 30;
            ctx.waitTicks(20);
            installLatency(ctx, scenario);
            boolean gate = setUp(ctx, 20);
            Rows rows = new Rows();
            String player = playerName(ctx);
            net.minecraft.core.BlockPos wall = new net.minecraft.core.BlockPos(x0 + 5, SURFACE_Y, z);
            String box = String.format(Locale.ROOT, "%d %d %d %d %d %d", x0 + 5, SURFACE_Y, z - 1, x0 + 5, SURFACE_Y + 3, z + 1);
            try {
                for (int amp : new int[]{-1, 1}) {
                    server.command("fill " + box + " minecraft:stone");
                    if (amp >= 0) {
                        server.command("effect give " + player + " minecraft:speed 600 " + amp + " true");
                    }
                    tp(server, ctx, x0 + 0.5, SURFACE_Y, z + 0.5, -90f);
                    boolean built = ctx.computeOnClient(mc -> !mc.level.getBlockState(wall).isAir());
                    server.mark();
                    chargeOn(ctx);
                    long bank = waitBank(ctx, 20, 50);
                    long held0 = cnum(ctx, "heldBlocksApplied");
                    server.command("fill " + box + " minecraft:air");
                    boolean early = false;
                    for (int i = 0; i < 5 && !early; i++) {
                        ctx.waitTicks(1);
                        early = ctx.computeOnClient(mc -> mc.level.getBlockState(wall).isAir());
                    }
                    double[] a = here(ctx);
                    double[] s = shoot(ctx, true, false);
                    ctx.waitTicks(3);
                    double moved = dist3(a, here(ctx));
                    ctx.waitTicks(40);
                    chargeOff(ctx);
                    boolean open = ctx.computeOnClient(mc -> mc.level.getBlockState(wall).isAir());
                    long held = cnum(ctx, "heldBlocksApplied") - held0;
                    double g = gap(server, ctx);
                    rows.add(server, scenario, "wall opens / sprint" + (amp >= 0 ? " speed " + (amp + 1) : ""),
                            built && bank == 20 && s[2] == 20 && !early && held > 0 && open && g < 0.6,
                            String.format(Locale.ROOT, "wall built %s, bank %d, %d tick(s) shot, moved %.2f, shown before its answer"
                                    + " %s, held changes applied %d, open after %s, gap %.2f", built, bank, (long) s[2], moved, early,
                                    held, open, g));
                    if (amp >= 0) {
                        server.command("effect clear " + player);
                        ctx.waitTicks(5);
                    }
                }
            } finally {
                server.command("effect clear " + player);
                server.command("fill " + box + " minecraft:air");
                removeLatency(ctx);
                releaseKeys(ctx);
                chargeOff(ctx);
                tearDown(ctx, gate);
            }
            rows.finish(scenario, name);
        });
    }

    /**
     * 1027-blink-c-air: shots in the air - (a) fired with jump held (a sprint-jump shot), (b) fired at the top of a jump,
     * (c) fired 3 ticks into a fall off a 7-block edge, (d) a shot that runs off that edge, (e) Jump Boost II shot with jump
     * held; each sprinting and at Speed II.
     */
    private static void air(ClientGameTestContext ctx) {
        int x = -11400;
        int z = -6000;
        String name = "1027-blink-c-air";
        Scenario.runExpectingFlags(ctx, name, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            int x0 = x - 30;
            buildTerrain(server, "edge", x0, z + 10);
            ctx.waitTicks(20);
            installLatency(ctx, scenario);
            boolean gate = setUp(ctx, 20);
            Rows rows = new Rows();
            String player = playerName(ctx);
            try {
                for (int sp = 0; sp < 2; sp++) {
                    String spName = sp == 0 ? "sprint" : "speed II";
                    if (sp == 1) {
                        server.command("effect give " + player + " minecraft:speed 600 1 true");
                    }
                    for (String kind : new String[]{"jump held", "jump apex", "falling", "run off edge", "jump boost"}) {
                        boolean edge = kind.equals("falling") || kind.equals("run off edge");
                        double lz = edge ? z + 10.5 : z - 10.5;
                        tp(server, ctx, edge ? x0 + 0.5 : x0 + 0.5, SURFACE_Y, lz, -90f);
                        if (kind.equals("jump boost")) {
                            server.command("effect give " + player + " minecraft:jump_boost 600 1 true");
                            ctx.waitTicks(40);
                        }
                        server.mark();
                        chargeOn(ctx);
                        long bank = waitBank(ctx, 20, 50);
                        double[] a = here(ctx);
                        double[] s;
                        if (kind.equals("jump apex")) {
                            ctx.getInput().holdKey(o -> o.keyJump);
                            ctx.waitTicks(1);
                            ctx.getInput().releaseKey(o -> o.keyJump);
                            ctx.waitTicks(5);
                            s = shoot(ctx, true, false);
                        } else if (kind.equals("falling")) {
                            // Walk off the edge (2.5 blocks ahead) without firing, then fire 3 ticks into the fall.
                            ctx.getInput().holdKey(o -> o.keyUp);
                            boolean fell = false;
                            for (int i = 0; i < 40 && !fell; i++) {
                                ctx.waitTicks(1);
                                fell = ctx.computeOnClient(mc -> !mc.player.onGround() && mc.player.getDeltaMovement().y < -0.1);
                            }
                            ctx.getInput().releaseKey(o -> o.keyUp);
                            ctx.waitTicks(2);
                            s = shoot(ctx, true, false);
                        } else {
                            s = shoot(ctx, true, kind.equals("jump held") || kind.equals("jump boost"));
                        }
                        ctx.waitTicks(40);
                        chargeOff(ctx);
                        double g = gap(server, ctx);
                        double moved = dist3(a, here(ctx));
                        rows.add(server, scenario, kind + " / " + spName, bank == 20 && s[2] == 20 && moved > 2 && g < 0.6,
                                String.format(Locale.ROOT, "bank %d, %d tick(s) in %d shot(s), %.2f in the firing tick(s), %.2f in "
                                        + "all, gap %.2f", bank, (long) s[2], (long) s[1], s[0], moved, g));
                        if (kind.equals("jump boost")) {
                            server.command("effect clear " + player + " minecraft:jump_boost");
                        }
                    }
                }
            } finally {
                server.command("effect clear " + player);
                removeLatency(ctx);
                releaseKeys(ctx);
                chargeOff(ctx);
                tearDown(ctx, gate);
            }
            rows.finish(scenario, name);
        });
    }

    /**
     * 1027-blink-c-split: shots longer than 9.5 blocks run over two ticks (the vanilla server sets back more than 10 blocks
     * in one of its ticks). Speed III and IV, sprinting and sprint-jumping, at 0/50/150/300 ms: the shot must split (two
     * shot lines, 20 ticks in all), the server must follow it all the way, and GrimAC must say nothing.
     */
    private static void split(ClientGameTestContext ctx) {
        int x = -11500;
        int z = -6000;
        String name = "1027-blink-c-split";
        Scenario.runExpectingFlags(ctx, name, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            boolean gate = setUp(ctx, 20);
            Rows rows = new Rows();
            String player = playerName(ctx);
            try {
                int lane = 0;
                for (int ms : new int[]{0, 50, 150, 300}) {
                    ctx.runOnClient(mc -> {
                        Latency.remove();
                        if (ms > 0) {
                            Latency.install(ms);
                        }
                    });
                    ctx.waitTicks(20);
                    for (int amp : new int[]{2, 3}) {
                        server.command("effect give " + player + " minecraft:speed 600 " + amp + " true");
                        for (boolean jump : new boolean[]{false, true}) {
                            tp(server, ctx, x - 30.5, SURFACE_Y, z - 30.5 + 6 * (lane++ % 11), -90f);
                            ctx.waitTicks(ms / 25);
                            server.mark();
                            chargeOn(ctx);
                            long bank = waitBank(ctx, 20, 50);
                            double[] srv0 = serverPos(server, ctx, player);
                            ctx.getInput().holdKey(o -> o.keyUp);
                            ctx.getInput().holdKey(o -> o.keySprint);
                            ctx.waitTicks(6);
                            long lm = LogTap.mark();
                            double[] a = here(ctx);
                            double[] s = shoot(ctx, true, jump);
                            ctx.waitTicks(30 + ms / 25);
                            double[] srv1 = serverPos(server, ctx, player);
                            chargeOff(ctx);
                            double g = gap(server, ctx);
                            double moved = flat(a, srv1);
                            long splits = LogTap.since(lm).stream().filter(l -> l.contains("SPLIT:")).count();
                            rows.add(server, scenario, ms + " ms speed " + (amp + 1) + (jump ? " jump" : ""), bank == 20
                                            && flat(srv0, srv1) > 9.5 && g < 0.6,
                                    String.format(Locale.ROOT, "bank %d, %d split(s), %.2f over the two ticks, server "
                                            + "moved %.2f, gap %.2f", bank, splits, s[0], flat(srv0, srv1), g));
                        }
                        server.command("effect clear " + player);
                        ctx.waitTicks(5);
                    }
                }
            } finally {
                server.command("effect clear " + player);
                removeLatency(ctx);
                releaseKeys(ctx);
                chargeOff(ctx);
                tearDown(ctx, gate);
            }
            rows.finish(scenario, name);
        });
    }

    /**
     * 1027-blink-c-p3sim: the GrimAC alerts in the owner's p3sim log (2026-10-27 16:54-16:55). (a) Post "entity action":
     * sprint flipping while the bank fills (AP3's frozen charge does it) - an action sent in a banked tick sat after his
     * last sent move. (b)/(c) Simulation 2.07 decaying: an explosion pushes him while Charge holds the answers - with a
     * full bank, and with an empty one (his case: a superboom right after a shot). A row is bad if GrimAC says anything
     * or client and server end apart; (b) also fires the bank afterwards and needs it to land.
     */
    private static void p3simAlerts(ClientGameTestContext ctx) {
        int x = -11450;
        int z = -6200;
        String name = "1027-blink-c-p3sim";
        Scenario.runExpectingFlags(ctx, name, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            installLatency(ctx, scenario);
            boolean gate = setUp(ctx, 20);
            Rows rows = new Rows();
            String player = playerName(ctx);
            try {
                server.command("effect give " + player + " minecraft:resistance 600 4 true");
                int lane = 0;
                for (int rep = 0; rep < 3; rep++) {
                    // (a) sprint flips while banking
                    tp(server, ctx, x - 20.5, SURFACE_Y, z - 30.5 + 6 * (lane++ % 11), -90f);
                    server.mark();
                    chargeOn(ctx);
                    for (int t = 0; t < 40; t++) {
                        boolean on = (t / 2) % 2 == 0;
                        ctx.runOnClient(mc -> mc.player.setSprinting(on));
                        ctx.waitTicks(1);
                    }
                    ctx.runOnClient(mc -> mc.player.setSprinting(false));
                    long bankA = cnum(ctx, "banked");
                    ctx.waitTicks(30);
                    chargeOff(ctx);
                    double g = gap(server, ctx);
                    rows.add(server, scenario, "(a) sprint flips while banking #" + rep, bankA >= 15 && g < 0.5,
                            String.format(Locale.ROOT, "bank %d, gap %.2f", bankA, g));
                    ctx.waitTicks(20);
                    // (b) explosion with a full bank, then the shot
                    for (boolean full : new boolean[]{true, false}) {
                        tp(server, ctx, x - 20.5, SURFACE_Y, z - 30.5 + 6 * (lane++ % 11), -90f);
                        server.mark();
                        chargeOn(ctx);
                        long bank = full ? waitBank(ctx, 20, 60) : 0;
                        if (!full) {
                            // Empty bank, answers still held: walk while charging so nothing banks.
                            ctx.getInput().holdKey(o -> o.keyUp);
                            ctx.waitTicks(25);
                        }
                        double[] here = here(ctx);
                        long pushes0 = cnumOr(ctx, "pushReleases");
                        server.command(String.format(Locale.ROOT, "summon minecraft:tnt %.2f %.2f %.2f {fuse:0}",
                                here[0] - 1.5, here[1], here[2] + 0.5));
                        ctx.waitTicks(40);
                        releaseKeys(ctx);
                        long pushes = cnumOr(ctx, "pushReleases") - pushes0;
                        double[] s = full ? shoot(ctx, true, false) : new double[]{0, 0, 0};
                        ctx.waitTicks(30);
                        chargeOff(ctx);
                        g = gap(server, ctx);
                        rows.add(server, scenario, (full ? "(b) explosion, bank 20, then shot" : "(c) explosion, bank empty")
                                        + " #" + rep, (!full || (bank == 20 && s[2] == 20)) && g < 0.5,
                                String.format(Locale.ROOT, "bank %d, push releases %d, shot %d tick(s) %.2f, gap %.2f",
                                        bank, pushes, (long) s[2], s[0], g));
                        ctx.waitTicks(20);
                    }
                    // (d) a server correction in the middle of a split shot (owner's p3sim log 16:54:51-53: a correction
                    // mid-shot, a teleport hold of 51 packets let go, Simulation .336/.187/.163): Speed IV, the full bank
                    // fired sprinting, and one tick after the first part the server moves him 3 blocks back.
                    server.command("effect give " + player + " minecraft:speed 600 3 true");
                    tp(server, ctx, x - 30.5, SURFACE_Y, z - 30.5 + 6 * (lane++ % 11), -90f);
                    server.mark();
                    chargeOn(ctx);
                    long bankD = waitBank(ctx, 20, 60);
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.getInput().holdKey(o -> o.keySprint);
                    ctx.waitTicks(4);
                    long tpsD = cnum(ctx, "movingTeleports");
                    ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.TRUE));
                    ctx.waitTicks(1);
                    ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.FALSE));
                    ctx.waitTicks(1);
                    // From the console "~" is the world spawn: run it at the player.
                    server.command("execute as " + player + " at @s run tp @s ~-3 ~ ~");
                    ctx.waitTicks(40);
                    releaseKeys(ctx);
                    ctx.waitTicks(30);
                    long corr = cnum(ctx, "movingTeleports") - tpsD;
                    chargeOff(ctx);
                    server.command("effect clear " + player + " minecraft:speed");
                    double gD = gap(server, ctx);
                    rows.add(server, scenario, "(d) correction mid-shot #" + rep, bankD == 20 && corr >= 1 && gD < 0.5,
                            String.format(Locale.ROOT, "bank %d, server teleports %d, gap %.2f", bankD, corr, gD));
                    ctx.waitTicks(20);
                }
            } finally {
                server.command("effect clear " + player);
                removeLatency(ctx);
                releaseKeys(ctx);
                chargeOff(ctx);
                tearDown(ctx, gate);
            }
            rows.finish(scenario, name);
        });
    }

    /**
     * 1027-blink-c-jitter (owner 2026-11-01: "if your ping spikes it just drops that extra one or something to blink the
     * most amount possible"): full 20-tick shots while the latency swings 30-150 ms above a base of 50, 150 and 300 ms (a new
     * random delay every tick, both ways for every third shot through a stalled client connection). A row is bad if GrimAC
     * says anything (TimerLimit above all), if fewer than 20 ticks fired in all, or if the server did not follow him.
     */
    private static void jitter(ClientGameTestContext ctx) {
        int x = -11450;
        int z = -6400;
        String name = "1027-blink-c-jitter";
        Scenario.runExpectingFlags(ctx, name, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            boolean gate = setUp(ctx, 20);
            Rows rows = new Rows();
            String player = playerName(ctx);
            java.util.Random rnd = new java.util.Random(1101);
            int firedRows = 0;
            try {
                int lane = 0;
                server.command("effect give " + player + " minecraft:speed 600 1 true");
                for (int base : new int[]{50, 150, 300}) {
                    ctx.runOnClient(mc -> {
                        Latency.remove();
                        Latency.install(base);
                    });
                    ctx.waitTicks(20);
                    for (int rep = 0; rep < 6; rep++) {
                        tp(server, ctx, x - 30.5, SURFACE_Y, z - 30.5 + 6 * (lane++ % 11), -90f);
                        ctx.waitTicks(10 + base / 25);
                        server.mark();
                        chargeOn(ctx);
                        long bank = waitBank(ctx, 20, 60);
                        double[] srv0 = serverPos(server, ctx, player);
                        double[] c0 = here(ctx);
                        long ticks0 = cnum(ctx, "shotTicks");
                        long left0 = cnumOr(ctx, "coverLeftTicks");
                        long lm = LogTap.mark();
                        ctx.getInput().holdKey(o -> o.keyUp);
                        ctx.getInput().holdKey(o -> o.keySprint);
                        // The swings start a second before the shot, so the measure sees them.
                        for (int t = 0; t < 20; t++) {
                            int ms = base + 30 + rnd.nextInt(121);
                            ctx.runOnClient(mc -> Latency.install(ms));
                            ctx.waitTicks(1);
                        }
                        final boolean stall = rep % 3 == 2;
                        ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.TRUE));
                        ctx.waitTicks(1);
                        ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.FALSE));
                        if (stall) {
                            netStall(ctx, 60 + rnd.nextInt(61));
                        }
                        long t0 = System.currentTimeMillis();
                        long lastTicks = ticks0;
                        long lastChangeMs = 0;
                        for (int t = 0; t < 40; t++) {
                            int ms = base + 30 + rnd.nextInt(121);
                            ctx.runOnClient(mc -> Latency.install(ms));
                            ctx.waitTicks(1);
                            long now = cnum(ctx, "shotTicks");
                            if (now != lastTicks) {
                                lastTicks = now;
                                lastChangeMs = System.currentTimeMillis() - t0;
                            }
                        }
                        ctx.runOnClient(mc -> Latency.install(base));
                        releaseKeys(ctx);
                        ctx.waitTicks(20 + base / 25);
                        long fired = cnum(ctx, "shotTicks") - ticks0;
                        long kept = cnumOr(ctx, "coverLeftTicks") - left0;
                        double[] srv1 = serverPos(server, ctx, player);
                        double moved = flat(c0, here(ctx));
                        chargeOff(ctx);
                        double g = gap(server, ctx);
                        // Since blinklag-1104 a ping gap over 150 ms holds the shot until its ticks are backed again, and a
                        // player who keeps moving never is: the shot then waits with its bank kept (no flag) and is the same row.
                        boolean held = LogTap.since(lm).stream().anyMatch(l -> l.contains("waits for the bank to be covered"));
                        firedRows += fired == 20 ? 1 : 0;
                        rows.add(server, scenario, "base " + base + " ms, shot " + rep + (stall ? " + stall" : ""),
                                bank == 20 && (fired == 20 || fired == 0 && held) && g < 0.6,
                                String.format(Locale.ROOT, "bank %d, fired %d, %d held for cover (last part %d ms after the "
                                        + "first), client moved %.2f, server moved %.2f, gap %.2f", bank, fired, kept,
                                        lastChangeMs, moved, flat(srv0, srv1), g));
                        ctx.waitTicks(10);
                    }
                }
                check(firedRows > 0, name + ": no shot fired in any row (all were held for cover)");
            } finally {
                server.command("effect clear " + player);
                removeLatency(ctx);
                releaseKeys(ctx);
                chargeOff(ctx);
                tearDown(ctx, gate);
            }
            rows.finish(scenario, name);
        });
    }

    /**
     * 1027-blink-c-slowserver: the owner's p3sim lag-backs (2026-10-27 16:28): a split 20-tick shot whose parts and his own
     * ticks between them land in one server tick when the server's ticks come late, and vanilla's "moved too quickly"
     * (more than 5 moves in a server tick allow 10 blocks from where it began) puts him back mid-shot. The server runs at
     * 20, 14 and 9 ticks a second ({@code /tick rate}); he sprints at Speed III and IV, with and without jump. A row is bad
     * if the server teleported him at all during or right after the shot, or client and server end apart.
     */
    private static void slowServer(ClientGameTestContext ctx) {
        int x = -11450;
        int z = -6000;
        String name = "1027-blink-c-slowserver";
        Scenario.runExpectingFlags(ctx, name, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            installLatency(ctx, scenario);
            boolean gate = setUp(ctx, 20);
            Rows rows = new Rows();
            String player = playerName(ctx);
            int firedRows = 0;
            try {
                int lane = 0;
                for (int rate : new int[]{20, 9}) {
                    server.command("tick rate " + rate);
                    ctx.waitTicks(10);
                    for (int amp : new int[]{2, 3}) {
                        server.command("effect give " + player + " minecraft:speed 600 " + amp + " true");
                        for (boolean jump : new boolean[]{false, true}) {
                            for (int stall : new int[]{0, 60, 120, 200}) {
                                int rep = stall;
                                tp(server, ctx, x - 35.5, SURFACE_Y, z - 30.5 + 6 * (lane++ % 11), -90f);
                                server.mark();
                                chargeOn(ctx);
                                long bank = waitBank(ctx, 20, 60);
                                double[] srv0 = serverPos(server, ctx, player);
                                ctx.getInput().holdKey(o -> o.keyUp);
                                ctx.getInput().holdKey(o -> o.keySprint);
                                ctx.waitTicks(6);
                                long tps0 = cnum(ctx, "movingTeleports");
                                long lm = LogTap.mark();
                                long ticks0 = cnum(ctx, "shotTicks");
                                if (jump) {
                                    ctx.getInput().holdKey(o -> o.keyJump);
                                }
                                ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.TRUE));
                                ctx.waitTicks(1);
                                ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.FALSE));
                                ctx.waitTicks(1);
                                if (stall > 0) {
                                    // Uplink jitter: the client's sends wait in its netty loop, then go out in a burst.
                                    netStall(ctx, stall);
                                }
                                ctx.waitTicks(1);
                                for (int i = 0; i < 60 && ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(CHARGE, "shotPending")); i++) {
                                    ctx.waitTicks(1);
                                }
                                long shotTicks = cnum(ctx, "shotTicks") - ticks0;
                                ctx.waitTicks(12);
                                long tps = cnum(ctx, "movingTeleports") - tps0;
                                releaseKeys(ctx);
                                ctx.waitTicks(20);
                                double[] srv1 = serverPos(server, ctx, player);
                                chargeOff(ctx);
                                double g = gap(server, ctx);
                                long parts = LogTap.since(lm).stream().filter(l -> l.contains("charge SHOT (")).count();
                                boolean held = LogTap.since(lm).stream().anyMatch(l -> l.contains("waits for the bank to be covered"));
                                firedRows += shotTicks == 20 ? 1 : 0;
                                rows.add(server, scenario, "tick rate " + rate + ", speed " + (amp + 1) + (jump ? " jump" : "")
                                                + ", uplink stall " + rep + " ms",
                                        bank == 20 && (shotTicks == 20 || shotTicks == 0 && held) && tps == 0 && g < 0.6,
                                        String.format(Locale.ROOT, "bank %d, %d tick(s) in %d part(s), server teleports %d, "
                                                + "server moved %.2f, gap %.2f", bank, shotTicks, parts, tps,
                                                flat(srv0, srv1), g),
                                        !scenario.flags().isEmpty()
                                                && scenario.flags().stream().allMatch(f -> f.contains("BadPacketsR")));
                                ctx.waitTicks(10);
                            }
                        }
                        server.command("effect clear " + player);
                        ctx.waitTicks(5);
                    }
                }
                check(firedRows > 0, name + ": no shot fired in any row (all were held for cover)");
            } finally {
                server.command("tick rate 20");
                server.command("effect clear " + player);
                removeLatency(ctx);
                releaseKeys(ctx);
                chargeOff(ctx);
                tearDown(ctx, gate);
            }
            rows.finish(scenario, name);
        });
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 3. Menus in every state

    private static void openInventory(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc,
                new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
    }

    private static void closeScreen(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if (mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) {
                mc.player.closeContainer();
            }
            dev.testkit.compat.McCompat.setScreen(mc, null);
        });
    }

    /**
     * 1027-blink-c-menus: a screen in each state - (a) the bank half full: inventory 20 ticks (it keeps filling), (b) armed:
     * inventory open with W down does not fire, closing it does, (c) the second half of a split shot runs with the
     * inventory opened between its two ticks, (d) a hold while charging with a chest opened and clicked inside it, then the
     * shot once backed, (e) pause screen with a full bank for 2 s, then a shot, (f) chat open while holding.
     */
    private static void menus(ClientGameTestContext ctx) {
        int x = -11600;
        int z = -6000;
        String name = "1027-blink-c-menus";
        Scenario.runExpectingFlags(ctx, name, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            installLatency(ctx, scenario);
            boolean gate = setUp(ctx, 20);
            Rows rows = new Rows();
            dev.testkit.gametest.hx.Hx hx = null;
            String player = playerName(ctx);
            try {
                hx = dev.testkit.gametest.hx.Hx.connect();
                // (a)
                tp(server, ctx, x - 20.5, SURFACE_Y, z - 20.5, -90f);
                server.mark();
                chargeOn(ctx);
                ctx.waitTicks(8);
                long bankA0 = cnum(ctx, "banked");
                openInventory(ctx);
                ctx.waitTicks(20);
                long bankA1 = cnum(ctx, "banked");
                closeScreen(ctx);
                ctx.waitTicks(5);
                double[] s = shoot(ctx, true, false);
                ctx.waitTicks(10);
                chargeOff(ctx);
                double g = gap(server, ctx);
                rows.add(server, scenario, "(a) filling, inventory", bankA0 < 20 && bankA1 == 20 && s[2] == 20 && g < 0.5,
                        String.format(Locale.ROOT, "bank %d before, %d in the inventory, shot %d, gap %.2f", bankA0, bankA1,
                                (long) s[2], g));
                // (b)
                tp(server, ctx, x - 20.5, SURFACE_Y, z - 14.5, -90f);
                server.mark();
                chargeOn(ctx);
                waitBank(ctx, 20, 50);
                pressCharge(ctx);
                boolean arm = armed(ctx);
                openInventory(ctx);
                ctx.getInput().holdKey(o -> o.keyUp);
                ctx.getInput().holdKey(o -> o.keySprint);
                long shots0 = cnum(ctx, "shots");
                ctx.waitTicks(10);
                boolean firedUnder = cnum(ctx, "shots") > shots0;
                closeScreen(ctx);
                ctx.waitTicks(3);
                boolean firedAfter = cnum(ctx, "shots") > shots0;
                releaseKeys(ctx);
                ctx.waitTicks(10);
                chargeOff(ctx);
                g = gap(server, ctx);
                rows.add(server, scenario, "(b) armed, inventory", arm && !firedUnder && firedAfter && g < 0.5,
                        String.format(Locale.ROOT, "armed %s, fired under the screen %s, after it %s (%d tick(s)), gap %.2f", arm,
                                firedUnder, firedAfter, cnum(ctx, "lastShotTicks"), g));
                // (c)
                server.command("effect give " + player + " minecraft:speed 600 3 true");
                tp(server, ctx, x - 30.5, SURFACE_Y, z - 8.5, -90f);
                server.mark();
                chargeOn(ctx);
                waitBank(ctx, 20, 50);
                shots0 = cnum(ctx, "shots");
                ctx.getInput().holdKey(o -> o.keyUp);
                ctx.getInput().holdKey(o -> o.keySprint);
                ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.TRUE));
                ctx.waitTicks(1);
                ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.FALSE));
                openInventory(ctx);
                ctx.waitTicks(3);
                long shotsC = cnum(ctx, "shots") - shots0;
                closeScreen(ctx);
                releaseKeys(ctx);
                ctx.waitTicks(20);
                chargeOff(ctx);
                server.command("effect clear " + player);
                g = gap(server, ctx);
                rows.add(server, scenario, "(c) split shot, inventory between", shotsC == 2 && g < 0.6,
                        String.format(Locale.ROOT, "%d shot line(s), gap %.2f", shotsC, g));
                // (d)
                tp(server, ctx, x - 20.5, SURFACE_Y, z - 2.5, -90f);
                server.mark();
                chargeOn(ctx);
                long bankD = waitBank(ctx, 20, 50);
                long ev0 = hx.head();
                holdDown(ctx);
                ctx.waitTicks(2);
                hx.menu("Blink Campaign Chest", 3, java.util.Map.of(11, "minecraft:stone"), null);
                boolean opened = false;
                for (int t = 0; t < 10 && !opened; t++) {
                    ctx.waitTicks(1);
                    opened = BlinkTests.menuOpen(ctx);
                }
                BlinkTests.clickSlot(ctx, 11);
                ctx.waitTicks(2);
                closeScreen(ctx);
                for (int t = 0; t < 20 && holding(ctx); t++) {
                    ctx.waitTicks(1);
                }
                holdUp(ctx);
                long clicks = hx.events(ev0, "menu.click").size();
                ctx.waitTicks(28);
                s = shoot(ctx, true, false);
                ctx.waitTicks(10);
                chargeOff(ctx);
                g = gap(server, ctx);
                rows.add(server, scenario, "(d) hold + chest while charging", bankD == 20 && opened && clicks >= 1 && s[2] == 20
                        && g < 0.5, String.format(Locale.ROOT, "bank %d, chest %s, %d click(s), shot %d tick(s), gap %.2f", bankD,
                        opened, clicks, (long) s[2], g));
                // (e)
                tp(server, ctx, x - 20.5, SURFACE_Y, z + 3.5, -90f);
                server.mark();
                chargeOn(ctx);
                waitBank(ctx, 20, 50);
                ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.PauseScreen(true)));
                ctx.waitTicks(40);
                closeScreen(ctx);
                long bankE = cnum(ctx, "banked");
                s = shoot(ctx, true, false);
                ctx.waitTicks(10);
                chargeOff(ctx);
                g = gap(server, ctx);
                rows.add(server, scenario, "(e) pause with a full bank", bankE == 20 && s[2] == 20 && g < 0.5,
                        String.format(Locale.ROOT, "bank %d after, shot %d, gap %.2f", bankE, (long) s[2], g));
                // (f)
                tp(server, ctx, x - 20.5, SURFACE_Y, z + 9.5, -90f);
                server.mark();
                long holds0 = num(ctx, "releasedHolds");
                ctx.getInput().holdKey(o -> o.keyUp);
                holdDown(ctx);
                ctx.waitTicks(3);
                ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.ChatScreen("", false)));
                ctx.waitTicks(5);
                boolean heldUnderChat = holding(ctx);
                closeScreen(ctx);
                for (int t = 0; t < 20 && holding(ctx); t++) {
                    ctx.waitTicks(1);
                }
                holdUp(ctx);
                releaseKeys(ctx);
                ctx.waitTicks(5);
                g = gap(server, ctx);
                rows.add(server, scenario, "(f) chat while holding", heldUnderChat && num(ctx, "releasedHolds") > holds0 && g < 0.5,
                        String.format(Locale.ROOT, "held under chat %s, gap %.2f", heldUnderChat, g));
                // (g0) the control for (g): Charge off, sprinting into the same teleport, keys up, the same clicks.
                {
                    tp(server, ctx, x - 20.5, SURFACE_Y, z + 27.5, -90f);
                    server.mark();
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.getInput().holdKey(o -> o.keySprint);
                    ctx.waitTicks(6);
                    server.command(String.format(Locale.ROOT, "execute as %s at @s run tp @s ~ ~ ~3", player));
                    ctx.waitTicks(3);
                    releaseKeys(ctx);
                    long ev0g = hx.head();
                    hx.menu("Blink Campaign Chest 3", 3, java.util.Map.of(11, "minecraft:stone", 13, "minecraft:dirt"), null);
                    boolean op = false;
                    for (int t = 0; t < 10 && !op; t++) {
                        ctx.waitTicks(1);
                        op = BlinkTests.menuOpen(ctx);
                    }
                    BlinkTests.clickSlot(ctx, 11);
                    ctx.waitTicks(1);
                    BlinkTests.clickSlot(ctx, 13);
                    ctx.waitTicks(40);
                    long cl = hx.events(ev0g, "menu.click").size();
                    ctx.runOnClient(mc -> {
                        if (dev.testkit.compat.McCompat.screen(mc) != null) {
                            dev.testkit.compat.McCompat.screen(mc).onClose();
                        }
                    });
                    ctx.waitTicks(40);
                    g = gap(server, ctx);
                    rows.add(server, scenario, "(g0) control: no charge, sprint, tp, click", op && cl >= 2 && g < 0.5,
                            String.format(Locale.ROOT, "%d click(s) reached the server, gap %.2f", cl, g), true);
                }
                // (g)/(h) a chest clicked right after a teleport while charging (its confirm went at once with the waiting
                // answers, blinktp-1111): walking into the teleport, and standing.
                for (boolean walking : new boolean[]{true, false}) {
                    String lbl = walking ? "(g) click in a teleport hold, walking" : "(h) click in a teleport hold, standing";
                    tp(server, ctx, x - 20.5, SURFACE_Y, z + 15.5 + (walking ? 0 : 6), -90f);
                    if (walking) {
                        server.mark(); // the control's; (h) judges the teleport after (g)'s kept one
                    }
                    chargeOn(ctx);
                    long bankG = waitBank(ctx, 20, 50);
                    if (walking) {
                        ctx.getInput().holdKey(o -> o.keyUp);
                        ctx.getInput().holdKey(o -> o.keySprint);
                        ctx.waitTicks(6);
                    }
                    long batches0G = cnum(ctx, "teleportBatches");
                    server.command(String.format(Locale.ROOT, "execute as %s at @s run tp @s ~ ~ ~3", player));
                    for (int t = 0; t < 20 && cnum(ctx, "teleportBatches") == batches0G; t++) {
                        ctx.waitTicks(1);
                    }
                    releaseKeys(ctx);
                    boolean inHold = cnum(ctx, "teleportBatches") > batches0G; // the confirm went at once (no teleport hold since blinktp-1111)
                    long evG = hx.head();
                    hx.menu("Blink Campaign Chest 2", 3, java.util.Map.of(11, "minecraft:stone", 13, "minecraft:dirt"), null);
                    boolean openedG = false;
                    for (int t = 0; t < 10 && !openedG; t++) {
                        ctx.waitTicks(1);
                        openedG = BlinkTests.menuOpen(ctx);
                    }
                    BlinkTests.clickSlot(ctx, 11);
                    ctx.waitTicks(1);
                    BlinkTests.clickSlot(ctx, 13);
                    ctx.waitTicks(40);
                    long clicksG = hx.events(evG, "menu.click").size();
                    ctx.runOnClient(mc -> {
                        if (dev.testkit.compat.McCompat.screen(mc) != null) {
                            dev.testkit.compat.McCompat.screen(mc).onClose();
                        }
                    });
                    ctx.waitTicks(60);
                    long bankAfter = cnum(ctx, "banked");
                    chargeOff(ctx);
                    g = gap(server, ctx);
                    rows.add(server, scenario, lbl, bankG == 20 && openedG && clicksG >= 2 && g < 0.5,
                            String.format(Locale.ROOT, "bank %d (after %d), teleport confirmed at once %s, %d click(s) "
                                    + "reached the server, gap %.2f", bankG, bankAfter, inHold, clicksG, g));
                }
            } finally {
                closeScreen(ctx);
                server.command("effect clear " + player);
                if (hx != null) {
                    hx.close();
                }
                removeLatency(ctx);
                releaseKeys(ctx);
                chargeOff(ctx);
                tearDown(ctx, gate);
            }
            rows.finish(scenario, name);
        });
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 4. The kept teleport, by delay

    /**
     * 1027-blink-c-tpsprint (isolating menus (g)): a server teleport (relative "~ ~ ~3" or absolute) that lands while he is
     * sprinting, with Charge off and on, then keys up 3 ticks later or sprinting on for 20, with and without a chest click
     * inside the second after it. Every row must be clean; the server must end where the client is.
     */
    private static void tpSprint(ClientGameTestContext ctx) {
        int x = -11900;
        int z = -6000;
        String name = "1027-blink-c-tpsprint";
        Scenario.runExpectingFlags(ctx, name, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            installLatency(ctx, scenario);
            boolean gate = setUp(ctx, 20);
            Rows rows = new Rows();
            dev.testkit.gametest.hx.Hx hx = null;
            String player = playerName(ctx);
            try {
                hx = dev.testkit.gametest.hx.Hx.connect();
                int lane = 0;
                for (boolean charge : new boolean[]{false, true}) {
                    for (String tpKind : new String[]{"relative", "absolute"}) {
                        for (String after : new String[]{"keys up", "sprint on", "keys up + click"}) {
                            double lz = z - 30.5 + 6 * (lane++ % 11);
                            tp(server, ctx, x - 25.5, SURFACE_Y, lz, -90f); // judged: the teleport after a kept one
                            long bank = 0;
                            if (charge) {
                                chargeOn(ctx);
                                bank = waitBank(ctx, 20, 60);
                            }
                            ctx.getInput().holdKey(o -> o.keyUp);
                            ctx.getInput().holdKey(o -> o.keySprint);
                            ctx.waitTicks(6);
                            double[] c0 = here(ctx);
                            if ("relative".equals(tpKind)) {
                                server.command(String.format(Locale.ROOT, "execute as %s at @s run tp @s ~ ~ ~3", player));
                            } else {
                                server.command(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f", player, c0[0] + 2.0,
                                        (double) SURFACE_Y, lz + 3));
                            }
                            ctx.waitTicks(3);
                            long clicks = -1;
                            if (!"sprint on".equals(after)) {
                                releaseKeys(ctx);
                            }
                            if ("keys up + click".equals(after)) {
                                long ev = hx.head();
                                hx.menu("Blink Tp Chest", 3, java.util.Map.of(11, "minecraft:stone"), null);
                                for (int t = 0; t < 10 && !BlinkTests.menuOpen(ctx); t++) {
                                    ctx.waitTicks(1);
                                }
                                BlinkTests.clickSlot(ctx, 11);
                                ctx.waitTicks(30);
                                clicks = hx.events(ev, "menu.click").size();
                                ctx.runOnClient(mc -> {
                                    if (dev.testkit.compat.McCompat.screen(mc) != null) {
                                        dev.testkit.compat.McCompat.screen(mc).onClose();
                                    }
                                });
                            } else {
                                ctx.waitTicks(20);
                                releaseKeys(ctx);
                            }
                            ctx.waitTicks(40);
                            chargeOff(ctx);
                            double g = gap(server, ctx);
                            rows.add(server, scenario, (charge ? "charging" : "Charge off") + ", " + tpKind + " tp, " + after,
                                    (!charge || bank == 20) && g < 0.5 && clicks != 0,
                                    String.format(Locale.ROOT, "bank %d, clicks %d, gap %.2f", bank, clicks, g));
                            ctx.waitTicks(20);
                        }
                    }
                }
            } finally {
                closeScreen(ctx);
                if (hx != null) {
                    hx.close();
                }
                removeLatency(ctx);
                releaseKeys(ctx);
                chargeOff(ctx);
                tearDown(ctx, gate);
            }
            rows.finish(scenario, name);
        });
    }

    /**
     * 1027-blink-c-keep-delay: the bank is kept through every teleport and nothing flags for it (killer560 2026-10-27 and
     * 2026-11-11). Bank 20, a server teleport of 4 blocks (and one in place), then a 20-tick shot D ticks later, D = 2..200:
     * the teleport's confirm goes out behind the held ping answers, every shot runs whole on the wire and the server follows
     * it. Another teleport after each, because GrimAC counts a kept
     * one's late answer (BadPacketsN) at the next. Charge off (the control): the same teleport and a walk.
     */
    private static void keepDelay(ClientGameTestContext ctx) {
        int x = -11700;
        int z = -6000;
        String name = "1027-blink-c-keep-delay";
        Scenario.run(ctx, name, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            installLatency(ctx, scenario);
            boolean gate = setUp(ctx, 20);
            Rows rows = new Rows();
            String player = playerName(ctx);
            try {
                int lane = 0;
                // Control: Charge off, the same teleport, a sprint.
                tp(server, ctx, x - 20.5, SURFACE_Y, z - 30.5, -90f);
                server.command(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f", player, x - 16.5, (double) SURFACE_Y, z - 30.5));
                ctx.waitTicks(20);
                ctx.getInput().holdKey(o -> o.keyUp);
                ctx.getInput().holdKey(o -> o.keySprint);
                ctx.waitTicks(20);
                releaseKeys(ctx);
                double g = gap(server, ctx);
                rows.add(server, scenario, "control: no charge, tp, sprint", g < 0.5, String.format(Locale.ROOT, "gap %.2f", g));
                lane++;
                // A walk (no shot) after a kept teleport: does the server follow him at all?
                for (int d : new int[]{20, 100}) {
                    double lz = z - 30.5 + 6 * (lane++ % 11);
                    tp(server, ctx, x - 20.5, SURFACE_Y, lz, -90f);
                    WireCapture.start();
                    chargeOn(ctx);
                    long bank = waitBank(ctx, 20, 50);
                    BlinkTests.waitHeld(ctx);
                    long tps0 = cnum(ctx, "movingTeleports");
                    server.command(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f", player, x - 16.5, (double) SURFACE_Y, lz));
                    for (int i = 0; i < 40 && cnum(ctx, "movingTeleports") == tps0; i++) {
                        ctx.waitTicks(1);
                    }
                    ctx.waitTicks(d);
                    List<String> atTp = scenario.flags();
                    double[] srv0 = serverPos(server, ctx, player);
                    double[] c0 = here(ctx);
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.getInput().holdKey(o -> o.keySprint);
                    ctx.waitTicks(15);
                    releaseKeys(ctx);
                    ctx.waitTicks(20);
                    double[] srv1 = serverPos(server, ctx, player);
                    double walked = flat(c0, here(ctx));
                    chargeOff(ctx);
                    g = gap(server, ctx);
                    rows.add(server, scenario, "moving 4, walk after " + d + " tick(s)", bank == 20 && walked > 2
                                    && BlinkTests.keptTeleports(WireCapture.snapshot(), 6) == 1,
                            String.format(Locale.ROOT, "at the tp %s; client walked %.2f, server moved %.2f, gap %.2f, answers "
                                            + "behind each confirm %s",
                                    atTp.isEmpty() ? "clean" : atTp.size() + " flag(s): " + firstChecks(atTp), walked,
                                    flat(srv0, srv1), g, BlinkTests.heldAtTeleports(WireCapture.snapshot())));
                    tpAfter(ctx, server, scenario, rows, player);
                }
                // A shot fired while he keeps walking after a teleport: the teleport's answers go back to back with its
                // confirm, so GrimAC's floor stays on the oldest withheld ping and the kept bank is still covered - the shot
                // fires at once while he walks, all 20 ticks, and nothing flags (blink-fastcover-1027; before it the shot
                // waited for cover that walking never earned). The standing shot after it has nothing banked.
                {
                    double lz = z - 30.5 + 6 * (lane++ % 11);
                    tp(server, ctx, x - 20.5, SURFACE_Y, lz, -90f);
                    WireCapture.start();
                    chargeOn(ctx);
                    long bank = waitBank(ctx, 20, 50);
                    BlinkTests.waitHeld(ctx);
                    server.command(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f", player, x - 16.5, (double) SURFACE_Y, lz));
                    ctx.waitTicks(4);
                    long shots0 = cnum(ctx, "shots");
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.TRUE));
                    ctx.waitTicks(1);
                    ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.FALSE));
                    for (int t = 0; t < 230; t++) {
                        boolean fwd = (t / 10) % 2 == 0;
                        ctx.getInput().releaseKey(o -> o.keyUp);
                        ctx.getInput().releaseKey(o -> o.keyDown);
                        ctx.getInput().holdKey(o -> fwd ? o.keyUp : o.keyDown);
                        ctx.waitTicks(1);
                    }
                    releaseKeys(ctx);
                    long shotsWalking = cnum(ctx, "shots") - shots0;
                    boolean stillWaiting = waiting(ctx);
                    long bankAfter = cnum(ctx, "banked");
                    double[] s = shoot(ctx, true, false);
                    ctx.waitTicks(40);
                    chargeOff(ctx);
                    g = gap(server, ctx);
                    rows.add(server, scenario, "walking after the tp, shot pressed", bank == 20 && shotsWalking == 1 && !stillWaiting
                                    && bankAfter == 0 && g < 0.5 && BlinkTests.keptTeleports(WireCapture.snapshot(), 6) == 1,
                            String.format(Locale.ROOT, "shots while walking %d, still waiting after 11.5 s %s, bank kept %d; then "
                                    + "standing: shot %d tick(s) %.2f, gap %.2f, answers behind each confirm %s", shotsWalking,
                                    stillWaiting, bankAfter, (long) s[2], s[0], g,
                                    BlinkTests.heldAtTeleports(WireCapture.snapshot())));
                    tpAfter(ctx, server, scenario, rows, player);
                }
                for (boolean inPlace : new boolean[]{false, true}) {
                    for (int d : inPlace ? new int[]{2, 20, 60, 200} : new int[]{2, 10, 20, 30, 40, 60, 100, 200}) {
                        double lz = z - 30.5 + 6 * (lane++ % 11);
                        tp(server, ctx, x - 20.5, SURFACE_Y, lz, -90f);
                        WireCapture.start();
                        chargeOn(ctx);
                        long bank = waitBank(ctx, 20, 50);
                        // A teleport keeps what the oldest held answer covers (blinktp-1111): the bank reads 20 after
                        // 20 ticks, but the first answer is made at the first ping after the charge starts, so it is
                        // only 895-950 ms old then and the confirm keeps 19 (exp Grim, tf1116). Cover 20 needs the oldest
                        // answer at 930 ms or more (BlinkCharge.coverFor); a fixed 4 ticks still kept 19 once under load.
                        BlinkTests.waitHeld(ctx);
                        double tx = inPlace ? x - 20.5 : x - 16.5;
                        long tps0 = cnum(ctx, inPlace ? "inPlaceTeleports" : "movingTeleports");
                        server.command(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f", player, tx, (double) SURFACE_Y, lz));
                        for (int i = 0; i < 40 && cnum(ctx, inPlace ? "inPlaceTeleports" : "movingTeleports") == tps0; i++) {
                            ctx.waitTicks(1);
                        }
                        long bankAfterTp = cnum(ctx, "banked");
                        ctx.waitTicks(Math.max(0, d - 1));
                        List<String> atTp = scenario.flags();
                        double[] srv0 = serverPos(server, ctx, player);
                        long setBack0 = cnum(ctx, "shotsSetBack");
                        double[] s = shoot(ctx, true, false);
                        ctx.waitTicks(40);
                        double[] srv1 = serverPos(server, ctx, player);
                        chargeOff(ctx);
                        g = gap(server, ctx);
                        long setBack = cnum(ctx, "shotsSetBack") - setBack0;
                        double serverMoved = flat(srv0, srv1);
                        boolean landed = serverMoved > 4.5;
                        List<WireCapture.Sent> sent = WireCapture.snapshot();
                        List<BlinkTests.WireShot> wire = BlinkTests.wireShots(sent);
                        rows.add(server, scenario, (inPlace ? "in place" : "moving 4") + ", shot after " + d + " tick(s)",
                                bank == 20 && bankAfterTp == 20 && s[2] == 20 && landed && setBack == 0
                                        && BlinkTests.fullShots(wire) == 1 && BlinkTests.keptTeleports(sent, 6) == 1,
                                String.format(Locale.ROOT, "bank %d, kept %d; at the tp %s; shot %d tick(s) %.2f, server moved %.2f "
                                                + "(%s), %d SHOT SET BACK, gap %.2f, wire %s, answers behind each confirm %s",
                                        bank, bankAfterTp,
                                        atTp.isEmpty() ? "clean" : atTp.size() + " flag(s): " + firstChecks(atTp), (long) s[2], s[0],
                                        serverMoved, landed ? "LANDED" : "set back", setBack, g, wire,
                                        BlinkTests.heldAtTeleports(sent)));
                        tpAfter(ctx, server, scenario, rows, player);
                    }
                }
            } finally {
                removeLatency(ctx);
                releaseKeys(ctx);
                chargeOff(ctx);
                tearDown(ctx, gate);
            }
            rows.finish(scenario, name);
        });
    }

    /** An in-place teleport with Charge off: a row of its own for what GrimAC says at the next teleport after a kept one. */
    private static void tpAfter(ClientGameTestContext ctx, TestServer server, Scenario scenario, Rows rows, String player) {
        ctx.waitTicks(20);
        server.command("execute as " + player + " at @s run tp @s ~ ~ ~");
        ctx.waitTicks(30);
        rows.add(server, scenario, "  the teleport after it", true, "");
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 5. A long mixed session

    /**
     * 1027-blink-c-mixed: testkit.blinkMixedMinutes (default 30) minutes of mixed use with no teleports while charging -
     * charge shots of random size (Toggle and Hold mode, sprinting, walking, jumping), holds of random length, a hold while
     * charging and the shot once backed, the inventory opened while charging and while holding, jumps and turns. Every minute:
     * the waiting answers, the oldest's age, the held queue, memory, client vs server. GrimAC must stay silent all the way.
     */
    private static void mixed(ClientGameTestContext ctx) {
        int x = -11800;
        int z = -6000;
        String name = "1027-blink-c-mixed";
        Scenario.runExpectingFlags(ctx, name, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            installLatency(ctx, scenario);
            boolean gate = setUp(ctx, 20);
            Rows rows = new Rows();
            String player = playerName(ctx);
            int minutes = Integer.getInteger("testkit.blinkMixedMinutes", 30);
            Random rnd = new Random(Long.getLong("testkit.blinkMixedSeed", 1027L));
            long end = System.currentTimeMillis() + minutes * 60_000L;
            long nextSample = System.currentTimeMillis() + 60_000L;
            int[] count = new int[7];
            List<String> samples = new ArrayList<>();
            long mem0 = memoryMb(ctx);
            long maxOldest = 0;
            long maxWaiting = 0;
            int minute = 0;
            try {
                tp(server, ctx, x + 0.5, SURFACE_Y, z + 0.5, -90f);
                server.command("effect give " + player + " minecraft:saturation 100000 5 true");
                server.mark();
                while (System.currentTimeMillis() < end) {
                    double[] p = here(ctx);
                    if (Math.hypot(p[0] - (x + 0.5), p[2] - (z + 0.5)) > 22) {
                        chargeOff(ctx);
                        tp(server, ctx, x + 0.5, SURFACE_Y, z + 0.5, -90f);
                    }
                    p = here(ctx);
                    float toCenter = (float) Math.toDegrees(Math.atan2(-((x + 0.5) - p[0]), (z + 0.5) - p[2]));
                    face(ctx, toCenter + (rnd.nextFloat() - 0.5f) * 90f);
                    int act = rnd.nextInt(7);
                    count[act]++;
                    String label;
                    switch (act) {
                        case 0 -> { // Toggle charge shot
                            int c = 1 + rnd.nextInt(20);
                            ticks(ctx, String.valueOf(c), null);
                            if (!charging(ctx)) {
                                chargeOn(ctx);
                            }
                            waitBank(ctx, c, c + 30);
                            shoot(ctx, rnd.nextBoolean(), rnd.nextInt(4) == 0);
                            ctx.waitTicks(5 + rnd.nextInt(10));
                            label = "charge shot C" + c;
                        }
                        case 1 -> { // hold (a hold while charging is case 2: its shot must wait to be backed)
                            chargeOff(ctx);
                            int h = 1 + rnd.nextInt(20);
                            ticks(ctx, null, String.valueOf(h));
                            holdRun(ctx, rnd.nextBoolean(), h);
                            ctx.waitTicks(3);
                            label = "hold H" + h + (charging(ctx) ? " (charging)" : "");
                        }
                        case 2 -> { // hold while charging, then the shot once backed
                            int c = 1 + rnd.nextInt(20);
                            int h = 1 + rnd.nextInt(20);
                            ticks(ctx, String.valueOf(c), String.valueOf(h));
                            if (!charging(ctx)) {
                                chargeOn(ctx);
                            }
                            waitBank(ctx, c, c + 30);
                            holdRun(ctx, true, h);
                            // The bank may hold more than C (a lowered Charge Ticks keeps it): stand until all of it is
                            // backed again, as a player who waits for it would.
                            long kept = cnum(ctx, "banked");
                            ctx.waitTicks((int) kept + 8);
                            shoot(ctx, true, false);
                            ctx.waitTicks(5);
                            label = "charge C" + c + " (bank " + kept + "), hold H" + h + ", shot";
                        }
                        case 3 -> { // inventory while charging or holding
                            if (rnd.nextBoolean()) {
                                if (!charging(ctx)) {
                                    chargeOn(ctx);
                                }
                                openInventory(ctx);
                                ctx.waitTicks(10 + rnd.nextInt(30));
                                closeScreen(ctx);
                                label = "inventory while charging";
                            } else {
                                chargeOff(ctx);
                                holdDown(ctx);
                                ctx.waitTicks(3);
                                openInventory(ctx);
                                ctx.waitTicks(5);
                                closeScreen(ctx);
                                for (int t = 0; t < 25 && holding(ctx); t++) {
                                    ctx.waitTicks(1);
                                }
                                holdUp(ctx);
                                ctx.waitTicks(3);
                                label = "inventory while holding";
                            }
                        }
                        case 4 -> { // Hold-mode charge
                            int c = 1 + rnd.nextInt(20);
                            ticks(ctx, String.valueOf(c), null);
                            chargeOff(ctx);
                            ctx.runOnClient(mc -> Mod.set(CFG, "setChargeMode", Mod.enumValue(MODE, "HOLD")));
                            ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.TRUE));
                            waitBank(ctx, c, c + 30);
                            ctx.getInput().holdKey(o -> o.keyUp);
                            ctx.runOnClient(mc -> Mod.setField(CHARGE, "keyHeldForTest", Boolean.FALSE));
                            ctx.waitTicks(2);
                            releaseKeys(ctx);
                            ctx.runOnClient(mc -> Mod.set(CFG, "setChargeMode", Mod.enumValue(MODE, "TOGGLE")));
                            ctx.waitTicks(5);
                            label = "Hold-mode charge C" + c;
                        }
                        case 5 -> { // walk/jump/turn around, charging or not
                            ctx.getInput().holdKey(o -> o.keyUp);
                            if (rnd.nextBoolean()) {
                                ctx.getInput().holdKey(o -> o.keySprint);
                            }
                            if (rnd.nextBoolean()) {
                                ctx.getInput().holdKey(o -> o.keyJump);
                            }
                            ctx.waitTicks(10 + rnd.nextInt(20));
                            releaseKeys(ctx);
                            float turn = (rnd.nextFloat() - 0.5f) * 200f;
                            ctx.runOnClient(mc -> mc.player.setYRot(mc.player.getYRot() + turn));
                            ctx.waitTicks(5);
                            label = "walk/jump";
                        }
                        default -> { // stand, charging toggled
                            if (rnd.nextBoolean()) {
                                chargeOff(ctx);
                            } else if (!charging(ctx)) {
                                chargeOn(ctx);
                            }
                            ctx.waitTicks(10 + rnd.nextInt(40));
                            label = "stand";
                        }
                    }
                    List<String> flags = scenario.flags();
                    if (!flags.isEmpty()) {
                        rows.add(server, scenario, "after " + label, true, "at minute " + minute);
                    } else {
                        server.mark();
                    }
                    if (System.currentTimeMillis() >= nextSample) {
                        nextSample += 60_000L;
                        minute++;
                        long waiting = cnum(ctx, "answersHeld");
                        long oldest = cnum(ctx, "oldestAnswerAgeMs");
                        maxOldest = Math.max(maxOldest, oldest);
                        maxWaiting = Math.max(maxWaiting, waiting);
                        long mem = memoryMb(ctx);
                        long heldNow = num(ctx, "heldPackets");
                        double g = gap(server, ctx);
                        samples.add(String.format(Locale.ROOT, "min %d: %s, bank %d, %d answer(s) waiting (oldest %d ms), held %d, "
                                        + "peak queue %d, memory %d MB, shots %d, set back %d, gap %.2f", minute,
                                charging(ctx) ? "charging" : "not charging", cnum(ctx, "banked"), waiting, oldest, heldNow,
                                num(ctx, "peakQueue"), mem, cnum(ctx, "shots"), cnum(ctx, "shotsSetBack"), g));
                        scenario.log(samples.get(samples.size() - 1));
                    }
                }
                chargeOff(ctx);
                long mem1 = memoryMb(ctx);
                long longest = cnum(ctx, "maxAnswerWaitMs");
                double g = gap(server, ctx);
                rows.add(server, scenario, "end of " + minutes + " min", num(ctx, "heldPackets") == 0 && maxOldest < 2000
                                && maxWaiting < 60 && mem1 - mem0 < 300 && g < 0.6,
                        String.format(Locale.ROOT, "actions %s, max answers waiting %d, oldest seen %d ms, longest wait %d ms, "
                                + "memory %d -> %d MB, gap %.2f", java.util.Arrays.toString(count), maxWaiting, maxOldest, longest,
                                mem0, mem1, g));
            } finally {
                closeScreen(ctx);
                removeLatency(ctx);
                releaseKeys(ctx);
                ctx.runOnClient(mc -> Mod.set(CFG, "setChargeMode", Mod.enumValue(MODE, "TOGGLE")));
                chargeOff(ctx);
                tearDown(ctx, gate);
            }
            rows.finish(scenario, name);
        });
    }

    private static long memoryMb(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Runtime rt = Runtime.getRuntime();
            System.gc();
            return (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
        });
    }
}
