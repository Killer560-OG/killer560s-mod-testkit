package dev.testkit.warp;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Delayed;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Whether a waiting pool thread has a task it has not begun. When the PC is full a woken thread gets its turn 10 to 30 ms later,
 * and looks idle until then: a clock that went on would make a planner's answer game ticks late.
 */
final class Handed {

    private static final Object NONE = new Object();
    /** The worker of each pool thread. The clock's thread only. */
    private static final Map<Thread, Object> WORKERS = new WeakHashMap<>();
    private static final Class<?> WORKER;
    private static final Field HOLDER;
    private static final Field TASK;
    private static final Field POOL;
    private static final Method RUNS;

    static {
        try {
            WORKER = Class.forName("java.util.concurrent.ThreadPoolExecutor$Worker");
            POOL = open(WORKER.getDeclaredField("this$0"));
            RUNS = WORKER.getDeclaredMethod("isLocked");
            RUNS.setAccessible(true);
            HOLDER = open(Thread.class.getDeclaredField("holder"));
            TASK = open(HOLDER.getType().getDeclaredField("task"));
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private Handed() {
    }

    private static Field open(Field field) {
        field.setAccessible(true);
        return field;
    }

    static boolean over(Thread thread) {
        if (thread instanceof ForkJoinWorkerThread worker) {
            ForkJoinPool pool = worker.getPool();
            return pool.hasQueuedSubmissions() || pool.getQueuedTaskCount() > 0;
        }
        try {
            Object worker = WORKERS.get(thread);
            if (worker == null) {
                Object holder = HOLDER.get(thread);
                Object task = holder == null ? null : TASK.get(holder);
                WORKERS.put(thread, worker = WORKER.isInstance(task) ? task : NONE);
            }
            if (worker == NONE || (Boolean) RUNS.invoke(worker)) {
                return false; // no pool's, or in the middle of a task and waiting for something itself
            }
            BlockingQueue<Runnable> tasks = ((ThreadPoolExecutor) POOL.get(worker)).getQueue();
            return !tasks.isEmpty() && (!(POOL.get(worker) instanceof ScheduledThreadPoolExecutor)
                    || tasks.peek() instanceof Delayed first && first.getDelay(TimeUnit.NANOSECONDS) <= 0);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
