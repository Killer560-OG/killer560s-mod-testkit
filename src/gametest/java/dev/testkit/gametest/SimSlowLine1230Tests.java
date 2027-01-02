package dev.testkit.gametest;

import dev.testkit.gametest.SimAcWarpLost1121Tests.Flight;
import dev.testkit.harness.Latency;
import dev.testkit.harness.WarpDrop;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The connection turns slow ({@value #SLOW_MS} ms a round trip) after warps that landed in a tick or two: an answer still on
 * its way is not a lost one.
 * Map trips: every warp is sent once, none is called lost, no trip is planned again, and the trip takes one round trip more than
 * on a fast line. Judged by the landings before alone, each warp was called lost and sent again from the old spot until the line
 * got better.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimSlowLine1230Tests implements FabricClientGameTest {

    private static final String TRIP = "1230-sim-map-slow-line";
    static final int SLOW_MS = 1300;
    static final int SLOW_TICKS = SLOW_MS / 50;
    /** Ticks a slow trip may take over a fast one and the round trip: the answers come a little unevenly. */
    private static final int SPARE_TICKS = 10;
    /** By then three pings have been answered on the slow line. */
    private static final int KNOWN_TICKS = 120;
    private static final int TRIPS = 3;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        SimAcWarpLost1121Tests.runCase(ctx, TRIP, (c, f) -> trips(c, f, TRIP, SLOW_MS, 0));
    }

    static void line(ClientGameTestContext ctx, int ms) {
        ctx.runOnClient(mc -> {
            if (ms > 0) {
                Latency.install(ms);
            } else {
                Latency.remove();
            }
        });
        ctx.waitTicks(KNOWN_TICKS);
    }

    private static final Pattern RUNNING = Pattern.compile("\\[Path] running (\\d+) warp\\(s\\)");
    private static final Pattern SHORTENED = Pattern.compile("improved the rest of the trip in flight: from warp \\d+, (\\d+) warp\\(s\\) instead of (\\d+)");

    /** Warps the trip should send: the ones it set off with, less what a better way found in flight saves. */
    private static int planned(List<String> log) {
        int planned = -1;
        for (String line : log) {
            Matcher m = RUNNING.matcher(line);
            if (m.find()) {
                planned = Integer.parseInt(m.group(1));
            }
            m = SHORTENED.matcher(line);
            if (m.find()) {
                planned -= Integer.parseInt(m.group(2)) - Integer.parseInt(m.group(1));
            }
        }
        return planned;
    }

    /** {@code longest}: one of the trips must have at least this many warps, or the case measured nothing. */
    static String trips(ClientGameTestContext ctx, List<String> failures, String name, int slowMs, int longest) {
        int slowTicks = slowMs / 50;
        int most0 = 0;
        SimAcWarpLost1121Tests.precompute(false);   // every flight is searched at its press: the same warps each time
        SimAutoSecretOptimizeTests.awaitWarmGraph(ctx, name);
        StringBuilder all = new StringBuilder();
        int flown = 0;
        try {
            for (int[] t : ctx.computeOnClient(SimEtherTicksTests::farthestRooms)) {
                if (flown == TRIPS) {
                    break;
                }
                SimAcWarpLost1121Tests.awaitGround(ctx);
                Vec3 start = ctx.computeOnClient(mc -> mc.player.position());
                float yaw = ctx.computeOnClient(mc -> mc.player.getYRot());
                WarpDrop.arm(0);
                Flight fast = SimAcWarpLost1121Tests.fly(ctx, t);
                int hops = WarpDrop.seen;
                SimAcWarpLost1121Tests.backTo(ctx, start, yaw);
                if (!fast.taken() || hops < 3) {
                    continue;
                }
                flown++;
                line(ctx, slowMs);
                most0 = Math.max(most0, hops);
                WarpDrop.arm(0);
                long mark = LogTap.mark();
                Flight slow = SimAcWarpLost1121Tests.fly(ctx, t);
                int uses = WarpDrop.seen;
                int planned = planned(LogTap.since(mark));
                long lost = LogTap.since(mark).stream().filter(l -> l.contains("[Path] off the plan")
                        || l.contains("a landing of the dropped path arrived")).count();
                line(ctx, 0);
                int most = fast.landTick() + slowTicks + SPARE_TICKS;
                String facts = String.format(Locale.US, "trip %d: %d warp(s) in %d tick(s) on a fast line; %d warp(s) in %d tick(s) on a"
                        + " slow one (at most %d), %d time(s) called lost or dropped, ended %.1f blocks from the fast one's end", flown,
                        hops, fast.landTick(), uses, slow.landTick(), most, lost, slow.end().distanceTo(fast.end()));
                facts += ", slow plan after its shortenings " + planned;
                System.out.println("[" + name + "] RESULT " + facts);
                all.append(facts).append("; ");
                if (uses != planned || lost > 0) {
                    failures.add("warps on their way were called lost: " + facts);
                }
                if (slow.landTick() < slowTicks || slow.landTick() > most) {
                    failures.add("the slow trip took more than its round trip: " + facts);
                }
                if (!SimAcWarpLost1121Tests.sameTile(ctx, t, slow.end(), fast.end())) {
                    failures.add("the slow trip did not get there: " + facts);
                }
                SimAcWarpLost1121Tests.backTo(ctx, start, yaw);
            }
        } finally {
            ctx.runOnClient(mc -> Latency.remove());
        }
        if (flown < TRIPS) {
            failures.add("only " + flown + " trip(s) of 3+ warps to measure");
        }
        if (most0 < longest) {
            failures.add("no trip of " + longest + "+ warps to measure, the longest had " + most0);
        }
        return all.toString();
    }
}
