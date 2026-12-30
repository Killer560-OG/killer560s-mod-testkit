package dev.testkit.gametest.perf;

import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.SimLayoutGuess1222Tests;
import dev.testkit.gametest.logic.LayoutGuess1222Cases;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.perf.PerfBench.Key;
import dev.testkit.gametest.perf.PerfBench.Phase;
import dev.testkit.gametest.perf.PerfBench.Switch;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 95-perf-layoutguess (~2 min, only when named): what Predict Unseen Rooms costs while it really guesses. The other 95-perf
 * scenes have no dungeon map item, so nothing is guessed there. Here he holds the painted map item of
 * 1222-sim-layout-guess-hud, the camera turns, and of the bench's switches only the Dungeon Map is on. Predict Unseen Rooms
 * is off and on in turn, so a busy PC slows both alike.
 *
 * <ol>
 *   <li><b>the same map</b>, {@link #ROUNDS} rounds: the hidden rooms are drawn, no guess is worked out again, and the
 *       cheapest round of the map's package costs the client thread at most {@link #SAME_PCT} percent and {@link #SAME_US}
 *       us a frame (144 fps) more than the cheapest one with the switch off; its median round allocates at most
 *       {@link #SAME_BYTES} bytes a tick more than the median one with the switch off (a round's tick allocations move by
 *       a few hundred bytes either way, so two lucky or unlucky rounds are not compared);</li>
 *   <li><b>the map changes</b> every {@link #WINDOW} ticks, {@link #CHANGES} times: each change is guessed once, on the
 *       mod's own thread, and the longest single callback on the client thread is at most {@link #CHANGE_US} us longer
 *       than with the switch off (medians over the changes).</li>
 * </ol>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class PerfLayoutGuessTest implements FabricClientGameTest {

    private static final String NAME = "95-perf-layoutguess";
    private static final String PL = "livemap.PredictedLayout";
    private static final String PCFG = "livemap.predict.PredictiveRoomsConfig";
    private static final String WORKER = "killer560smod-layout-guess";
    private static final int ROUNDS = 5;
    private static final int TICKS = 200;
    private static final int CHANGES = 10;
    private static final int WINDOW = 20;
    private static final double SAME_PCT = 15;
    private static final double SAME_US = 5;
    private static final double SAME_BYTES = 1000;
    private static final double CHANGE_US = 1000;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        String filter = System.getProperty("testkit.scenario", "");
        if (filter.isBlank() || Scenario.skip(NAME)) {
            return;
        }
        if (!SimLayoutGuess1222Tests.loadRooms(ctx)) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        List<String> report = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        Map<Switch, Boolean> defaults = new LinkedHashMap<>();
        try {
            if (!SimLayoutGuess1222Tests.scene(ctx)) {
                throw new AssertionError("[" + NAME + "] the mod's map did not read the painted map item");
            }
            report.add("scene: " + PerfBench.view(ctx));
            if (!PerfBench.probeOn(ctx)) {
                throw new AssertionError("[" + NAME + "] the mod's PerfProbe is off: run with -PperfProbe and a dev jar");
            }
            double[] cal = PerfBench.calibrate(ctx);
            List<Switch> all = ctx.computeOnClient(mc -> PerfBench.switches());
            defaults.putAll(ctx.computeOnClient(mc -> PerfBench.states(all)));
            Map<Switch, Boolean> on = PerfBench.allOff(all);
            on.replaceAll((s, v) -> s.label().equals("livemap.LiveMapConfig"));
            ctx.runOnClient(mc -> PerfBench.apply(on));
            sameMap(ctx, cal, report, failures);
            changingMap(ctx, cal, report, failures);
        } finally {
            try {
                if (!defaults.isEmpty()) {
                    ctx.runOnClient(mc -> PerfBench.apply(defaults));
                }
            } catch (Throwable ignored) {
                // restoring config must not mask the real failure
            }
            report.forEach(line -> System.out.println("[" + NAME + "] " + line));
            PerfBench.close(ctx);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError("[" + NAME + "] " + failures.size() + " failure(s):\n  " + String.join("\n  ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void sameMap(ClientGameTestContext ctx, double[] cal, List<String> report, List<String> failures) {
        double[] best = {Double.MAX_VALUE, Double.MAX_VALUE};
        double[][] alloc = new double[2][ROUNDS];
        for (int r = 1; r <= ROUNDS; r++) {
            for (int on = 0; on < 2; on++) {
                int tiles = turn(ctx, on == 1);
                int before = computes(ctx);
                Phase p = PerfBench.measure(ctx, "same map, guess " + (on == 1 ? "on" : "off") + " r" + r, TICKS, cal);
                int again = computes(ctx) - before;
                double us = p.byFeature().getOrDefault("livemap", 0.0);
                double bytes = bytesAt144(p);
                best[on] = Math.min(best[on], us);
                alloc[on][r - 1] = bytes;
                report.add(p.line());
                report.add(String.format(Locale.ROOT, "  %d hidden tile(s) drawn, livemap %.2f us/frame@144, %.0f B/tick"
                        + " (%.0f a frame of its frame callbacks), %d guess(es) worked out", tiles, us, bytes, frameBytes(p), again));
                if (on == 1 ? tiles < 20 : tiles > 0) {
                    failures.add("round " + r + ": " + tiles + " hidden tile(s) drawn with the switch " + (on == 1 ? "on" : "off"));
                }
                if (again != 0) {
                    failures.add("round " + r + ": " + again + " guess(es) worked out while the map stayed the same");
                }
                if (draws(p) < p.frames() / 2) {
                    failures.add("round " + r + ": the Dungeon Map drew " + draws(p) + " times in " + p.frames() + " frames");
                }
            }
        }
        double limitUs = best[0] * (1 + SAME_PCT / 100) + SAME_US;
        double offBytes = median(alloc[0]);
        double onBytes = median(alloc[1]);
        double limitBytes = offBytes + SAME_BYTES;
        String line = String.format(Locale.ROOT, "same map: livemap %.2f us/frame@144 and %.0f B/tick with the guess on, %.2f and"
                        + " %.0f off (limit %.2f and %.0f)", best[1], onBytes, best[0], offBytes, limitUs, limitBytes);
        report.add(line);
        if (best[1] > limitUs || onBytes > limitBytes) {
            failures.add(line);
        }
    }

    private static void changingMap(ClientGameTestContext ctx, double[] cal, List<String> report, List<String> failures) {
        double[][] worst = new double[2][CHANGES];
        int guesses = 0;
        double cpu = -worker(false);
        double allocated = -worker(true);
        for (int i = 0; i < CHANGES; i++) {
            for (int half = 0; half < 2; half++) {
                int on = (i + half) % 2; // so that both kinds of change come with the switch off and on
                turn(ctx, on == 1);
                int before = computes(ctx);
                String[] rows = half == 0 ? LayoutGuess1222Cases.OPENED : LayoutGuess1222Cases.SHOT;
                ctx.runOnClient(mc -> SimLayoutGuess1222Tests.repaint(mc, rows));
                Phase p = PerfBench.measure(ctx, "change " + i, WINDOW, cal);
                worst[on][i] = p.keys().values().stream().filter(k -> !k.kind().equals("server")).mapToLong(Key::maxNs).max()
                        .orElse(0) / 1e3;
                int made = computes(ctx) - before;
                guesses += made;
                if (made != on) {
                    failures.add("change " + i + " with the switch " + (on == 1 ? "on" : "off") + ": " + made + " guess(es)");
                }
            }
        }
        cpu += worker(false);
        allocated += worker(true);
        double off = median(worst[0]);
        double with = median(worst[1]);
        report.add("longest callback per change, us, off " + show(worst[0]) + ", on " + show(worst[1]));
        report.add(String.format(Locale.ROOT, "%s: %.1f ms of its own CPU time and %.1f MB per guess, over %d guesses", WORKER,
                cpu / 1e6 / Math.max(1, guesses), allocated / 1048576 / Math.max(1, guesses), guesses));
        String line = String.format(Locale.ROOT, "a change: the longest callback on the client thread is %.0f us with the guess on,"
                + " %.0f off (budget +%.0f us)", with, off, CHANGE_US);
        report.add(line);
        if (with > off + CHANGE_US) {
            failures.add(line);
        }
    }

    /** Turns the switch and waits until its guess is there and drawn; answers how many hidden tiles are drawn. */
    private static int turn(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> Mod.set(PCFG, "setLayoutGuess", on));
        for (int t = 0; on && t < 200 && !ctx.computeOnClient(mc -> (Boolean) Mod.call(Mod.staticCall(PL, "current"), "any")); t++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);
        return ctx.computeOnClient(mc -> {
            int n = 0;
            for (int idx = 0; idx < 121; idx++) {
                n += (Boolean) Mod.staticCall(PL, "drawsAt", idx) ? 1 : 0;
            }
            return n;
        });
    }

    /** Bytes a tick the map's package allocates on the client thread at 144 fps. */
    private static double bytesAt144(Phase p) {
        double sum = 0;
        for (Key k : p.keys().values()) {
            if (k.feature().equals("livemap") && !k.kind().equals("server")) {
                sum += k.kind().equals("frame") ? k.bytes() / Math.max(1, p.frames()) * PerfBench.REF_FPS / 20
                        : k.bytes() / Math.max(1, p.ticks());
            }
        }
        return sum;
    }

    /** The frame callbacks' share of {@link #bytesAt144}, per frame: the drawing, which does not move with the tick. */
    private static double frameBytes(Phase p) {
        return p.keys().values().stream().filter(k -> k.feature().equals("livemap") && k.kind().equals("frame"))
                .mapToDouble(Key::bytes).sum() / Math.max(1, p.frames());
    }

    private static int computes(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) Mod.staticCall(PL, "testComputes"));
    }

    private static long draws(Phase p) {
        return p.keys().values().stream().filter(k -> k.key().contains("HUD[live_map]")).mapToLong(Key::calls).sum();
    }

    /** CPU nanoseconds, or bytes allocated, of the guess's own thread so far; 0 before there is one. */
    private static double worker(boolean bytes) {
        ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        for (ThreadInfo t : threads.getThreadInfo(threads.getAllThreadIds())) {
            if (t != null && t.getThreadName().equals(WORKER)) {
                return bytes ? ((com.sun.management.ThreadMXBean) threads).getThreadAllocatedBytes(t.getThreadId())
                        : threads.getThreadCpuTime(t.getThreadId());
            }
        }
        return 0;
    }

    private static double median(double[] v) {
        double[] s = v.clone();
        Arrays.sort(s);
        return (s[(s.length - 1) / 2] + s[s.length / 2]) / 2;
    }

    private static String show(double[] v) {
        return Arrays.toString(Arrays.stream(v).mapToLong(Math::round).toArray());
    }
}
