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
 */
public final class TimeWarp {

    private record Clock(long real, long shown, double rate) {
        long at(long now) {
            return rate == 1 ? shown + (now - real) : shown + (long) ((now - real) * rate);
        }
    }

    private static volatile Clock clock = new Clock(0, 0, 1);

    private TimeWarp() {
    }

    public static synchronized void rate(double rate) {
        long now = System.nanoTime();
        clock = new Clock(now, clock.at(now), rate);
    }

    public static double rate() {
        return clock.rate;
    }

    public static long nanoTime() {
        return clock.at(System.nanoTime());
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
            Thread.sleep(Duration.ofNanos(real(TimeUnit.MILLISECONDS.toNanos(millis))));
        }
    }

    public static void sleep(long millis, int nanos) throws InterruptedException {
        Thread.sleep(Duration.ofNanos(real(TimeUnit.MILLISECONDS.toNanos(millis) + nanos)));
    }

    public static void sleep(Duration time) throws InterruptedException {
        Thread.sleep(Duration.ofNanos(real(time.toNanos())));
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
        return CompletableFuture.delayedExecutor(real(unit.toNanos(delay)), TimeUnit.NANOSECONDS);
    }

    public static Executor delayedExecutor(long delay, TimeUnit unit, Executor executor) {
        return CompletableFuture.delayedExecutor(real(unit.toNanos(delay)), TimeUnit.NANOSECONDS, executor);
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
            return super.schedule(task, real(unit.toNanos(delay)), TimeUnit.NANOSECONDS);
        }

        @Override
        public <V> ScheduledFuture<V> schedule(Callable<V> task, long delay, TimeUnit unit) {
            return super.schedule(task, real(unit.toNanos(delay)), TimeUnit.NANOSECONDS);
        }
    }
}
