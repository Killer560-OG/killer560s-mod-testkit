package dev.testkit.gametest.logic;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Coverage;
import dev.testkit.harness.Report;
import dev.testkit.harness.Speed;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

/**
 * One WP5 case at the title screen: no server, so no anticheat verdict. Mirrors {@code Session}'s per-case
 * bookkeeping (filter, SuiteVerdict expect/finished/failCase, Report row + log slice, Coverage, Mod health) without
 * a server.
 *
 * <p>Checks are SOFT: every {@link #check} runs and the case fails once at the end listing every failed check, so
 * one wrong expectation never hides the next. A case that ran zero checks fails - it tested nothing.
 */
final class LogicCase {

    /** The body of a case. */
    interface Body {
        void run(LogicCase c) throws Exception;
    }

    private final String name;
    private final boolean silent;
    private int checks;
    private final List<String> failures = new ArrayList<>();
    private int skipped;

    private LogicCase(String name, boolean silent) {
        this.name = name;
        this.silent = silent;
    }

    /** A collector that reports nothing: for previews whose problems must not fail the case running them. */
    static LogicCase collector(String name) {
        return new LogicCase(name, true);
    }

    List<String> failures() {
        return failures;
    }

    private static boolean asking;

    /** Ends {@link #anyAsked}'s walk. */
    private static final class Asked extends RuntimeException {
    }

    /** Whether the filter asks for a case {@code cases} runs. Walks the block without running any, so no second list of names. */
    static boolean anyAsked(Runnable cases) {
        asking = true;
        try {
            cases.run();
            return false;
        } catch (Asked found) {
            return true;
        } finally {
            asking = false;
        }
    }

    /**
     * Run one case on the client thread (mod classes and config singletons belong to it). Returns true when it ran
     * and passed, false when it failed, null when the filter left it out.
     */
    static Boolean run(ClientGameTestContext ctx, String name, Body body) {
        return run(ctx, name, body, false, false);
    }

    /**
     * {@link #run} without the health check at the end, for a case that makes a part of the mod throw on purpose: it
     * asserts on {@link Mod#guardDisabled}, {@link Mod#chatFailures} and the log itself, and puts the mod back.
     */
    static Boolean runBreaking(ClientGameTestContext ctx, String name, Body body) {
        return run(ctx, name, body, false, true);
    }

    /**
     * {@link #run} with the body on the TEST thread instead of the client thread: for a case that waits seconds on
     * another process or a socket (the auto-update cases), which on the client thread would freeze the window and
     * invite the freeze watcher. The body must touch only thread-safe mod code, or hop to the client itself.
     */
    static Boolean runOffClient(ClientGameTestContext ctx, String name, Body body) {
        Future<LogicCase> early = AHEAD.remove(name);
        return run(ctx, name, early == null ? body : c -> c.take(ctx, early), true, false);
    }

    private static final Map<String, Future<LogicCase>> AHEAD = new HashMap<>();
    private static final ThreadGroup AHEAD_THREADS = new ThreadGroup("logic-ahead");

    /**
     * Starts the cases the filter names of these now, one after the other on a thread of their own, while the suite goes on;
     * {@link #runOffClient} takes what they checked once it gets to them. For bodies that mostly wait for other processes and
     * leave alone all that another case uses: the client, its settings, its files.
     */
    static void ahead(Map<String, Body> cases) {
        ExecutorService one = Executors.newSingleThreadExecutor(task -> new Thread(AHEAD_THREADS, task));
        cases.forEach((name, body) -> {
            if (Scenario.named(name)) {
                AHEAD.put(name, one.submit(() -> {
                    LogicCase c = new LogicCase(name, false);
                    body.run(c);
                    return c;
                }));
            }
        });
        one.shutdown();
    }

    /** Whether this is a thread of {@link #ahead}, which must not wait in client ticks. */
    static boolean isAhead() {
        return Thread.currentThread().getThreadGroup() == AHEAD_THREADS;
    }

    private void take(ClientGameTestContext ctx, Future<LogicCase> early) throws Exception {
        while (!early.isDone()) {
            ctx.waitTick();
        }
        try {
            LogicCase done = early.get();
            checks = done.checks;
            skipped = done.skipped;
            failures.addAll(done.failures);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Error error) {
                throw error;
            }
            throw (Exception) e.getCause();
        }
    }

    private static Boolean run(ClientGameTestContext ctx, String name, Body body, boolean offClient, boolean breaking) {
        if (Scenario.skip(name)) {
            return null;
        }
        if (asking) {
            throw new Asked();
        }
        SuiteVerdict.expect(name);
        Report.caseStarted(name);
        Speed.caseBegins(name);
        Coverage.currentCase(name);
        long logMark = LogTap.mark();
        LogicCase c = new LogicCase(name, false);
        Throwable thrown;
        try {
            java.util.function.Supplier<Throwable> work = () -> {
                try {
                    Mod.Mark health = ModUnderTest.loaded("killer560smod") ? Mod.mark() : null;
                    body.run(c);
                    if (health != null && !breaking) {
                        Mod.assertHealthy(health);
                    }
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            };
            thrown = offClient ? work.get() : ctx.computeOnClient(mc -> work.get());
        } catch (Throwable t) {
            thrown = t;
        } finally {
            Speed.caseEnds();
        }
        try {
            if (thrown instanceof VirtualMachineError fatal) {
                throw fatal;
            }
            if (thrown == null && c.checks == 0 && c.skipped == 0) {
                thrown = new AssertionError("[" + name + "] ran no checks - it tested nothing");
            }
            if (thrown == null && !c.failures.isEmpty()) {
                thrown = new AssertionError(c.failures.size() + " of " + c.checks + " check(s) failed: "
                        + String.join(" || ", c.failures));
            }
            String summary = c.checks + " check(s)" + (c.skipped > 0 ? ", " + c.skipped + " skipped" : "");
            if (thrown == null) {
                SuiteVerdict.finished(name);
                Report.caseFinished(name, "PASS", "n/a (no server)", summary, List.of(), LogTap.since(logMark));
                System.out.println("[" + name + "] PASS (" + summary + ")");
                return true;
            }
            SuiteVerdict.failCase(name, thrown);
            Report.caseFinished(name, "FAIL", "n/a (no server)", thrown.getClass().getSimpleName() + ": "
                    + thrown.getMessage(), List.of(), LogTap.since(logMark));
            return false;
        } finally {
            Coverage.currentCase("");
        }
    }

    String name() {
        return name;
    }

    /** A soft check: counted, and on failure recorded (with {@code detail}) without stopping the case. */
    boolean check(String label, boolean ok, String detail) {
        checks++;
        if (!ok) {
            failures.add(label + (detail == null || detail.isEmpty() ? "" : ": " + detail));
            if (!silent) {
                Report.note(name, "FAIL " + label + (detail == null || detail.isEmpty() ? "" : ": " + detail));
            }
        }
        return ok;
    }

    boolean check(String label, boolean ok) {
        return check(label, ok, "");
    }

    /** {@code expected.equals(actual)}, quoting both on failure. */
    boolean eq(String label, Object expected, Object actual) {
        return check(label, Objects.equals(expected, actual), "expected <" + expected + "> but was <" + actual + ">");
    }

    /** |expected - actual| <= tol. */
    boolean near(String label, double expected, double actual, double tol) {
        return check(label, Math.abs(expected - actual) <= tol,
                "expected " + expected + " +/- " + tol + " but was " + actual);
    }

    /** The supplier must not throw; returns its value (null when it threw - the failure is recorded). */
    <T> T noThrow(String label, Supplier<T> s) {
        try {
            T v = s.get();
            check(label, true);
            return v;
        } catch (Throwable t) {
            check(label, false, "threw " + rootCause(t));
            return null;
        }
    }

    /** A sub-check that could not run (named, with the reason). Never counts as a pass. */
    void skip(String label, String why) {
        skipped++;
        Report.note(name, "SKIP " + label + ": " + why);
    }

    void note(String text) {
        if (!silent) {
            Report.note(name, text);
        }
    }

    static String rootCause(Throwable t) {
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t.toString();
    }

    /**
     * Waits until wall time {@code atMs} on the calling (render) thread, pumping the window's events every 5 ms (SDL on 26.3, GLFW on 26.2): a
     * wall-paced case sleeps on the render thread for seconds, and with no events pumped Windows marks the window "not
     * responding" and run-scenario's freeze watcher killed the run (tickfix3-1104: 1104-logic-serverlag-grim, 14 s,
     * right after 1104-logic-split-lag's 12 s, twice in three runs).
     */
    static void waitUntil(long atMs) throws InterruptedException {
        long d;
        while ((d = atMs - System.currentTimeMillis()) > 0) {
            Thread.sleep(Math.min(d, 5L));
            if (!pumpLooked) {
                // LWJGL is not on the gametest compile classpath: ask Minecraft's loader. 26.3 runs on SDL3, 26.2 on GLFW.
                pumpLooked = true;
                ClassLoader cl = net.minecraft.client.Minecraft.class.getClassLoader();
                for (String[] m : new String[][] {{"org.lwjgl.sdl.SDLEvents", "SDL_PumpEvents"}, {"org.lwjgl.glfw.GLFW", "glfwPollEvents"}}) {
                    try {
                        pump = Class.forName(m[0], false, cl).getMethod(m[1]);
                        break;
                    } catch (ReflectiveOperationException ignored) {
                        // try the next windowing library; with neither the wait is a plain sleep
                    }
                }
            }
            if (pump != null) {
                try {
                    pump.invoke(null);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(pump.getName() + " failed", e);
                }
            }
        }
    }

    private static boolean pumpLooked;
    private static java.lang.reflect.Method pump;
}
