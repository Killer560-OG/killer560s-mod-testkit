package dev.testkit.warp;

import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RunnableScheduledFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.LongSupplier;

/**
 * The clock of a test client that leaves out the waiting. {@link WarpAgent} points the game's, the mod's and the cases' calls of
 * the JDK's clock here. While {@link #skip} is on and every thread of the client waits, the clock jumps to the next moment one of
 * them waits for. While any of them computes it goes at the PC's pace, so a frame, a server tick, a search on a background
 * thread and a stall are as long on this clock as they are on the PC's. With it off only the time won so far is added.
 */
public final class TimeWarp {

    /** A moment a thread or a pool waits for. */
    private static final class Wait {
        final long at;
        /** Between two frames or two server ticks. The clock jumps for no other wait: those may be for the network or another process. */
        final boolean game;
        Runnable ring;
        /** Its thread was woken and is not running yet, so the clock may not go on. The clock's thread only. */
        boolean rung;

        Wait(long at, boolean game) {
            this.at = at;
            this.game = game;
        }
    }

    /** A timed park takes 1 to 2 ms on Windows, so after each one it looks this long without parking again. */
    private static final long EAGER_NANOS = 100_000;
    /** A woken thread takes about 16 us to run; what all threads wait for must hold for longer than that. */
    private static final long SURE_NANOS = 40_000;
    /** Always "running" for the JVM: its own threads. */
    private static final Set<String> OUTSIDE = Set.of("Reference Handler", "Signal Dispatcher", "Attach Listener", "Notification Thread",
            "VirtualThread-unblocker");
    /** Calls of the JDK in which a thread waits, though its state says it runs, for whatever comes: a selector, another process, the system. */
    private static final Set<String> AWAY = Set.of("sun.nio.ch.WEPoll.wait", "sun.nio.ch.Net.accept",
            "sun.net.dns.ResolverConfigurationImpl.notifyAddrChange0", "sun.nio.ch.Iocp.getQueuedCompletionStatus",
            "sun.nio.ch.WindowsSelectorImpl$SubSelector.poll0", "sun.nio.fs.WindowsNativeDispatcher.GetQueuedCompletionStatus0",
            "java.lang.ProcessHandleImpl.waitForProcessExit0", "java.lang.ProcessImpl.waitForInterruptibly",
            "java.lang.ProcessImpl.waitForTimeoutInterruptibly");
    /** And those in which it waits for the other end of one socket. */
    private static final Set<String> SOCKET = Set.of("sun.nio.ch.Net.poll", "sun.nio.ch.Net.pollConnect", "sun.nio.ch.SocketDispatcher.read0",
            "sun.nio.ch.DatagramChannelImpl.receive0");
    /** A socket's answer is work somebody waits for. One that stays away for this long is a connection kept open. */
    private static final long ANSWER_NANOS = 10_000_000_000L;
    /** These two compute, or wait for the graphics card, which is as long on this clock as on the PC's. */
    private static final Set<String> GAME = Set.of("Render thread", "Server thread");
    /** A running thread has its stack looked at this often, from this long after it was first seen: a look takes some 50 us. */
    private static final long LOOK_NANOS = 5_000_000;

    private static final Set<Wait> WAITS = ConcurrentHashMap.newKeySet();
    private static final Map<String, Long> HELD = new ConcurrentHashMap<>();
    private static final Pool LATER = new Pool(1, task -> daemon(task, "testkit-later"));
    private static final Thread CLOCK = daemon(TimeWarp::run, "testkit-clock");
    private static final ThreadGroup ALL = root(Thread.currentThread().getThreadGroup());
    private static Thread[] threads = new Thread[128];
    /** The clock's thread only. */
    private static final Map<Thread, Look> LOOKS = new WeakHashMap<>();
    private static volatile boolean skipping;
    private static volatile long ahead;

    static {
        CLOCK.setPriority(Thread.MAX_PRIORITY);
        CLOCK.start();
    }

    private TimeWarp() {
    }

    private static ThreadGroup root(ThreadGroup group) {
        return group.getParent() == null ? group : root(group.getParent());
    }

    private static Thread daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        return thread;
    }

    public static void skip(boolean on) {
        skipping = on;
        LockSupport.unpark(CLOCK);
    }

    /** What kept the clock at the PC's pace since {@link #forget}: thread names without their numbers, to nanoseconds. */
    public static Map<String, Long> held() {
        return Map.copyOf(HELD);
    }

    public static void forget() {
        HELD.clear();
    }

    private static void run() {
        long last = System.nanoTime();
        long eager = 0;
        while (true) {
            long next = ring();
            String busy = !skipping ? "" : busy();
            if (busy == null) {
                for (long sure = System.nanoTime() + SURE_NANOS; System.nanoTime() < sure; ) {
                    Thread.onSpinWait();
                }
                busy = busy();
                if (busy == null) {
                    busy = jump() ? "jump" : "outside";
                }
            }
            long now = System.nanoTime();
            if (skipping) {
                HELD.merge(busy, now - last, Long::sum);
            }
            last = now;
            if (busy.equals("jump")) {
                eager = now + EAGER_NANOS;
            } else if (!skipping) {
                LockSupport.parkNanos(Math.min(next - nanoTime(), 1_000_000_000L));
            } else if (now < eager) {
                Thread.onSpinWait();
            } else {
                LockSupport.parkNanos(1_000_000);
                eager = System.nanoTime() + EAGER_NANOS;
            }
        }
    }

    /** Wakes what waits for a moment that has come, which its own timer, set at the PC's pace, does too late. The next moment, or never. */
    private static long ring() {
        long now = nanoTime();
        long next = Long.MAX_VALUE;
        for (Wait wait : WAITS) {
            if (wait.at > now) {
                next = Math.min(next, wait.at);
            } else if (!wait.rung) {
                wait.rung = true;
                wait.ring.run();
            }
        }
        return next;
    }

    /** The name of a thread that is not waiting, or has a task to begin, null when there is none. */
    private static String busy() {
        int count = ALL.enumerate(threads, true);
        while (count == threads.length) {
            threads = new Thread[count * 2];
            count = ALL.enumerate(threads, true);
        }
        long now = System.nanoTime();
        String busy = null;
        for (int i = 0; i < count; i++) {
            Thread thread = threads[i];
            boolean runs = thread.getState() == Thread.State.RUNNABLE;
            boolean game = GAME.contains(thread.getName());
            if (thread != CLOCK && (runs ? game || !OUTSIDE.contains(thread.getName()) && !away(thread, now) : busy == null && Handed.over(thread))) {
                if (busy == null) {
                    busy = thread.getName().replaceAll("[-#]?\\d+", "") + (runs ? "" : " (handed over)");
                }
                if (game) {
                    break; // the others are only gone through to look at them all at once
                }
            }
        }
        if (busy != null) {
            return busy;
        }
        for (Wait wait : WAITS) {
            if (wait.rung) {
                return "waking";
            }
        }
        return null;
    }

    /** What the last look at a running thread found. */
    private static final class Look {
        long next;
        boolean away;
        /** All it ever allocated, which goes on as soon as it does anything with what it waited for. */
        long bytes = -1;
        /** Since when it waits for a socket, 0 when it does not. */
        long asked;
        /** The requests its HttpClient has no whole answer to yet, null when it is no HttpClient's. */
        final LongSupplier owed;

        Look(Thread thread, long next) {
            this.next = next;
            this.owed = Handed.owed(thread);
        }
    }

    /**
     * Whether a running thread only waits in a native call for something outside the client, and did all the time since the look before.
     * One without a Java stack is the system's own, attached to the JVM. A read or write of a file is none of these waits, and neither
     * is a selector whose HttpClient is owed an answer.
     */
    private static boolean away(Thread thread, long now) {
        Look look = LOOKS.get(thread);
        if (look == null) {
            LOOKS.put(thread, new Look(thread, now + LOOK_NANOS));
            return false;
        }
        if (now < look.next && !look.away) {
            return false;
        }
        long bytes = Bytes.of(thread);
        if (now < look.next && bytes != look.bytes) { // it went on since: its next look is as far off as a new thread's
            look.away = false;
            look.bytes = bytes;
            look.next = now + LOOK_NANOS;
        } else if (now >= look.next) {
            StackTraceElement[] stack = thread.getStackTrace();
            boolean socket = socket(stack);
            look.asked = !socket || bytes != look.bytes ? 0 : look.asked == 0 ? now : look.asked;
            look.away = bytes == look.bytes && (socket ? now - look.asked > ANSWER_NANOS : waits(stack));
            look.bytes = bytes;
            look.next = now + LOOK_NANOS;
        }
        return look.away && (look.owed == null || look.owed.getAsLong() <= 0);
    }

    private static boolean waits(StackTraceElement[] stack) {
        return stack.length == 0 || AWAY.contains(call(stack[0])) || accepts(stack)
                // The pipe from a child process. Any other read of this kind is a file's.
                || call(stack[0]).startsWith("java.io.FileInputStream.read") && within(stack, "java.lang.Process$PipeInputStream", "read");
    }

    private static boolean socket(StackTraceElement[] stack) {
        return stack.length > 0 && SOCKET.contains(call(stack[0])) && !accepts(stack);
    }

    /** A server's wait for the next connection, which with a time limit is the same call as a wait for an answer. */
    private static boolean accepts(StackTraceElement[] stack) {
        return SOCKET.contains(call(stack[0])) && (within(stack, "sun.nio.ch.NioSocketImpl", "accept")
                || within(stack, "sun.nio.ch.ServerSocketChannelImpl", "accept"));
    }

    private static String call(StackTraceElement at) {
        return at.getClassName() + "." + at.getMethodName();
    }

    private static boolean within(StackTraceElement[] stack, String type, String method) {
        for (int i = 1; i < Math.min(stack.length, 8); i++) {
            if (stack[i].getMethodName().equals(method) && stack[i].getClassName().equals(type)) {
                return true;
            }
        }
        return false;
    }

    /** Loaded at the first look, not while the JVM starts. */
    private static final class Bytes {
        private static final com.sun.management.ThreadMXBean JVM = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

        static long of(Thread thread) {
            return JVM.getThreadAllocatedBytes(thread.threadId());
        }
    }

    private static boolean jump() {
        long next = Long.MAX_VALUE;
        boolean game = false;
        for (Wait wait : WAITS) {
            next = Math.min(next, wait.at);
            game |= wait.game;
        }
        if (game) {
            ahead += Math.max(0, next - nanoTime());
            ring();
        }
        return game;
    }

    public static long nanoTime() {
        return System.nanoTime() + ahead;
    }

    /** In place of GLFW's clock, which the game's ticks go by on 26.2; on 26.3 it is SDL's, for which {@link #nanoTime} stands. */
    public static double seconds() {
        return nanoTime() / 1e9;
    }

    public static long currentTimeMillis() {
        return System.currentTimeMillis() + ahead / 1_000_000;
    }

    /** Until {@code at}, when the next frame is due. The game's own limiter spins through the end of it, which holds the clock. */
    public static void frame(long at) {
        for (long left = at - nanoTime(); left > 0 && skipping; left = at - nanoTime()) {
            Thread.interrupted();
            park(null, left, true);
        }
    }

    public static void parkNanos(long nanos) {
        park(null, nanos, false);
    }

    public static void parkNanos(Object blocker, long nanos) {
        park(blocker, nanos, Thread.currentThread().getName().equals("Server thread"));
    }

    private static void park(Object blocker, long nanos, boolean game) {
        if (!skipping || nanos <= 0) {
            LockSupport.parkNanos(blocker, nanos);
            return;
        }
        Thread me = Thread.currentThread();
        Wait wait = new Wait(nanoTime() + nanos, game);
        wait.ring = () -> LockSupport.unpark(me);
        WAITS.add(wait);
        LockSupport.unpark(CLOCK);
        LockSupport.parkNanos(blocker, nanos);
        WAITS.remove(wait);
    }

    public static void sleep(long millis) throws InterruptedException {
        if (!skipping || millis <= 0) {
            Thread.sleep(millis);
        } else {
            sleep(Duration.ofMillis(millis));
        }
    }

    public static void sleep(long millis, int nanos) throws InterruptedException {
        sleep(Duration.ofNanos(TimeUnit.MILLISECONDS.toNanos(millis) + nanos));
    }

    public static void sleep(Duration time) throws InterruptedException {
        long until = nanoTime() + time.toNanos();
        do {
            if (Thread.interrupted()) {
                throw new InterruptedException();
            }
            parkNanos(until - nanoTime());
        } while (until > nanoTime());
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
    }

    public static Instant now() {
        return Instant.now().plusNanos(ahead);
    }

    public static Executor delayedExecutor(long delay, TimeUnit unit) {
        return task -> LATER.schedule(() -> CompletableFuture.runAsync(task), delay, unit);
    }

    public static Executor delayedExecutor(long delay, TimeUnit unit, Executor executor) {
        return task -> LATER.schedule(() -> executor.execute(task), delay, unit);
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

    /** Runs a task at its moment of this clock. Repeating ones keep the PC's pace: they outlive the case that was running at their start. */
    public static class Pool extends ScheduledThreadPoolExecutor {

        public Pool(int size) {
            super(size);
        }

        public Pool(int size, ThreadFactory threads) {
            super(size, threads);
        }

        @Override
        protected <V> RunnableScheduledFuture<V> decorateTask(Runnable task, RunnableScheduledFuture<V> planned) {
            return early(planned);
        }

        @Override
        protected <V> RunnableScheduledFuture<V> decorateTask(Callable<V> task, RunnableScheduledFuture<V> planned) {
            return early(planned);
        }

        /** The pool's own timer goes by the PC's clock, so the task is taken out of its queue and run when this one gets there first. */
        private <V> RunnableScheduledFuture<V> early(RunnableScheduledFuture<V> planned) {
            long left = planned.getDelay(TimeUnit.NANOSECONDS);
            if (left > 0 && !planned.isPeriodic()) {
                Wait wait = new Wait(nanoTime() + left, false);
                wait.ring = () -> {
                    if (isShutdown() || !remove(planned)) {
                        WAITS.remove(wait);
                        return;
                    }
                    execute(() -> {
                        WAITS.remove(wait);
                        planned.run();
                    });
                };
                WAITS.add(wait);
                LockSupport.unpark(CLOCK);
            }
            return planned;
        }
    }
}
