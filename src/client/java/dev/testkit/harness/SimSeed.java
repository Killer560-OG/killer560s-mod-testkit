package dev.testkit.harness;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The seed of every sim floor a run plans, printed as {@code [simfloor] ...} and taken back, so a rerun of a red case gets
 * the same floor. {@code TESTKIT_SIMSEED} (or {@code -Dtestkit.simseed}): {@code case=seed+seed,case2=seed} ({@code *} = any
 * case), {@code off} = the mod rolls as it likes. A case not named rolls a new seed for each floor. A test that seeds
 * SimFloorGen's RNG itself is left alone until the next case. Each seeded floor is planned with the recency memory empty:
 * otherwise it would depend on the floors planned before it. km-scripts/simseed.py reads the lines.
 *
 * <p>The mod lays floors out like Hypixel's since SimRealFloor. A test that seeds the RNG itself keeps the layout its seeds were
 * picked on, and {@code TESTKIT_SIMLAYOUT=old} (or {@code -Dtestkit.simlayout=old}) keeps it for every floor: for seeds recorded
 * on a jar without SimRealFloor, and to compare such a jar with a newer one floor by floor.
 */
public final class SimSeed {
    private static final String SPEC = System.getProperty("testkit.simseed", System.getenv().getOrDefault("TESTKIT_SIMSEED", ""));
    public static final boolean OFF = "off".equals(SPEC);
    private static final boolean OLD_LAYOUT = "old".equals(System.getProperty("testkit.simlayout",
            System.getenv().getOrDefault("TESTKIT_SIMLAYOUT", "")));
    private static final Map<String, long[]> REPLAY = parse(SPEC);
    private static String current = "";
    private static int gen;
    private static Long last;
    private static boolean pinned;

    private SimSeed() {
    }

    /** SimFloorGen's RNG, so that a test's own seed is seen. */
    public static final class Tracked extends java.util.Random {
        private static final long serialVersionUID = 1L;
        private final boolean ready;

        public Tracked() {
            ready = true;
        }

        @Override
        public synchronized void setSeed(long seed) {
            super.setSeed(seed);
            if (ready) {   // the constructor seeds too
                pinnedByTest();
            }
        }

        synchronized void reseed(long seed) {
            super.setSeed(seed);
        }
    }

    public static synchronized void caseStarted(String name) {
        current = name;
        gen = 0;
        pinned = false;
        if (!OFF && last != null) {
            System.out.println("[simfloor] case=" + name + " on=" + last);
        }
    }

    private static synchronized void pinnedByTest() {
        pinned = true;
        last = null;
    }

    /** Another replay, for a test of this class. */
    public static synchronized void replay(String spec) {
        REPLAY.clear();
        REPLAY.putAll(parse(spec));
        gen = 0;
    }

    public static synchronized Long last() {
        return last;
    }

    /** HEAD of SimFloorGen.planWith. */
    public static synchronized void beforePlan(java.util.Random rng) {
        try {
            Class.forName("com.killer560.hub.roomsim.SimFloorGen").getField("oldLayoutForTest").setBoolean(null, OLD_LAYOUT || pinned);
        } catch (ReflectiveOperationException e) {
            // a jar with the one layout
        }
        if (OFF || pinned || !(rng instanceof Tracked tracked)) {
            return;
        }
        long[] held = REPLAY.getOrDefault(current, REPLAY.get("*"));
        long seed = held != null && gen < held.length ? held[gen] : ThreadLocalRandom.current().nextLong();
        try {
            // Loaded first: planWith loads the saved memory itself on the session's first floor.
            call("com.killer560.hub.roomsim.SimRecencyStore", "ensureLoaded");
            ((Map<?, ?>) field("com.killer560.hub.roomsim.SimFloorLayout", "RECENT")).clear();
            ((java.util.Random) field("com.killer560.hub.roomsim.SimMimic", "RNG")).setSeed(seed ^ 0x6D696D6963L);
        } catch (ReflectiveOperationException e) {
            System.out.println("[simfloor] not seeded: " + e);
            return;
        }
        tracked.reseed(seed);
        gen++;
        last = seed;
    }

    /** RETURN of planWith: the map code's hash says whether two jars laid out the same floor. */
    public static synchronized void planned(Object planned) {
        if (OFF || pinned || last == null || planned == null) {
            return;
        }
        try {
            String code = String.valueOf(planned.getClass().getMethod("code").invoke(planned));
            System.out.println("[simfloor] case=" + current + " gen=" + gen + " seed=" + last + " code="
                    + Integer.toHexString(code.hashCode()));
        } catch (ReflectiveOperationException e) {
            System.out.println("[simfloor] no map code: " + e);
        }
    }

    private static Long pair;

    /**
     * {@code -PfullclearSeed=N}: what the sim rolls on a built floor (mimic chest, Teleport Maze, Boulder, blazes, key spot, Oruo's pillar) comes
     * from {@code code} and N, so two jars compared run by run play the same floor; another N rolls it all anew. Learned times start over too ({@link #forgetLearned}). Call it before the build.
     */
    public static synchronized void pair(String code) {
        long n = Long.getLong("testkit.fullclearSeed", 0);
        pair = n == 0 ? null : code.hashCode() * 31L + n;
        if (pair == null) {
            return;
        }
        try {
            ((java.util.Random) field("com.killer560.hub.roomsim.SimMimic", "RNG")).setSeed(pair);
            ((java.util.Random) field("com.killer560.hub.roomsim.puzzles.SimBlazePuzzle", "RNG")).setSeed(pair);
            Class.forName("com.killer560.hub.roomsim.SimSecrets").getMethod("setKeySpotForTest", int.class).invoke(null, (int) (n & 1));
            Class.forName("com.killer560.hub.roomsim.puzzles.SimQuizPuzzle").getField("testSlot").setInt(null, Math.floorMod(pair, 3));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("fullclearSeed: the sim's rolls could not be held", e);
        }
        forgetLearned();
        System.out.println("[simfloor] pair seed=" + pair);
    }

    private static byte[] instaStart;

    /**
     * What the planner learned from the floors before (clear, puzzle and route times, insta entries) goes back to what this client started with:
     * two runs of one jar gave a floor other prices, and so another first pick, only for how long the floors before it had happened to take.
     */
    public static synchronized void forgetLearned() {
        String as = "com.killer560.hub.autosecret.";
        String ar = "com.killer560.hub.autoroutes.";
        try {
            for (String[] store : new String[][] {{as + "AutopilotEstimates", "FACTORS"}, {as + "ClearEta", "STORE"}, {ar + "RouteTimes", "STORE"},
                    {ar + "RouteTimes", "RUNS"}, {ar + "SecretCoverage", "LEARNED"}, {ar + "MissedSecrets", "STORE"},
                    {"com.killer560.hub.autoclear.RoomCosts", "STORE"}}) {
                Object samples = field(store[0], store[1]);
                samples.getClass().getMethod("clearForTest").invoke(samples);
            }
            ((Map<?, ?>) field(ar + "SecretCoverage", "CACHE")).clear();
            Class<?> autopilot = Class.forName(as + "Autopilot");
            var mean = autopilot.getDeclaredField("clearSeconds");
            mean.setAccessible(true);
            mean.setDouble(null, (Double) field(as + "AutopilotEstimates", "CLEAR_SECONDS_START"));
            var count = autopilot.getDeclaredField("clearsLearned");
            count.setAccessible(true);
            count.setInt(null, 0);
            String insta = as + "InstaClearTracker";
            call(insta, "testFlush");
            var path = Class.forName(insta).getDeclaredMethod("path");
            path.setAccessible(true);
            Path file = (Path) path.invoke(null);
            if (instaStart == null) {
                instaStart = Files.exists(file) ? Files.readAllBytes(file) : new byte[0];
            } else if (instaStart.length == 0) {
                call(insta, "testClearAll");
            } else {
                Files.write(file, instaStart);
                call(insta, "testReload");
            }
        } catch (ReflectiveOperationException | IOException e) {
            throw new IllegalStateException("fullclearSeed: what the floors before taught could not be forgotten", e);
        }
        System.out.println("[simfloor] learned times forgotten");
    }

    /** The held rolls of a puzzle, or {@code own} when none are held. */
    public static synchronized java.util.Random pairOr(java.util.Random own) {
        return pair == null ? own : new java.util.Random(pair);
    }

    private static Object field(String type, String name) throws ReflectiveOperationException {
        var f = Class.forName(type).getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private static void call(String type, String name) throws ReflectiveOperationException {
        Class.forName(type).getMethod(name).invoke(null);
    }

    private static Map<String, long[]> parse(String spec) {
        Map<String, long[]> out = new HashMap<>();
        for (String entry : spec.split(",")) {
            int eq = entry.indexOf('=');
            if (eq > 0) {
                out.put(entry.substring(0, eq).trim(),
                        java.util.Arrays.stream(entry.substring(eq + 1).split("\\+")).mapToLong(s -> Long.parseLong(s.trim())).toArray());
            }
        }
        return out;
    }
}
