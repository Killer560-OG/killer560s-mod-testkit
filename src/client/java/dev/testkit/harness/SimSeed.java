package dev.testkit.harness;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The seed of every sim floor a run plans, printed as {@code [simfloor] ...} and taken back, so a rerun of a red case gets
 * the same floor. {@code TESTKIT_SIMSEED} (or {@code -Dtestkit.simseed}): {@code case=seed+seed,case2=seed} ({@code *} = any
 * case), {@code off} = the mod rolls as it likes. A case not named rolls a new seed for each floor. A test that seeds
 * SimFloorGen's RNG itself is left alone until the next case. Each seeded floor is planned with the recency memory empty:
 * otherwise it would depend on the floors planned before it. km-scripts/simseed.py reads the lines.
 */
public final class SimSeed {
    private static final String SPEC = System.getProperty("testkit.simseed", System.getenv().getOrDefault("TESTKIT_SIMSEED", ""));
    public static final boolean OFF = "off".equals(SPEC);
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
