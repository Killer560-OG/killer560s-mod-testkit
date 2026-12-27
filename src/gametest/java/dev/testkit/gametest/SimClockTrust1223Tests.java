package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.InboundBursts;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@code 1223-sim-clock-bursts} (sim-clock-trust-flake-1223): the sim sends one ping a server tick, and on a busy PC they
 * reach the client in bursts. In a sim world the whole inbound stream is handed on every {@value #BURST} client ticks for
 * {@value #TICKS} ticks: the mod's server-tick clock has to stay trusted and count every ping once. Before the fix it called
 * the sim "no longer a per-tick pinger" after two seconds and followed the client's own ticks. Then the game is paused: the
 * clock stands still, the pause reads as no server lag, and the count goes on with the first pings after it.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public final class SimClockTrust1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-clock-bursts";
    private static final String CLOCK = "util.PerTickServerClock";
    private static final int BURST = 5;
    private static final int TICKS = 240;
    private static final int PAUSE = 80;
    private static final AtomicInteger SERVER_TICKS = new AtomicInteger();
    private static boolean counting;

    /** The mod's clock on the client thread, and the server's own ticks beside it. */
    private record Reading(long now, long pings, boolean trusted, long lagMs, int serverTicks) {
    }

    private static Reading read(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> new Reading((Long) Mod.staticCall(CLOCK, "now"), (Long) Mod.staticCall(CLOCK, "rawPings"),
                (Boolean) Mod.staticCall(CLOCK, "trusted"), (Long) Mod.staticCall("util.StallLag", "lagMs"), SERVER_TICKS.get()));
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        SuiteVerdict.expect(NAME);
        Report.caseStarted(NAME);
        ModUnderTest.require("killer560smod");
        if (!counting) {
            counting = true;
            ServerTickEvents.END_SERVER_TICK.register(server -> SERVER_TICKS.incrementAndGet());
        }
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder",
                "buildFlatTest", new Class<?>[]{Minecraft.class}, new Object[]{mc})));
        ctx.waitFor(mc -> mc.level != null, 2000);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        String verdict;
        try {
            verdict = bursts(ctx) + "; " + pause(ctx);
        } finally {
            ctx.runOnClient(mc -> InboundBursts.stop());
            SimPuzzleSolveTests.teardown(ctx);
        }
        System.out.println("[" + NAME + "] PASS - " + verdict);
        Report.caseFinished(NAME, "PASS", "n/a (singleplayer)", verdict, List.of(), List.of());
        SuiteVerdict.finished(NAME);
    }

    private static String bursts(ClientGameTestContext ctx) {
        ctx.waitTicks(100); // two calm windows and more: the clock before the fix trusted the sim here too
        ctx.runOnClient(mc -> InboundBursts.start());
        ctx.waitTicks(BURST);
        ctx.runOnClient(mc -> InboundBursts.flush());
        ctx.waitTicks(2);
        Reading from = read(ctx);
        if (!from.trusted()) {
            throw new AssertionError("the clock did not trust the sim even with its pings one a tick");
        }
        long pings = from.pings();
        long most = 0L;
        int untrusted = 0;
        for (int t = 1; t <= TICKS; t++) {
            if (t % BURST == 0) {
                ctx.runOnClient(mc -> InboundBursts.flush());
            }
            ctx.waitTick();
            Reading r = read(ctx);
            most = Math.max(most, r.pings() - pings);
            pings = r.pings();
            untrusted += r.trusted() ? 0 : 1;
        }
        ctx.waitTicks(2);
        Reading to = read(ctx);
        ctx.runOnClient(mc -> InboundBursts.stop());
        long sent = to.pings() - from.pings();
        long counted = to.now() - from.now();
        int server = to.serverTicks() - from.serverTicks();
        String seen = sent + " pings in bursts of up to " + most + " over " + TICKS + " client ticks and " + server
                + " server ticks, " + counted + " counted, not trusted for " + untrusted + " ticks";
        System.out.println("[" + NAME + "] " + seen);
        if (most < BURST - 1 || sent < TICKS * 3 / 4 || Math.abs(sent - server) > 2 * BURST) {
            throw new AssertionError("the pings did not come in bursts, the case proved nothing: " + seen);
        }
        if (untrusted > 0) {
            throw new AssertionError("the clock stopped trusting the sim's own pings: " + seen);
        }
        if (counted != sent) {
            throw new AssertionError("the clock did not count the sim's pings one for one: " + seen);
        }
        return seen;
    }

    private static String pause(ClientGameTestContext ctx) {
        ctx.waitTicks(40);
        Reading calm = read(ctx);
        ctx.runOnClient(mc -> McCompat.setScreen(mc, new PauseScreen(true)));
        ctx.waitTicks(10);
        Reading from = read(ctx);
        long wall = System.nanoTime();
        ctx.waitTicks(PAUSE);
        Reading to = read(ctx);
        boolean paused = ctx.computeOnClient(Minecraft::isPaused);
        long wallMs = (System.nanoTime() - wall) / 1_000_000L;
        ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
        ctx.waitTicks(60);
        Reading on = read(ctx);
        long moved = to.now() - from.now();
        long lag = on.lagMs() - calm.lagMs();
        long after = on.now() - to.now();
        long pings = on.pings() - to.pings();
        String seen = "paused for " + wallMs + " ms: the clock moved " + moved + ", the lag " + lag + " ms; then " + after
                + " counted for " + pings + " pings";
        System.out.println("[" + NAME + "] " + seen);
        if (!paused || to.pings() != from.pings() || wallMs < 2000L || pings < 30L) {
            throw new AssertionError("the game was not paused and let go again, the case proved nothing: " + seen);
        }
        if (moved != 0L || !on.trusted() || Math.abs(after - pings) > 2L) {
            throw new AssertionError("the clock did not stand still for the pause and go on after it: " + seen);
        }
        if (lag > wallMs / 2) {
            throw new AssertionError("the pause was read as server lag: " + seen);
        }
        return seen;
    }
}
