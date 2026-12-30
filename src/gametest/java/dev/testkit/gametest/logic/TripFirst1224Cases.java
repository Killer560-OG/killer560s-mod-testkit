package dev.testkit.gametest.logic;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A trip he is about to make never waits behind background planning (mod planner-wait-1224).
 *
 * <p><b>1224-logic-ac-tripfirst</b>: a walled floor of 16 rooms (a snake) with the door between the first two shut. The
 * door opens: the trip through it must come long before the whole graph has been re-checked, with as many warps as a graph
 * warmed on the open floor plans. The re-check itself must stop for a waiting trip and still end complete afterwards.
 *
 * <p><b>1224-logic-ac-tripqueue</b>: five jobs of 200 ms are queued on the planner thread, then a trip is asked for: it goes
 * after the job that is running, not after all five. A trip canceled while it is queued is never searched.
 *
 * <p><b>1225-logic-ac-cachewait</b> (mod planner-giveway-1225): the same floor, known only up to the shut door. A trip worked
 * out ahead of time from the last room has no distance fields to go by and runs to its 670 ms deadline; a trip he asks for
 * 50 ms into it must not stand behind the rest. Origin: about 620 ms.
 *
 * <p><b>1228-logic-ac-quickwait</b> (mod quickgraph-wait-1228): the full graph has never been warm, so trips go on the quick
 * one, and a busy PC (each job of its helper threads 25 ms late) finishes that slowly. A trip right after a door opened,
 * and one on a floor nothing is known of yet, must not wait for it, and take a finished quick graph's warps.
 *
 * <p><b>1227-logic-ac-tileahead</b> (mod ac-worse-1227): the tile that may be asked for in a tick is searched ahead (60 ms, the
 * late-search test switch) and then a trip somewhere else is asked for: it must not wait for that search.
 */
final class TripFirst1224Cases {
    private static final String AC = "livemap.autoclear.";
    private static final String EXEC = AC + "ClearExecutor";
    private static final int FLOOR_Y = 64;
    private static final int HALF = 90;
    private static final int ROOM = 45;
    private static final int STEP = 3;
    private static final int THREADS = 2;
    private static final Pattern WAITED = Pattern.compile("the search to .* waited ([0-9.]+) ms for the planner thread");

    static ClientGameTestContext ctx;
    /** The door between room 0 and room 1 (x = -45). */
    private static volatile boolean open;

    private TripFirst1224Cases() {
    }

    private static final class Floor {
        final Class<?> gridI = Mod.cls(AC + "EtherSearch$Grid");
        final Class<?> hopC = Mod.cls(AC + "EtherSearch$Hop");
        final Class<?> goalC = Mod.cls(AC + "WarpGraph$Goal");
        final Class<?> wgc = Mod.cls(AC + "WarpGraph");
        final Class<?> fgc = Mod.cls(AC + "FloorGraphs");
        final Object grid = proxy(gridI, (name, a) -> name.equals("flags")
                ? wall((int) a[0], (int) a[2]) || pillar((int) a[0], (int) a[1], (int) a[2]) ? 1 << 4 : 9 : null);
        final Supplier<Object> grids = () -> grid;
        final ExecutorService workers;
        final Object full;
        final Object quick;
        final Object floor;
        final Method warm;
        final Method plan;
        /** Where the warm-up starts: the far room by default, so that both sides of a shut door are known. */
        BlockPos seed = spot(1);

        Floor(ExecutorService workers) throws ReflectiveOperationException {
            this(workers, false);
        }

        Floor(ExecutorService workers, boolean withQuick) throws ReflectiveOperationException {
            this.workers = workers;
            Class<?> ruleI = Mod.cls(AC + "WarpGraph$LandingRule");
            Class<?> tilesI = Mod.cls(AC + "WarpGraph$Tiles");
            Object rule = proxy(ruleI, (name, a) -> name.equals("ok") ? pillar((int) a[1], (int) a[2], (int) a[3]) : null);
            Object tiles = proxy(tilesI, (name, a) -> switch (name) {
                case "tileOf" -> pillar((int) a[0], (int) a[1], (int) a[2]) ? room((int) a[0], (int) a[2]) : -1;
                case "cellOf" -> Math.abs((int) a[0]) <= HALF && Math.abs((int) a[1]) <= HALF
                        ? room((int) a[0], (int) a[1]) : -1;
                case "count" -> 16;
                default -> null;
            });
            Constructor<?> wc = wgc.getDeclaredConstructor(double.class, double.class, int.class, ruleI, int.class, int.class);
            wc.setAccessible(true);
            full = wc.newInstance(57.0, 1.05, 2, rule, FLOOR_Y - 20, FLOOR_Y + 45);
            wgc.getMethod("setTiles", tilesI).invoke(full, tiles);
            quick = withQuick ? wc.newInstance(57.0, 1.05, fgc.getField("QUICK_BUCKET").getInt(null), rule, FLOOR_Y - 20,
                    FLOOR_Y + 45) : null;
            if (withQuick) {
                wgc.getMethod("setTiles", tilesI).invoke(quick, tiles);
            }
            floor = fgc.getConstructor(wgc, wgc).newInstance(full, quick);
            warm = fgc.getMethod("warm", gridI, Supplier.class, ExecutorService.class, int.class, double.class,
                    double.class, double.class, long.class, BooleanSupplier.class);
            plan = fgc.getMethod("plan", gridI, Supplier.class, ExecutorService.class, int.class, hopC, goalC, goalC,
                    long.class, long.class, int.class);
        }

        /** One warm-up step; returns whether there is more to do. */
        boolean step(BooleanSupplier yieldTo) throws ReflectiveOperationException {
            Vec3 s = feet(seed);
            return (boolean) warm.invoke(floor, grid, grids, workers, THREADS, s.x, s.y, s.z, 50_000_000L, yieldTo);
        }

        void finish() throws ReflectiveOperationException {
            long end = System.nanoTime() + 120_000_000_000L;
            while (System.nanoTime() < end && step(() -> false)) {
                // the whole floor
            }
        }

        /** The quick graph alone, warmed by {@code helpers}; the full one stays as it is. */
        void finishQuick(ExecutorService helpers) throws ReflectiveOperationException {
            long end = System.nanoTime() + 120_000_000_000L;
            while (System.nanoTime() < end && stepQuick(helpers, () -> false)) {
                // the whole floor
            }
        }

        /** One warm-up step of the quick graph alone; returns whether there is more to do. */
        boolean stepQuick(ExecutorService helpers, BooleanSupplier yieldTo) throws ReflectiveOperationException {
            Vec3 s = feet(seed);
            return (boolean) wgc.getMethod("warm", gridI, Supplier.class, ExecutorService.class, int.class, double.class,
                    double.class, double.class, long.class, BooleanSupplier.class)
                    .invoke(quick, grid, grids, helpers, THREADS, s.x, s.y, s.z, 50_000_000L, yieldTo);
        }

        boolean is(Object graph, String what) throws ReflectiveOperationException {
            return (boolean) wgc.getMethod(what).invoke(graph);
        }

        boolean done() throws ReflectiveOperationException {
            return (boolean) wgc.getMethod("warmDone").invoke(full);
        }

        /** The warps of the trip, or -1 for no way. */
        int trip(BlockPos from, BlockPos to) throws ReflectiveOperationException {
            List<?> p = (List<?>) plan.invoke(floor, grid, grids, workers, THREADS, hop(hopC, feet(from)), goal(goalC, to),
                    null, System.nanoTime(), 20_000_000_000L, 64);
            return p == null ? -1 : p.size();
        }

        /**
         * A search of the trip cache's (nobody waits for it). {@code waitAt} ms into it a trip is waiting; negative: never.
         * Returns its warps (-1: none), its ms, and 1 when it says it gave way.
         */
        double[] ahead(BlockPos from, BlockPos to, double waitAt) throws ReflectiveOperationException {
            Object s = hop(hopC, feet(from));
            Object g = goal(goalC, to);
            long t0 = System.nanoTime();
            fgc.getField("giveWay").set(floor, (BooleanSupplier) () -> waitAt >= 0 && System.nanoTime() - t0 > waitAt * 1e6);
            try {
                List<?> p = (List<?>) plan.invoke(floor, grid, grids, workers, THREADS, s, g, null, t0, 670_000_000L, 64);
                return new double[]{p == null ? -1 : p.size(), (System.nanoTime() - t0) / 1e6,
                        fgc.getField("gaveWay").getBoolean(floor) ? 1 : 0};
            } finally {
                fgc.getField("giveWay").set(floor, null);
            }
        }

        void door(boolean isOpen) throws ReflectiveOperationException {
            open = isOpen;
            wgc.getMethod("blocksChanged", int.class, int.class, int.class, int.class, int.class, int.class)
                    .invoke(full, -45, FLOOR_Y - 20, spot(0).getZ() - 3, -45, FLOOR_Y + 45, spot(0).getZ() + 3);
        }
    }

    static void tripFirst(LogicCase c) throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(THREADS, r -> {
            Thread t = new Thread(r, "tripfirst-worker");
            t.setDaemon(true);
            return t;
        });
        try {
            open = false;
            Floor f = new Floor(workers);
            f.finish();
            c.check("the floor graph is warm", f.done());
            // Both sides of the door: the first room's own nodes come from a trip inside it.
            BlockPos inside = new BlockPos(spot(0).getX() - 12, FLOOR_Y, spot(0).getZ() - 12);
            c.check("a trip inside the first room is found", f.trip(spot(0), inside) > 0);
            f.finish();
            c.check("no way through the shut door", f.trip(spot(0), spot(1)) == -1);

            // What finishing everything costs after the door changed: the wait a trip had.
            double all = Double.MAX_VALUE;
            for (int i = 0; i < 2; i++) {
                f.door(true);
                long t0 = System.nanoTime();
                f.finish();
                all = Math.min(all, (System.nanoTime() - t0) / 1e6);
                f.door(false);
                f.finish();
            }
            double worst = 0;
            int warps = 0;
            for (int i = 0; i < 3; i++) {
                f.door(true);
                long t0 = System.nanoTime();
                warps = f.trip(spot(0), spot(1));
                worst = Math.max(worst, (System.nanoTime() - t0) / 1e6);
                c.check("the trip through the opened door is found", warps > 0, "round " + i);
                f.finish();
                f.door(false);
                f.finish();
            }
            c.note(String.format(java.util.Locale.ROOT, "RESULT finishing the graph after the door %.1f ms, the trip right"
                    + " after the door %.1f ms at worst", all, worst));
            // A warm JIT does it in about 55 ms. Enough that half of it is still far above a trip that does not wait (1 ms).
            c.check("finishing the graph is real work", all > 20, all + " ms");
            c.check("the trip does not wait for the whole graph", worst < all / 2, worst + " ms of " + all + " ms");

            // Background work stops for a waiting trip, and what it left is still done afterwards.
            f.door(true);
            long t0 = System.nanoTime();
            f.step(() -> true);
            double held = (System.nanoTime() - t0) / 1e6;
            c.note(String.format(java.util.Locale.ROOT, "RESULT a warm-up step with a trip waiting held the thread %.1f ms", held));
            c.check("the warm-up gives way in the middle of a re-check", held < all / 2, held + " ms of " + all + " ms");
            c.check("the graph is not called warm while re-checks are left", !f.done());
            f.finish();
            c.check("the graph ends warm", f.done());

            Floor fresh = new Floor(workers);
            fresh.finish();
            c.check("as many warps as a fresh graph plans", warps == fresh.trip(spot(0), spot(1)), warps + " warp(s)");
            int off = 0;
            for (int a = 0; a < 16; a++) {
                for (int b = 0; b < 16; b++) {
                    off += a != b && f.trip(spot(a), spot(b)) != fresh.trip(spot(a), spot(b)) ? 1 : 0;
                }
            }
            c.check("every trip of the re-checked graph takes a fresh graph's warps", off == 0, off + " of 240 differ");
        } finally {
            workers.shutdownNow();
        }
    }

    static void quickWait(LogicCase c) throws Exception {
        java.util.concurrent.ThreadFactory daemon = r -> {
            Thread t = new Thread(r, "quickwait-worker");
            t.setDaemon(true);
            return t;
        };
        ExecutorService fast = Executors.newFixedThreadPool(THREADS, daemon);
        AtomicInteger late = new AtomicInteger();
        ExecutorService busy = new java.util.concurrent.ThreadPoolExecutor(THREADS, THREADS, 1, java.util.concurrent.TimeUnit.MINUTES,
                new java.util.concurrent.LinkedBlockingQueue<>(), daemon) {
            @Override
            protected void beforeExecute(Thread t, Runnable r) {
                late.incrementAndGet();
                java.util.concurrent.locks.LockSupport.parkNanos(25_000_000L);
            }
        };
        try {
            open = false;
            Floor f = new Floor(busy, true);
            BlockPos inside = new BlockPos(spot(0).getX() - 12, FLOOR_Y, spot(0).getZ() - 12);
            f.finishQuick(fast);
            c.check("a trip inside the first room is found", f.trip(spot(0), inside) > 0);
            f.finishQuick(fast);
            c.check("the quick graph is warm and the full one never was",
                    f.is(f.quick, "warmDone") && !f.is(f.full, "warmedOnce"));

            f.door(true);
            Floor known = new Floor(fast, true);
            known.finishQuick(fast);
            // What a trip had to wait for: the quick graph finished by the busy helpers.
            long t0 = System.nanoTime();
            f.finishQuick(busy);
            double all = (System.nanoTime() - t0) / 1e6;
            c.check("the helpers were late", late.get() > 0 && all > 150, late.get() + " late job(s), " + all + " ms");

            // Twice unmeasured (the first ones compile), then the trip right after the door opened, near and far.
            double worst = 0;
            int off = 0;
            for (int i = 0; i < 7; i++) {
                f.door(false);
                f.finishQuick(fast);
                f.door(true);
                int to = i < 5 ? 1 : i - 3;   // no further: a 6-warp trip takes 14-18 ms of the 20 the look as-is has
                f.stepQuick(fast, () -> true);   // the background warm-up has heard of the door and gave way at once
                c.check("the quick graph has the door still to do", !f.is(f.quick, "warmDone"), "round " + i);
                t0 = System.nanoTime();
                int warps = f.trip(spot(0), spot(to));
                double ms = (System.nanoTime() - t0) / 1e6;
                c.note(String.format(java.util.Locale.ROOT, "RESULT trip to room %d right after the door: %d warp(s), %.1f ms", to, warps, ms));
                worst = i < 2 ? 0 : Math.max(worst, ms);
                off += warps < 1 || warps != known.trip(spot(0), spot(to)) ? 1 : 0;
            }
            c.check("a trip right after the door does not wait for the quick graph", worst < 100, worst + " ms of " + all + " ms");

            double cold = 0;
            for (int i = 0; i < 3; i++) {
                Floor fresh = new Floor(busy, true);
                t0 = System.nanoTime();
                int warps = fresh.trip(spot(0), spot(1));
                cold = Math.max(cold, (System.nanoTime() - t0) / 1e6);
                off += warps < 1 || warps != known.trip(spot(0), spot(1)) ? 1 : 0;
            }
            c.note(String.format(java.util.Locale.ROOT, "RESULT finishing the quick graph %.1f ms; a trip after the door %.1f ms, on an unknown floor"
                    + " %.1f ms at worst", all, worst, cold));
            c.check("a trip on a floor nothing is known of does not wait either", cold < 100, cold + " ms");
            c.check("every trip takes a finished quick graph's warps", off == 0, off + " of 10 differ");
        } finally {
            fast.shutdownNow();
            busy.shutdownNow();
        }
    }

    static void cacheWait(LogicCase c) throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(THREADS, r -> {
            Thread t = new Thread(r, "cachewait-worker");
            t.setDaemon(true);
            return t;
        });
        try {
            open = false;
            BlockPos inside = new BlockPos(spot(0).getX() - 12, FLOOR_Y, spot(0).getZ() - 12);
            double wait = 50;
            double worst = 0;
            for (int i = 0; i < 3; i++) {
                Floor f = new Floor(workers);
                f.seed = spot(0);
                f.finish();
                c.check("the first room is known", f.done() && f.trip(spot(0), inside) > 0, "round " + i);
                double[] cut = f.ahead(spot(15), inside, wait);
                worst = Math.max(worst, cut[1] - wait);
                c.check("the search was under way when the trip was asked for", cut[1] > wait, cut[1] + " ms");
                c.check("it found nothing and says it gave way", cut[0] == -1 && cut[2] == 1,
                        cut[0] + " warp(s), gave way " + cut[2]);
                if (i == 0) {
                    // Nobody waits: the whole budget is the search's, and its nothing is an answer.
                    double[] whole = f.ahead(spot(15), inside, -1);
                    c.note(String.format(java.util.Locale.ROOT, "RESULT with no trip waiting the search took %.1f ms", whole[1]));
                    c.check("with no trip waiting it uses its time", whole[1] > 300 && whole[0] == -1 && whole[2] == 0,
                            whole[1] + " ms, " + whole[0] + " warp(s), gave way " + whole[2]);
                    // The next search of the same floor is a trip he asked for: nothing may end that one.
                    int after = f.trip(spot(15), spot(12));
                    Floor fresh = new Floor(workers);
                    fresh.seed = spot(0);
                    fresh.finish();
                    int want = fresh.trip(spot(15), spot(12));
                    c.check("a trip after a search that gave way is planned in full", want > 1 && after == want,
                            after + " warp(s), a fresh floor " + want);
                }
            }
            c.note(String.format(java.util.Locale.ROOT, "RESULT the trip waited %.1f ms at worst for the search that was running", worst));
            c.check("the trip does not wait for the rest of the search", worst < 150, worst + " ms");
        } finally {
            workers.shutdownNow();
        }
    }

    static void tripQueue(LogicCase c) throws Exception {
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(20);
            long mark = LogTap.mark();
            AtomicInteger ran = new AtomicInteger();
            ask(ran, 5, 40, false);
            for (int i = 0; i < 200 && ran.get() < 5; i++) {
                ctx.waitTicks(1);
            }
            awaitLine(mark, l -> WAITED.matcher(l).find());
            double waited = -1;
            for (String l : LogTap.since(mark)) {
                Matcher m = WAITED.matcher(l);
                waited = m.find() ? Double.parseDouble(m.group(1)) : waited;
            }
            c.note("RESULT the trip waited " + waited + " ms behind five queued jobs of 200 ms");
            c.check("all five jobs ran", ran.get() == 5, ran.get() + "");
            c.check("the trip was searched behind a running job", waited > 5, waited + " ms");
            c.check("the trip did not wait for the queued jobs", waited >= 0 && waited < 450, waited + " ms");
            c.check("nothing is left waiting", !(Boolean) Mod.staticCall(EXEC, "tripSearchWaiting"));

            mark = LogTap.mark();
            ran.set(0);
            ask(ran, 2, 60, true);
            for (int i = 0; i < 100 && ran.get() < 2; i++) {
                ctx.waitTicks(1);
            }
            c.check("a canceled trip is dropped before its search",
                    awaitLine(mark, l -> l.contains("was dropped before its search began")));
            c.check("nothing is left waiting after a cancel", !(Boolean) Mod.staticCall(EXEC, "tripSearchWaiting"));
        }
    }

    static void tileAhead(LogicCase c) throws Exception {
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(20);
            double worst = 0;
            for (int i = 0; i < 3; i++) {
                long mark = LogTap.mark();
                long[] at = new long[2];
                ctx.runOnClient(mc -> {
                    Mod.setField(EXEC, "testLateSearch", true);
                    // Both are queued while the planner thread is inside this job. Queued before it took the job, both ran
                    // first and the trip waited for nothing, so no line said how long it had waited.
                    java.util.concurrent.CountDownLatch busy = new java.util.concurrent.CountDownLatch(1);
                    Mod.staticCall(EXEC, "onPlanner", (Runnable) () -> {
                        busy.countDown();
                        try {
                            Thread.sleep(100);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        at[1] = System.nanoTime();
                    });
                    awaitPlanner(busy);
                    BlockPos under = mc.player.blockPosition().below();
                    Mod.staticCall(EXEC, "planTileAhead", under.offset(20, 0, 0), 24, mc.player.position(),
                            Mod.staticCall("livemap.DungeonLayout", "capture"));
                    at[0] = System.nanoTime();
                    Mod.staticCall(EXEC, "etherPath", under.offset(0, 0, 40), (Runnable) () -> {
                    });
                });
                c.check("the trip was searched", awaitLine(mark, l -> WAITED.matcher(l).find()), "round " + i);
                double waited = -1;
                for (String l : LogTap.since(mark)) {
                    Matcher m = WAITED.matcher(l);
                    waited = m.find() ? Double.parseDouble(m.group(1)) : waited;
                }
                c.check("no search ahead failed", LogTap.since(mark).stream().noneMatch(l -> l.contains("the search ahead to")));
                double behind = waited - (at[1] - at[0]) / 1e6;
                c.note(String.format(java.util.Locale.ROOT, "RESULT the trip waited %.1f ms, %.1f ms of it for the tile searched ahead",
                        waited, behind));
                worst = Math.max(worst, behind);
                ctx.runOnClient(mc -> Mod.staticCall(EXEC, "cancel"));
                ctx.waitTicks(10);
            }
            c.check("the trip does not wait for the tile searched ahead", worst < 40, worst + " ms");
            c.check("nothing is left waiting", !(Boolean) Mod.staticCall(EXEC, "tripSearchWaiting"));
        } finally {
            ctx.runOnClient(mc -> Mod.setField(EXEC, "testLateSearch", false));
        }
    }

    /** The planner's line can reach the log after the last job has counted itself: up to 10 s of real time for it. */
    private static boolean awaitLine(long mark, java.util.function.Predicate<String> wanted) {
        for (long end = System.nanoTime() + 10_000_000_000L; ; ctx.waitTicks(1)) {
            if (LogTap.since(mark).stream().anyMatch(wanted)) {
                ctx.waitTicks(5);
                return true;
            }
            if (System.nanoTime() > end) {
                return false;
            }
        }
    }

    /**
     * {@code jobs} jobs of 200 ms on the planner thread, then, while it is in the first one, a trip to a block {@code away}
     * blocks off; {@code cancel} cancels it in the same client task. A trip asked before the thread took the first job is
     * searched at once: nothing to wait behind and too late to cancel.
     */
    private static void ask(AtomicInteger ran, int jobs, int away, boolean cancel) {
        ctx.runOnClient(mc -> {
            java.util.concurrent.CountDownLatch busy = new java.util.concurrent.CountDownLatch(1);
            for (int i = 0; i < jobs; i++) {
                Mod.staticCall(EXEC, "onPlanner", (Runnable) () -> {
                    busy.countDown();
                    try {
                        Thread.sleep(200);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    ran.incrementAndGet();
                });
            }
            awaitPlanner(busy);
            Mod.staticCall(EXEC, "etherPath", mc.player.blockPosition().offset(away, 0, 0), (Runnable) () -> {
            });
            if (cancel) {
                Mod.staticCall(EXEC, "cancel");
            }
        });
    }

    private static void awaitPlanner(java.util.concurrent.CountDownLatch busy) {
        try {
            if (!busy.await(10, java.util.concurrent.TimeUnit.SECONDS)) {
                throw new AssertionError("the planner thread never took the job");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static Object hop(Class<?> hopC, Vec3 v) throws ReflectiveOperationException {
        Constructor<?> k = hopC.getDeclaredConstructor(double.class, double.class, double.class, int.class, int.class,
                int.class, float.class, float.class);
        k.setAccessible(true);
        return k.newInstance(v.x, v.y, v.z, (int) Math.floor(v.x), (int) Math.floor(v.y), (int) Math.floor(v.z), 0f, 0f);
    }

    private static Object goal(Class<?> goalC, BlockPos p) throws ReflectiveOperationException {
        Object o = goalC.getDeclaredConstructor().newInstance();
        goalC.getField("x").setInt(o, p.getX());
        goalC.getField("y").setInt(o, p.getY());
        goalC.getField("z").setInt(o, p.getZ());
        return o;
    }

    private static Vec3 feet(BlockPos p) {
        return new Vec3(p.getX() + 0.5, p.getY() + 1.05, p.getZ() + 0.5);
    }

    /** The pillar nearest the middle of room {@code r}. */
    private static BlockPos spot(int r) {
        return new BlockPos(snap(-HALF + ROOM * (r % 4) + ROOM / 2), FLOOR_Y, snap(-HALF + ROOM * (r / 4) + ROOM / 2));
    }

    private static int snap(int v) {
        return Math.floorDiv(v + STEP / 2, STEP) * STEP;
    }

    private static int room(int x, int z) {
        return Math.min(3, (x + HALF) / ROOM) + 4 * Math.min(3, (z + HALF) / ROOM);
    }

    /** Walls at -45, 0 and 45: a 7-wide way along each row, one way between rows at alternating ends; the first is a door. */
    private static boolean wall(int x, int z) {
        if (Math.abs(x) > HALF || Math.abs(z) > HALF) {
            return false;
        }
        int r = room(x, z);
        if (Math.floorMod(x + HALF, ROOM) == 0 && Math.abs(x) < HALF) {
            return Math.abs(z - spot(r).getZ()) > 3 || x == -45 && z < -45 && !open;
        }
        if (Math.floorMod(z + HALF, ROOM) == 0 && Math.abs(z) < HALF) {
            int above = r / 4 - 1;
            return r % 4 != (above % 2 == 0 ? 3 : 0) || Math.abs(x - spot(r).getX()) > 3;
        }
        return false;
    }

    private static boolean pillar(int x, int y, int z) {
        return y == FLOOR_Y && Math.abs(x) <= HALF && Math.abs(z) <= HALF && Math.floorMod(x, STEP) == 0
                && Math.floorMod(z, STEP) == 0 && !wall(x, z);
    }

    private interface Answer {
        Object of(String method, Object[] args);
    }

    private static Object proxy(Class<?> type, Answer answer) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, a) -> switch (m.getName()) {
            case "hashCode" -> System.identityHashCode(p);
            case "equals" -> p == a[0];
            case "toString" -> type.getSimpleName();
            default -> answer.of(m.getName(), a);
        });
    }
}
