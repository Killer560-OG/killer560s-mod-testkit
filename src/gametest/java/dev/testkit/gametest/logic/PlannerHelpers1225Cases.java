package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The threads a waited-for plan depends on get a core on a busy PC (mod flake-planner-helpers-1225). While every core is busy
 * Windows gives a ready thread of the lowest priority none for up to 4 s, and the planner thread waits for the warming threads
 * in every step, with his trip behind it.
 *
 * <p><b>1225-logic-planner-helpers</b>: the warming threads run at normal priority from the press of a trip, or the tick after
 * another feature's plan was asked for, until the plan is in, and at the lowest before and after, also while the planner thread
 * works ahead for nobody. The Water Board's planner thread runs at normal priority.
 */
final class PlannerHelpers1225Cases {
    private static final String AC = "livemap.autoclear.";
    private static final String EXEC = AC + "ClearExecutor";

    static ClientGameTestContext ctx;

    private PlannerHelpers1225Cases() {
    }

    static void priorities(LogicCase c) throws Exception {
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(20);
            startHelpers();
            List<Integer> idle = ranks();
            c.check("the planner has warming threads", idle.size() > 1, idle + "");
            c.check("they run at the lowest priority while nothing waits", all(idle, Thread.MIN_PRIORITY), idle + "");

            CountDownLatch plan = new CountDownLatch(1);
            ctx.runOnClient(mc -> Mod.staticCall(EXEC, "onPlanner", hold(plan)));
            ctx.waitTicks(2);
            List<Integer> during = ranks();
            plan.countDown();
            c.check("at normal priority while another feature's plan is waited for", all(during, Thread.NORM_PRIORITY), during + "");
            c.check("at the lowest again once it is done", settles(), ranks() + "");

            CountDownLatch ahead = new CountDownLatch(1);
            AtomicReference<List<Integer>> pressed = new AtomicReference<>();
            ctx.runOnClient(mc -> Mod.staticCall(EXEC, "onPlannerBackground", hold(ahead)));
            ctx.waitTicks(2);
            List<Integer> working = ranks();
            ctx.runOnClient(mc -> {
                Mod.staticCall(EXEC, "etherPath", mc.player.blockPosition().offset(40, 0, 0), (Runnable) () -> {
                });
                pressed.set(ranks());
            });
            boolean waits = (Boolean) Mod.staticCall(EXEC, "tripSearchWaiting");
            ahead.countDown();
            c.check("at the lowest while the planner thread works ahead for nobody", all(working, Thread.MIN_PRIORITY), working + "");
            c.check("the trip waits behind that work", waits);
            c.check("at normal priority the moment a trip is asked for", all(pressed.get(), Thread.NORM_PRIORITY), pressed.get() + "");
            c.check("at the lowest again once the trip was planned", settles(), ranks() + "");
            c.note("RESULT warming threads: idle " + idle + ", another feature's plan " + during + ", working ahead " + working
                    + ", a trip pressed " + pressed.get());

            AtomicInteger water = new AtomicInteger();
            CountDownLatch ran = new CountDownLatch(1);
            Mod.staticCall("puzzlesolvers.WaterBoardLive", "submit", (Runnable) () -> {
                water.set(Thread.currentThread().getPriority());
                ran.countDown();
            });
            c.check("the Water Board's planner thread runs", ran.await(20, TimeUnit.SECONDS));
            c.check("it runs at normal priority", water.get() >= Thread.NORM_PRIORITY, water.get() + "");
        }
    }

    /** Every thread of the warming pool, made on the planner thread as in play: one job each, none ending before all run. */
    private static void startHelpers() throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        ctx.runOnClient(mc -> Mod.staticCall(EXEC, "onPlannerBackground", (Runnable) () -> {
            ExecutorService workers = (ExecutorService) Mod.staticCall(AC + "EtherwarpPathfinder", "workers");
            int n = workers == null ? 0 : (int) Mod.staticField(AC + "EtherwarpPathfinder", "workerCount");
            CountDownLatch all = new CountDownLatch(n);
            for (int i = 0; i < n; i++) {
                workers.execute(() -> {
                    all.countDown();
                    hold(all).run();
                });
            }
            hold(all).run();
            done.countDown();
        }));
        done.await(60, TimeUnit.SECONDS);
    }

    private static Runnable hold(CountDownLatch until) {
        return () -> {
            try {
                until.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
    }

    private static List<Integer> ranks() {
        return Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().equals("killer560smod-etherwarm"))
                .map(Thread::getPriority).toList();
    }

    private static boolean all(List<Integer> ranks, int priority) {
        return !ranks.isEmpty() && ranks.stream().allMatch(p -> p == priority);
    }

    /** Whether the warming threads are back at the lowest priority within five seconds. */
    private static boolean settles() {
        for (int i = 0; i < 100 && !all(ranks(), Thread.MIN_PRIORITY); i++) {
            ctx.waitTicks(1);
        }
        return all(ranks(), Thread.MIN_PRIORITY);
    }
}
