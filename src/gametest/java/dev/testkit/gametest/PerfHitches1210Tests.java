package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * perf-hitches-1210: the exact calls that froze a frame, timed.
 * <ul>
 *   <li>1210-logic-hitch-instaclear: a save of an evidence file the size of the owner's; the tick's share must be small
 *       and every observation must be on disk after.</li>
 *   <li>1210-logic-hitch-maplog: with the writer thread held, a map log write returns without touching the disk, and
 *       the line arrives once the writer is free.</li>
 *   <li>1210-sim-hitch-snapshot: AP3's world snapshot must read each block once, judged by the memory it allocates
 *       (the same under any load, unlike its time); SNAPHASH lines must match between jars.</li>
 *   <li>1210-sim-hitch-crypts: Secret Waypoints rebuilds in a room with crypts; later rebuilds must not rescan.</li>
 *   <li>1223-sim-hitch-trapwalk: starting a saved trap walk must not read the whole region (judged by the memory it
 *       allocates), and the world it is checked against must hold the boxes and floors a full snapshot holds.</li>
 *   <li>1212-logic-sessionrec-offthread: with the writer thread held, Session Recorder lines and their flush leave the
 *       file untouched; every line is there once the writer is free.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class PerfHitches1210Tests implements FabricClientGameTest {

    private static final String INSTA = "1210-logic-hitch-instaclear";
    private static final String MAPLOG = "1210-logic-hitch-maplog";
    private static final String SESSION = "1212-logic-sessionrec-offthread";
    private static final String SNAP = "1210-sim-hitch-snapshot";
    private static final String CRYPTS = "1210-sim-hitch-crypts";
    private static final String WALK = "1223-sim-hitch-trapwalk";
    private static final String TRACKER = "com.killer560.hub.autosecret.InstaClearTracker";
    private static final String FEATURE = "com.killer560.hub.secretwaypoints.SecretWaypointsFeature";
    private static final String CFG = "com.killer560.hub.secretwaypoints.SecretWaypointsConfig";
    private static final String ROOM = "Chambers";

    private interface Body {
        void run(ClientGameTestContext ctx) throws Exception;
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> failed = new ArrayList<>();
        one(ctx, INSTA, true, PerfHitches1210Tests::insta, failed);
        one(ctx, MAPLOG, false, PerfHitches1210Tests::maplog, failed);
        one(ctx, SESSION, false, PerfHitches1210Tests::sessionLog, failed);
        boolean snap = !Scenario.skip(SNAP) && !Scenario.legitSkip(SNAP);
        boolean crypts = !Scenario.skip(CRYPTS);
        boolean walk = !Scenario.skip(WALK) && !Scenario.legitSkip(WALK);
        if (snap || crypts || walk) {
            ctx.waitTicks(20);
            if (SimKit.copyDir(ModUnderTest.instanceConfig(Machine.roomsConfigDir(),
                    "killer560smod-rooms"), "killer560smod-rooms", ".json") < 20 || Scenario.ensureRoomDatabase(ctx) == 0) {
                Scenario.skipped(snap ? SNAP : crypts ? CRYPTS : WALK, "needs real room captures and room database");
            } else {
                try {
                    buildRoom(ctx);
                    if (snap) {
                        run(ctx, SNAP, PerfHitches1210Tests::snapshot, failed);
                    }
                    if (walk) {
                        run(ctx, WALK, PerfHitches1210Tests::trapWalk, failed);
                    }
                    if (crypts) {
                        run(ctx, CRYPTS, PerfHitches1210Tests::crypts, failed);
                    }
                } finally {
                    leave(ctx);
                }
            }
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join("\n", failed));
        }
    }

    private static void one(ClientGameTestContext ctx, String name, boolean cheatOnly, Body body, List<String> failed) {
        if (Scenario.skip(name) || cheatOnly && Scenario.legitSkip(name)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        run(ctx, name, body, failed);
    }

    private static void run(ClientGameTestContext ctx, String name, Body body, List<String> failed) {
        try {
            body.run(ctx);
            System.out.println("[" + name + "] PASS");
        } catch (Throwable t) {
            System.out.println("[" + name + "] FAIL - " + t);
            t.printStackTrace(System.out);
            failed.add("[" + name + "] " + t);
        }
    }

    private static void say(String name, String line) {
        System.out.println("[" + name + "] " + line);
    }

    // ---- insta clear ------------------------------------------------------------------------------------

    private static void insta(ClientGameTestContext ctx) throws Exception {
        Path file = Files.createTempDirectory("insta1210").resolve("insta-clear.json");
        StringBuilder json = new StringBuilder("{\"version\":2,\"rooms\":{");
        int total = 0;
        for (int r = 0; r < 135; r++) {
            json.append(r == 0 ? "" : ",").append("\"Room ").append(r).append("\":{");
            for (int k = 0; k < 36; k++) {
                json.append(k == 0 ? "" : ",").append("\"from=1,0;land=").append(k).append(",68,").append(r).append("\":[");
                for (int o = 0; o < 2; o++) {
                    json.append(o == 0 ? "" : ",").append("{\"t\":1796000000000,\"floor\":\"F7\",\"from\":\"Cages\",")
                            .append("\"fromState\":\"cleared\",\"before\":\"undiscovered\",\"method\":\"etherwarp\",")
                            .append("\"driver\":\"autoroutes\",\"travel\":41.3,\"skip\":0,\"stars\":4,\"kills\":0,")
                            .append("\"aliveAtFlip\":4,\"flipMs\":812,\"dwellMs\":2200,\"outcome\":\"INSTA\"}");
                    total++;
                }
                json.append(']');
            }
            json.append('}');
        }
        json.append("}}");
        Files.writeString(file, json.toString());
        Class<?> tracker = Class.forName(TRACKER);
        Method add = tracker.getMethod("testAdd", String.class, String.class, String.class, long.class);
        ctx.runOnClient(mc -> invoke(tracker, "testUseFile", new Class<?>[]{String.class}, file.toString()));
        try {
            ctx.runOnClient(mc -> invoke(tracker, "testSetMinSuccesses", new Class<?>[]{int.class}, 2));
            ctx.runOnClient(mc -> invoke(tracker, "testFlush", new Class<?>[]{}));
            say(INSTA, total + " observations, file " + Files.size(file) / 1024 + " KB");
            int adds = 12;
            double[] ms = new double[adds];
            for (int i = 0; i < adds; i++) {
                int n = i;
                ms[i] = ctx.computeOnClient(mc -> {
                    long t0 = System.nanoTime();
                    call(add, null, "Room " + n, "from=0,0;land=walk", "INSTA", 500L);
                    return (System.nanoTime() - t0) / 1e6;
                });
                ctx.waitTicks(2);
            }
            say(INSTA, "tick cost of one room close (add + save): " + stats(ms));
            ctx.runOnClient(mc -> invoke(tracker, "testReload", new Class<?>[]{}));
            int after = ctx.computeOnClient(mc -> (Integer) invoke(tracker, "testSize", new Class<?>[]{}));
            say(INSTA, "reloaded from disk: " + after + " of " + (total + adds));
            check(after == total + adds, "observations lost: " + after + " of " + (total + adds));
            check(median(ms) < 8.0, "a room close still costs " + median(ms) + " ms on the tick");
            coalesced(ctx, tracker, add, file, after);
        } finally {
            ctx.runOnClient(mc -> invoke(tracker, "testUseFile", new Class<?>[]{String.class}, (Object) null));
        }
    }

    /**
     * Closes behind a busy writer write the file ONCE, with all of them: a probe queued right after the first close's
     * write already finds the last close on disk. One write per close left the file seconds behind on a loaded PC
     * (flake-1210: "9728 of 9732").
     */
    private static void coalesced(ClientGameTestContext ctx, Class<?> tracker, Method add, Path file, int before)
            throws Exception {
        Class<?> writer = Class.forName("com.killer560.hub.shared.SharedWriter");
        CountDownLatch release = holdWriter(writer);
        long[] onDisk = new long[1];
        try {
            ctx.runOnClient(mc -> call(add, null, "Coalesce 0", "from=0,0;land=walk", "INSTA", 500L));
            invoke(writer, "submit", new Class<?>[]{Runnable.class}, (Runnable) () -> {
                try {
                    onDisk[0] = Files.readString(file).split("\"outcome\"", -1).length - 1;
                } catch (IOException e) {
                    onDisk[0] = -1;
                }
            });
            for (int i = 1; i < 6; i++) {
                int n = i;
                ctx.runOnClient(mc -> call(add, null, "Coalesce " + n, "from=0,0;land=walk", "INSTA", 500L));
            }
        } finally {
            release.countDown();
        }
        invoke(writer, "drain", new Class<?>[]{long.class}, 30000L);
        say(INSTA, "6 closes behind a held writer: " + onDisk[0] + " observations on disk after the first write, "
                + (before + 6) + " expected");
        check(onDisk[0] == before + 6, "the closes were written one by one: " + onDisk[0] + " of " + (before + 6));
    }

    // ---- map logger -------------------------------------------------------------------------------------

    private static void maplog(ClientGameTestContext ctx) throws Exception {
        Class<?> logger = Class.forName("com.killer560.hub.maplog.MapLogger");
        Method write = logger.getDeclaredMethod("write", String.class, int.class, int.class, BlockPos.class,
                int.class, String.class, String.class);
        write.setAccessible(true);
        Class<?> writer = Class.forName("com.killer560.hub.shared.SharedWriter");
        Path dir = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("killer560/dungeons/maplog");
        String mark = "Hitch1210-" + System.nanoTime();
        CountDownLatch release = holdWriter(writer);
        double[] ms = new double[50];
        boolean early;
        try {
            for (int i = 0; i < ms.length; i++) {
                int n = i;
                ms[i] = ctx.computeOnClient(mc -> {
                    long t0 = System.nanoTime();
                    call(write, null, mark, 0, 0, new BlockPos(n, 70, 0), 0, "minecraft:player_head", "seen");
                    return (System.nanoTime() - t0) / 1e6;
                });
            }
            early = linesWith(dir, mark) > 0;
        } finally {
            release.countDown();
        }
        invoke(writer, "drain", new Class<?>[]{long.class}, 5000L);
        long lines = linesWith(dir, mark);
        say(MAPLOG, "tick cost of one write: " + stats(ms) + "; on disk while the writer was held: " + early
                + "; after: " + lines + " of " + ms.length);
        check(lines == ms.length, "map log lines lost: " + lines + " of " + ms.length);
        check(!early, "the map log was written on the game thread");
    }

    /** Parks the shared writer thread until the latch is counted down (20 s at most). */
    private static CountDownLatch holdWriter(Class<?> writer) {
        CountDownLatch release = new CountDownLatch(1);
        invoke(writer, "submit", new Class<?>[]{Runnable.class}, (Runnable) () -> {
            try {
                release.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        return release;
    }

    private static void sessionLog(ClientGameTestContext ctx) throws Exception {
        Class<?> sink = Class.forName("com.killer560.hub.util.SessionRecorderSink");
        Class<?> writer = Class.forName("com.killer560.hub.shared.SharedWriter");
        Path file = Files.createTempDirectory("sessionrec1212").resolve("session.log");
        String mark = "Hitch1212-" + System.nanoTime();
        int count = 50;
        CountDownLatch release = holdWriter(writer);
        long early;
        double ms;
        try {
            ms = ctx.computeOnClient(mc -> {
                long t0 = System.nanoTime();
                invoke(sink, "open", new Class<?>[]{Path.class, String.class}, file, "test");
                for (int i = 0; i < count; i++) {
                    invoke(sink, "record", new Class<?>[]{String.class, String.class, String.class, Throwable.class},
                            "test", "INFO", "[T] " + mark + " " + i, null);
                }
                invoke(sink, "flush", new Class<?>[]{});
                return (System.nanoTime() - t0) / 1e6;
            });
            early = Files.size(file);
        } finally {
            release.countDown();
        }
        ctx.runOnClient(mc -> invoke(sink, "close", new Class<?>[]{String.class}, "test done"));
        invoke(writer, "drain", new Class<?>[]{long.class}, 5000L);
        List<String> lines = Files.readAllLines(file);
        long marked = lines.stream().filter(l -> l.contains(mark)).count();
        say(SESSION, String.format("tick cost of %d lines and a flush: %.2f ms; bytes on disk while the writer was held:"
                + " %d; after: %d of %d lines, last: %s", count, ms, early, marked, count, lines.get(lines.size() - 1)));
        check(marked == count, "session lines lost: " + marked + " of " + count);
        check(lines.get(lines.size() - 1).contains("recorder stop test done"), "no stop line at the end");
        check(early == 0, "the session file was written on the game thread");
    }

    private static long linesWith(Path dir, String mark) throws IOException {
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        long n = 0;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.toList()) {
                try (Stream<String> lines = Files.lines(f)) {
                    n += lines.filter(l -> l.contains(mark)).count();
                }
            }
        }
        return n;
    }

    // ---- sim room ---------------------------------------------------------------------------------------

    private static void buildRoom(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder",
                "buildSingleRoom", new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, ROOM})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> mc.player != null && mc.player.onGround(), 1800);
        ctx.waitTicks(60);
    }

    private static void leave(ClientGameTestContext ctx) {
        SimCryptWaypointTests.teardown(ctx);
    }

    /** Ap3RouteRunner.Snap.of from where he stands to three nodes round the room. */
    private static void snapshot(ClientGameTestContext ctx) throws Exception {
        Class<?> snapClass = Class.forName("com.killer560.hub.ap3.Ap3RouteRunner$Snap");
        Class<?> stateClass = Class.forName("com.killer560.hub.ap3.Ap3RouteMath$RouteState");
        Class<?> gateClass = Class.forName("com.killer560.hub.ap3.Ap3RoutePlanner$Gate");
        Method of = null;
        for (Method m : snapClass.getDeclaredMethods()) {
            if (m.getName().equals("of")) {
                of = m;
            }
        }
        check(of != null, "no Snap.of");
        of.setAccessible(true);
        Method snapOf = of;
        int[][] gates = {{12, 0, 0}, {-8, 3, 14}, {0, -4, -16}};
        List<String> heavy = new ArrayList<>();
        for (int g = 0; g < gates.length; g++) {
            int[] off = gates[g];
            double[] ms = new double[15];
            double[] mb = new double[ms.length];
            String hash = null;
            for (int i = 0; i < ms.length; i++) {
                Object[] out = ctx.computeOnClient(mc -> {
                    try {
                        Object start = make(stateClass);
                        Object gate = make(gateClass);
                        double x = Math.floor(mc.player.getX()) + 0.5, y = Math.floor(mc.player.getY()), z = Math.floor(mc.player.getZ()) + 0.5;
                        set(start, "x", x);
                        set(start, "y", y);
                        set(start, "z", z);
                        set(gate, "x", x + off[0]);
                        set(gate, "y", y + off[1]);
                        set(gate, "z", z + off[2]);
                        set(gate, "halfW", 0.5);
                        set(gate, "halfL", 0.5);
                        var threads = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
                        long a0 = threads.getCurrentThreadAllocatedBytes();
                        long t0 = System.nanoTime();
                        Object snap = snapOf.invoke(null, mc.level, mc.player, List.of(gate), start);
                        double took = (System.nanoTime() - t0) / 1e6;
                        double made = (threads.getCurrentThreadAllocatedBytes() - a0) / 1048576.0;
                        return new Object[]{took, fingerprint(snap), made};
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
                ms[i] = (Double) out[0];
                mb[i] = (Double) out[2];
                check(hash == null || hash.equals(out[1]), "snapshot differs between two reads of the same world");
                hash = (String) out[1];
                ctx.waitTicks(2);
            }
            say(SNAP, "gate " + g + " Snap.of: " + stats(ms));
            say(SNAP, "SNAPHASH gate " + g + " " + hash);
            say(SNAP, String.format(java.util.Locale.ROOT, "gate %d allocated: median %.2f MB", g, median(mb)));
            if (median(mb) > LIMIT_MB[g]) {
                heavy.add(String.format(java.util.Locale.ROOT, "gate %d %.2f MB (limit %.1f)", g, median(mb), LIMIT_MB[g]));
            }
        }
        check(heavy.isEmpty(), "the snapshot reads blocks more than once: " + String.join(", ", heavy));
    }

    // ---- trap walk --------------------------------------------------------------------------------------

    private static final String TRAP_WALK = "com.killer560.hub.ap3.Ap3TrapWalk";
    /** MB the start of a saved walk may allocate; one snapshot of the region alone takes 20 or more. */
    private static final double WALK_LIMIT_MB = 6;

    /** A saved walk of eight ticks with three crossings, as New Trap's way out of the pit has, begun where he stands. */
    private static void trapWalk(ClientGameTestContext ctx) throws Exception {
        Class<?> snapClass = Class.forName("com.killer560.hub.ap3.Ap3RouteRunner$Snap");
        Method snapOf = named(snapClass, "of");
        Method floorAt = named(snapClass, "floorAt");
        Method floorAtGate = Arrays.stream(snapClass.getDeclaredMethods()).filter(m -> m.getName().equals("floorAtGate"))
                .findFirst().orElse(null);
        if (floorAtGate != null) {
            floorAtGate.setAccessible(true);
        }
        ctx.waitTicks(20);
        int[] to = null;
        int same = 0;
        int ground = 0;
        for (int dx = -6; dx <= 6; dx += 3) {
            for (int dz = -6; dz <= 6; dz += 3) {
                int gx = dx, gz = dz;
                double[] floors = ctx.computeOnClient(mc -> {
                    try {
                        Object start = standing(mc);
                        Object gate = gate(mc, gx, gz);
                        Object snap = snapOf.invoke(null, mc.level, mc.player, List.of(gate), start);
                        double whole = (Double) floorAt.invoke(snap, field(gate, "x"), field(gate, "z"));
                        double alone = floorAtGate == null ? whole : (Double) floorAtGate.invoke(null, mc.level, gate, start);
                        return new double[]{whole, alone, field(gate, "y")};
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
                check(Double.compare(floors[0], floors[1]) == 0, "the floor at (" + gx + ", " + gz + ") reads " + floors[1]
                        + " alone and " + floors[0] + " in the whole snapshot");
                same++;
                if (!Double.isNaN(floors[0])) {
                    ground++;
                    if (to == null && (gx != 0 || gz != 0) && Math.abs(floors[0] - floors[2]) <= 0.5) {
                        to = new int[]{gx, gz};
                    }
                }
                ctx.waitTicks(1);
            }
        }
        say(WALK, same + " gates read alone as in the whole snapshot, " + ground + " of them on a floor");
        check(ground >= 5 && to != null, "no floor for the walk's second node near his spot (" + ground + " floors)");
        int[] at = to;
        double[] ms = new double[12];
        double[] mb = new double[ms.length];
        String diff = "";
        for (int i = 0; i < ms.length; i++) {
            boolean last = i == ms.length - 1;
            Object[] out = ctx.computeOnClient(mc -> {
                try {
                    return beginWalk(mc, at, last ? snapOf : null);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            check("WALKING".equals(out[0]), "the saved walk did not start: " + out[0]);
            ms[i] = (Double) out[1];
            mb[i] = (Double) out[2];
            diff += out[3];
            ctx.waitTicks(2);
        }
        say(WALK, "starting a saved walk: " + stats(ms));
        say(WALK, String.format(java.util.Locale.ROOT, "allocated: median %.2f MB (limit %.0f)", median(mb), WALK_LIMIT_MB));
        check(diff.isEmpty(), "the walk's world is not the snapshot's: " + diff);
        check(median(mb) <= WALK_LIMIT_MB, String.format(java.util.Locale.ROOT,
                "starting a saved walk reads the whole region: %.1f MB allocated, %.1f ms (limit %.0f MB)", median(mb), median(ms),
                WALK_LIMIT_MB));
    }

    /** {phase, ms, MB, difference}: begins the walk, compares its world with a snapshot when asked, and ends it. */
    private static Object[] beginWalk(Minecraft mc, int[] to, Method snapOf) throws Exception {
        Class<?> walk = Class.forName(TRAP_WALK);
        Class<?> step = Class.forName("com.killer560.hub.pathfinding.TrapWalk$SavedStep");
        Class<?> saved = Class.forName("com.killer560.hub.pathfinding.TrapWalk$SavedWalk");
        List<Object> steps = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            steps.add(step.getDeclaredConstructors()[0].newInstance(1, 0, false, mc.player.getYRot(), false, false));
        }
        double x = mc.player.getX(), y = mc.player.getY(), z = mc.player.getZ();
        Object plan = saved.getDeclaredConstructors()[0].newInstance(x, y, z, 0.0, mc.player.getDeltaMovement().y, 0.0, true, 0.0, steps);
        Object gate = gate(mc, to[0], to[1]);
        double[][] via = {{x + 8, y, z + 5, 0.5, 0.5}, {x + 14, y, z - 4, 0.5, 0.5}, {x + 5, y, z - 12, 0.5, 0.5}};
        Method begin = Arrays.stream(walk.getDeclaredMethods()).filter(m -> m.getName().equals("begin") && m.getParameterCount() == 11)
                .findFirst().orElseThrow();
        Vec3 target = new Vec3(field(gate, "x"), field(gate, "y"), field(gate, "z"));
        var threads = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long a0 = threads.getCurrentThreadAllocatedBytes();
        long t0 = System.nanoTime();
        begin.invoke(null, mc, mc.player, target, 0.5, 0.5, WALK, plan, null, null, false, via);
        double took = (System.nanoTime() - t0) / 1e6;
        double made = (threads.getCurrentThreadAllocatedBytes() - a0) / 1048576.0;
        String phase = String.valueOf(invoke(walk, "phase", new Class<?>[]{}));
        String diff = snapOf == null || !"WALKING".equals(phase) ? "" : compare(mc, named(walk, "world").invoke(null),
                method(snapOf.invoke(null, mc.level, mc.player, List.of(gate), standing(mc)), "shapes"));
        invoke(walk, "cancel", new Class<?>[]{String.class}, (Object) null);
        return new Object[]{phase, took, made, diff};
    }

    /** The first of 800 body-sized queries around him that the two worlds answer differently, or "". */
    private static String compare(Minecraft mc, Object walkWorld, Object snapWorld) throws Exception {
        java.util.Random rnd = new java.util.Random(1223);
        int boxes = 0;
        for (int i = 0; i < 800; i++) {
            double x = mc.player.getX() + rnd.nextDouble() * 24 - 12, y = mc.player.getY() + rnd.nextDouble() * 8 - 4;
            double z = mc.player.getZ() + rnd.nextDouble() * 24 - 12;
            double[] q = {x, y, z, x + 0.6 + rnd.nextDouble(), y + 1.8 + rnd.nextDouble(), z + 0.6 + rnd.nextDouble()};
            List<String> a = boxes(walkWorld, q);
            List<String> b = boxes(snapWorld, q);
            boxes += b.size();
            if (!a.equals(b)) {
                return "at " + Arrays.toString(q) + " the walk sees " + a + ", the snapshot " + b;
            }
        }
        say(WALK, "800 queries answered as the snapshot answers them, " + boxes + " boxes");
        return boxes > 500 ? "" : "only " + boxes + " boxes in 800 queries";
    }

    private static List<String> boxes(Object shapes, double[] q) throws Exception {
        List<Object> out = new ArrayList<>();
        named(shapes.getClass(), "collect").invoke(shapes, q[0], q[1], q[2], q[3], q[4], q[5], out);
        List<String> keys = new ArrayList<>();
        for (Object b : out) {
            keys.add(field(b, "minX") + " " + field(b, "minY") + " " + field(b, "minZ") + " " + field(b, "maxX") + " "
                    + field(b, "maxY") + " " + field(b, "maxZ"));
        }
        java.util.Collections.sort(keys);
        return keys;
    }

    private static Object standing(Minecraft mc) throws Exception {
        Object start = make(Class.forName("com.killer560.hub.ap3.Ap3RouteMath$RouteState"));
        set(start, "x", mc.player.getX());
        set(start, "y", mc.player.getY());
        set(start, "z", mc.player.getZ());
        return start;
    }

    private static Object gate(Minecraft mc, int dx, int dz) throws Exception {
        Object gate = make(Class.forName("com.killer560.hub.ap3.Ap3RoutePlanner$Gate"));
        set(gate, "x", Math.floor(mc.player.getX()) + dx + 0.5);
        set(gate, "y", mc.player.getY());
        set(gate, "z", Math.floor(mc.player.getZ()) + dz + 0.5);
        set(gate, "halfW", 0.5);
        set(gate, "halfL", 0.5);
        return gate;
    }

    private static Method named(Class<?> c, String name) {
        Method m = Arrays.stream(c.getDeclaredMethods()).filter(d -> d.getName().equals(name) && !d.isBridge())
                .findFirst().orElseThrow(() -> new AssertionError("no " + c.getSimpleName() + "." + name));
        m.setAccessible(true);
        return m;
    }

    private static double field(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.getDouble(o);
    }

    /** MB one snapshot may allocate, per gate; reading a block's shape again for every cell takes far more. */
    private static final double[] LIMIT_MB = {25, 36, 40};

    /** Surface grid, solid boxes and fluid boxes, in order. */
    private static String fingerprint(Object snap) throws Exception {
        double[] grid = (double[]) method(snap, "surfaceGrid");
        StringBuilder out = new StringBuilder("grid=" + Arrays.hashCode(grid));
        long floors = Arrays.stream(grid).skip(5).filter(d -> !Double.isNaN(d)).count();
        out.append(" floors=").append(floors);
        check(floors > 100, "the snapshot read only " + floors + " floor cells");
        for (String which : new String[]{"boxWorld", "hazardWorld"}) {
            List<?> boxes = (List<?>) method(method(snap, which), "boxes");
            int h = 1;
            for (Object b : boxes) {
                for (String f : new String[]{"minX", "minY", "minZ", "maxX", "maxY", "maxZ"}) {
                    Object v;
                    try {
                        Field field = b.getClass().getDeclaredField(f);
                        field.setAccessible(true);
                        v = field.get(b);
                    } catch (NoSuchFieldException e) {
                        v = method(b, f);
                    }
                    h = 31 * h + v.hashCode();
                }
            }
            out.append(' ').append(which).append('=').append(boxes.size()).append('/').append(h);
        }
        for (String f : new String[]{"headroom", "placed", "wall"}) {
            Field field = snap.getClass().getDeclaredField(f);
            field.setAccessible(true);
            Object v = field.get(snap);
            out.append(' ').append(f).append('=').append(v instanceof double[] d ? Arrays.hashCode(d) : Arrays.hashCode((boolean[]) v));
        }
        return out.toString();
    }

    private static void crypts(ClientGameTestContext ctx) throws Exception {
        Object cfg = ModUnderTest.config(CFG);
        Class<?> feature = Class.forName(FEATURE);
        boolean was = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(cfg, "isEnabled", new Class<?>[]{}, new Object[]{}));
        try {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(cfg, "setEnabled", true);
                ModUnderTest.set(cfg, "setShowCrypts", true);
                ModUnderTest.set(cfg, "setShowPrinces", true);
                ModUnderTest.set(cfg, "setHideCryptsAfterFive", false);
                ModUnderTest.set(cfg, "setHidePrincesAfterOne", false);
                ModUnderTest.staticCall(FEATURE, "invalidateCache");
            });
            ctx.waitTicks(60);
            Method refresh = feature.getDeclaredMethod("refreshCacheIfStale", boolean.class);
            refresh.setAccessible(true);
            Field cached = feature.getDeclaredField("CACHED");
            cached.setAccessible(true);
            int scansBefore = scans(ctx, feature);
            double[] ms = new double[20];
            for (int i = 0; i < ms.length; i++) {
                ms[i] = ctx.computeOnClient(mc -> {
                    ModUnderTest.staticCall(FEATURE, "invalidateCache");
                    long t0 = System.nanoTime();
                    call(refresh, null, true);
                    return (System.nanoTime() - t0) / 1e6;
                });
                ctx.waitTicks(2);
            }
            String kinds = shown(ctx, cached);
            say(CRYPTS, "waypoint rebuild in " + ROOM + ": " + stats(ms) + "; shows " + kinds);
            check(kinds.equals("5 crypts, 1 princes"), ROOM + " should show 5 crypts and 1 prince, shows " + kinds);
            Method scan = Class.forName("com.killer560.hub.secretwaypoints.CryptScanner")
                    .getMethod("scan", net.minecraft.world.level.Level.class, int[].class);
            double[] full = new double[20];
            for (int i = 0; i < full.length; i++) {
                full[i] = ctx.computeOnClient(mc -> {
                    int[] bounds = bounds();
                    long t0 = System.nanoTime();
                    call(scan, null, mc.level, bounds);
                    return (System.nanoTime() - t0) / 1e6;
                });
                ctx.waitTicks(1);
            }
            say(CRYPTS, "one full crypt scan of the room: " + stats(full));
            check(scansBefore >= 0, "this jar reads the whole room on every rebuild");
            // 20 rebuilds over about 3 s: the room is read again at most once (every 10 s).
            int reads = scans(ctx, feature) - scansBefore;
            say(CRYPTS, "whole-room reads during those 20 rebuilds: " + reads);
            check(reads <= 1, "the room was read " + reads + " times in 3 s");
            // Forget what was found: it must come back, read in per-tick pieces.
            ctx.runOnClient(mc -> {
                clear(feature, "CRYPTS");
                clear(feature, "CRYPT_SCANS");
                ModUnderTest.staticCall(FEATURE, "invalidateCache");
            });
            ctx.waitTicks(20);
            String again = shown(ctx, cached);
            say(CRYPTS, "after forgetting the finds: " + again);
            check(again.equals("5 crypts, 1 princes"), "the scan did not find the tombs again: " + again);
            // The smallest possible pieces give the same finds as one pass.
            Class<?> job = Class.forName("com.killer560.hub.secretwaypoints.CryptScanner$Job");
            var ctor = job.getDeclaredConstructor(net.minecraft.world.level.Level.class, int[].class);
            ctor.setAccessible(true);
            Method step = job.getDeclaredMethod("step", long.class);
            step.setAccessible(true);
            String compare = ctx.computeOnClient(mc -> {
                try {
                    int[] bounds = bounds();
                    Object j = ctor.newInstance(mc.level, bounds);
                    Object out = null;
                    int steps = 0;
                    double worst = 0;
                    while (out == null && steps < 10_000) {
                        long t0 = System.nanoTime();
                        out = step.invoke(j, 0L);
                        worst = Math.max(worst, (System.nanoTime() - t0) / 1e6);
                        steps++;
                    }
                    Object whole = scan.invoke(null, mc.level, bounds);
                    return (String.valueOf(out).equals(String.valueOf(whole)) ? "same" : "DIFFERENT") + " in " + steps
                            + " pieces, largest " + String.format(java.util.Locale.ROOT, "%.2f ms", worst);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            say(CRYPTS, "piecewise scan: " + compare);
            check(compare.startsWith("same"), "piecewise scan differs: " + compare);
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(cfg, "setShowCrypts", false);
                ModUnderTest.set(cfg, "setShowPrinces", false);
                ModUnderTest.set(cfg, "setHideCryptsAfterFive", true);
                ModUnderTest.set(cfg, "setHidePrincesAfterOne", true);
                ModUnderTest.set(cfg, "setEnabled", was);
            });
        }
    }

    private static int[] bounds() {
        String model = "com.killer560.hub.dungeon.DungeonModel";
        return (int[]) ModUnderTest.staticCall(model, "roomWorldBounds", new Class<?>[]{int.class},
                new Object[]{ModUnderTest.staticCall(model, "currentRoomIndex")});
    }

    private static String shown(ClientGameTestContext ctx, Field cached) {
        return ctx.computeOnClient(mc -> {
            try {
                int crypts = 0, princes = 0;
                for (Object w : (List<?>) cached.get(null)) {
                    String k = String.valueOf(method(w, "kind"));
                    crypts += k.equals("CRYPT") ? 1 : 0;
                    princes += k.equals("PRINCE") ? 1 : 0;
                }
                return crypts + " crypts, " + princes + " princes";
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** Whole-room crypt reads so far, or -1 on a jar without the counter. */
    private static int scans(ClientGameTestContext ctx, Class<?> feature) {
        return ctx.computeOnClient(mc -> {
            try {
                Field f = feature.getDeclaredField("cryptScans");
                f.setAccessible(true);
                return f.getInt(null);
            } catch (NoSuchFieldException e) {
                return -1;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void clear(Class<?> feature, String map) {
        try {
            Field f = feature.getDeclaredField(map);
            f.setAccessible(true);
            ((java.util.Map<?, ?>) f.get(null)).clear();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    // ---- small helpers ----------------------------------------------------------------------------------

    private static Object invoke(Class<?> c, String name, Class<?>[] types, Object... args) {
        try {
            return c.getMethod(name, types).invoke(null, args);
        } catch (Exception e) {
            throw new RuntimeException(name, e);
        }
    }

    private static Object call(Method m, Object target, Object... args) {
        try {
            return m.invoke(target, args);
        } catch (Exception e) {
            throw new RuntimeException(m.getName(), e);
        }
    }

    private static Object method(Object target, String name) throws Exception {
        Method m = target.getClass().getDeclaredMethod(name);
        m.setAccessible(true);
        return m.invoke(target);
    }

    private static Object make(Class<?> c) throws Exception {
        var ctor = c.getDeclaredConstructor();
        ctor.setAccessible(true);
        return ctor.newInstance();
    }

    private static void set(Object o, String field, double v) throws Exception {
        Field f = o.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.setDouble(o, v);
    }

    private static double median(double[] ms) {
        double[] s = ms.clone();
        Arrays.sort(s);
        return s[s.length / 2];
    }

    private static String stats(double[] ms) {
        double[] s = ms.clone();
        Arrays.sort(s);
        return String.format(java.util.Locale.ROOT, "first %.2f ms, median %.2f ms, max %.2f ms over %d",
                ms[0], s[s.length / 2], s[s.length - 1], s.length);
    }

    private static void check(boolean ok, String why) {
        if (!ok) {
            throw new AssertionError(why);
        }
    }
}
