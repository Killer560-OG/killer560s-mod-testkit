package dev.testkit.gametest;

import dev.testkit.harness.Speed;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.naming.Context;
import javax.naming.NamingException;
import javax.naming.directory.InitialDirContext;

/**
 * "1225-logic-idle-clock": the clock of a listed test class (docs/speed.md) leaves out the waiting and nothing else.
 * <ul>
 *   <li>40 ticks are 2 seconds on it and take less on the PC's.</li>
 *   <li>A search on another thread and a stall of the game are exactly as long on it as on the PC's, so neither can hide.</li>
 *   <li>A sleep, a schedule and a delayed task come at their moment of it, never early.</li>
 * </ul>
 * Without {@code speed} both clocks are the same one, and all but "less" holds as well.
 */
public class IdleClock1225Tests implements FabricClientGameTest {
    private static final String NAME = "1225-logic-idle-clock";

    private record Span(long pc, long shown) {
        static Span since(Span start) {
            return new Span(Speed.pcNanos() - start.pc, System.nanoTime() - start.shown);
        }

        static Span now() {
            return new Span(Speed.pcNanos(), System.nanoTime());
        }

        @Override
        public String toString() {
            return String.format("%.1f ms, %.1f on the PC", shown / 1e6, pc / 1e6);
        }
    }

    private static Span compute(int millis) {
        Span start = Span.now();
        while (Speed.pcNanos() - start.pc < millis * 1_000_000L) {
            Thread.onSpinWait();
        }
        return Span.since(start);
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        List<String> problems = new ArrayList<>();
        boolean fast = Speed.fast();
        // The first DNS lookup starts a thread that waits in Windows for an address change from then on.
        try {
            new InitialDirContext(new Hashtable<>(Map.of(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.dns.DnsContextFactory",
                    Context.PROVIDER_URL, "dns:"))).close();
        } catch (NamingException e) {
            System.out.println("[" + NAME + "] no DNS thread: " + e);
        }
        Span start = Span.now();
        ctx.waitTicks(40);
        Span ticks = Span.since(start);
        System.out.println("[" + NAME + "] 40 ticks: " + ticks + (fast ? "" : ", no fast clock in this run"));
        if (Math.abs(ticks.shown / 1e6 - 2000) > 150) problems.add("40 ticks were " + ticks + " (want 2000)");
        if (fast && ticks.pc > ticks.shown * 0.9) {
            problems.add("40 ticks were not faster: " + ticks);
            Thread.getAllStackTraces().forEach((thread, stack) -> {
                if (thread.getState() == Thread.State.RUNNABLE) {
                    System.out.println("[" + NAME + "] runs: " + thread.getName() + (stack.length == 0 ? "" : " in " + stack[0]));
                }
            });
        }

        CompletableFuture<Span> search = CompletableFuture.supplyAsync(() -> compute(200));
        CompletableFuture<Span> sleep = CompletableFuture.supplyAsync(() -> {
            Span from = Span.now();
            try {
                Thread.sleep(700);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return Span.since(from);
        });
        Span from = Span.now();
        CompletableFuture<Span> delayed = CompletableFuture.supplyAsync(() -> Span.since(from), CompletableFuture.delayedExecutor(600, TimeUnit.MILLISECONDS));
        CompletableFuture<Span> planned = new CompletableFuture<>();
        try (ScheduledExecutorService pool = Executors.newSingleThreadScheduledExecutor()) {
            pool.schedule(() -> planned.complete(Span.since(from)), 500, TimeUnit.MILLISECONDS);
            ctx.waitTicks(25);
        }
        Span stall = ctx.computeOnClient(mc -> compute(300));
        same("a search of 200 ms on another thread", 200, search.join(), problems);
        same("a stall of 300 ms", 300, stall, problems);
        due("a sleep of 700 ms", 700, sleep.join(), problems);
        due("a task delayed by 600 ms", 600, delayed.join(), problems);
        due("a task planned for 500 ms", 500, planned.join(), problems);
        for (String p : problems) {
            System.out.println("[" + NAME + "] FAIL: " + p);
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void same(String what, int millis, Span span, List<String> problems) {
        System.out.println("[" + NAME + "] " + what + ": " + span);
        if (span.pc < millis * 1_000_000L || Math.abs(span.shown - span.pc) > 1_000_000) {
            problems.add(what + " was " + span);
        }
    }

    private static void due(String what, int millis, Span span, List<String> problems) {
        System.out.println("[" + NAME + "] " + what + ": " + span);
        if (span.shown < millis * 1_000_000L - 1_000_000 || span.shown > (millis + 100) * 1_000_000L) {
            problems.add(what + " came after " + span);
        }
    }
}
