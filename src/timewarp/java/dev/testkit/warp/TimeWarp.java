package dev.testkit.warp;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

/**
 * The clock of a test client whose time runs faster than the PC's. {@link WarpAgent} points the game's, the mod's and the
 * cases' calls of the JDK's clock here, so ticks, sleeps, schedules and every elapsed-time check stay in step with each
 * other: for the code in the client it is an ordinary client on a slower PC. At rate 1 only the time won so far is added.
 *
 * <p>The clock runs ahead for one game tick at a time and then at the PC's pace until {@link #tick} says the next one
 * began. So a loaded PC gets a client that is less fast, and a stall of 200 ms is not three times as long inside.
 */
public final class TimeWarp {

    /** How far one {@link #tick} lets the clock run ahead: a game tick, and room for one that starts a little late. */
    private static final double WINDOW_NANOS = 60e6;

    private record Clock(long real, long shown, double rate, long fastNanos) {
        long at(long now) {
            long passed = now - real;
            return shown + passed + (long) (Math.min(passed, fastNanos) * (rate - 1));
        }
    }

    private static volatile Clock clock = new Clock(0, 0, 1, 0);

    private TimeWarp() {
    }

    public static synchronized void rate(double rate) {
        long now = System.nanoTime();
        clock = new Clock(now, clock.at(now), rate, (long) (WINDOW_NANOS / rate));
    }

    /** A game tick begins: the clock may run ahead for the length of it. */
    public static synchronized void tick() {
        if (clock.rate != 1) {
            rate(clock.rate);
        }
    }

    public static double rate() {
        return clock.rate;
    }

    public static long nanoTime() {
        return clock.at(System.nanoTime());
    }

    /** In place of GLFW's clock, which the game's ticks go by on 26.2; on 26.3 it is SDL's, for which {@link #nanoTime} stands. */
    public static double seconds() {
        return nanoTime() / 1e9;
    }

    public static long currentTimeMillis() {
        long now = System.nanoTime();
        return System.currentTimeMillis() + (clock.at(now) - now) / 1_000_000;
    }

    private static long real(long nanos) {
        return nanos <= 0 ? nanos : Math.max(1, (long) (nanos / clock.rate));
    }

    public static void sleep(long millis) throws InterruptedException {
        if (clock.rate == 1 || millis <= 0) {
            Thread.sleep(millis);
        } else {
            sleep(Duration.ofMillis(millis));
        }
    }

    public static void sleep(long millis, int nanos) throws InterruptedException {
        sleep(Duration.ofNanos(TimeUnit.MILLISECONDS.toNanos(millis) + nanos));
    }

    /** Never shorter than asked by this clock, which may have slowed down in the meantime. */
    public static void sleep(Duration time) throws InterruptedException {
        long until = nanoTime() + time.toNanos();
        long left = time.toNanos();
        do {
            Thread.sleep(Duration.ofNanos(real(left)));
            left = until - nanoTime();
        } while (left > 0);
    }

    /** A scheduled task that came early, because the clock slowed down after it was planned, waits for its time. */
    private static Runnable due(long delayNanos, Runnable task) {
        long at = nanoTime() + delayNanos;
        return () -> {
            awaitTime(at);
            task.run();
        };
    }

    private static void awaitTime(long at) {
        long left = at - nanoTime();
        if (left > 0) {
            try {
                sleep(Duration.ofNanos(left));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public static void parkNanos(long nanos) {
        LockSupport.parkNanos(real(nanos));
    }

    public static void parkNanos(Object blocker, long nanos) {
        LockSupport.parkNanos(blocker, real(nanos));
    }

    public static Instant now() {
        long now = System.nanoTime();
        return Instant.now().plusNanos(clock.at(now) - now);
    }

    public static Executor delayedExecutor(long delay, TimeUnit unit) {
        long nanos = unit.toNanos(delay);
        Executor later = CompletableFuture.delayedExecutor(real(nanos), TimeUnit.NANOSECONDS);
        return task -> later.execute(due(nanos, task));
    }

    public static Executor delayedExecutor(long delay, TimeUnit unit, Executor executor) {
        long nanos = unit.toNanos(delay);
        Executor later = CompletableFuture.delayedExecutor(real(nanos), TimeUnit.NANOSECONDS, executor);
        return task -> later.execute(due(nanos, task));
    }

    public static ScheduledExecutorService newSingleThreadScheduledExecutor() {
        return new Pool(1, Executors.defaultThreadFactory());
    }

    public static ScheduledExecutorService newSingleThreadScheduledExecutor(ThreadFactory threads) {
        return new Pool(1, threads);
    }

    public static ScheduledExecutorService newScheduledThreadPool(int size) {
        return new Pool(size, Executors.defaultThreadFactory());
    }

    public static ScheduledExecutorService newScheduledThreadPool(int size, ThreadFactory threads) {
        return new Pool(size, threads);
    }

    /** The names the agent gives the {@code now()} methods of java.time: they differ only in what they return. */
    public static LocalDateTime localDateTime() {
        return LocalDateTime.ofInstant(now(), ZoneId.systemDefault());
    }

    public static LocalTime localTime() {
        return localDateTime().toLocalTime();
    }

    public static LocalDate localDate() {
        return localDateTime().toLocalDate();
    }

    public static LocalDate localDate(ZoneId zone) {
        return LocalDate.ofInstant(now(), zone);
    }

    public static ZonedDateTime zonedDateTime() {
        return now().atZone(ZoneId.systemDefault());
    }

    public static ZonedDateTime zonedDateTime(ZoneId zone) {
        return now().atZone(zone);
    }

    /** Repeating tasks keep the real pace: they outlive the case that was running at their start. */
    public static class Pool extends ScheduledThreadPoolExecutor {

        public Pool(int size) {
            super(size);
        }

        public Pool(int size, ThreadFactory threads) {
            super(size, threads);
        }

        @Override
        public ScheduledFuture<?> schedule(Runnable task, long delay, TimeUnit unit) {
            long nanos = unit.toNanos(delay);
            return super.schedule(due(nanos, task), real(nanos), TimeUnit.NANOSECONDS);
        }

        @Override
        public <V> ScheduledFuture<V> schedule(Callable<V> task, long delay, TimeUnit unit) {
            long nanos = unit.toNanos(delay);
            long at = nanoTime() + nanos;
            return super.schedule(() -> {
                awaitTime(at);
                return task.call();
            }, real(nanos), TimeUnit.NANOSECONDS);
        }
    }
}
