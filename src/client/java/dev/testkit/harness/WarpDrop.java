package dev.testkit.harness;

import net.minecraft.server.level.ServerPlayer;

/**
 * 1121-sim-acgaps2-warp-lost, 1223-sim-map-refused: the sim server refuses sneaking uses (etherwarps) as Hypixel does now and
 * then: acked, no teleport. Counts every sneaking use it sees while armed; {@link #count} of them from the {@link #dropAt}-th
 * (1-based) on are refused. Read and written from the server thread through {@code MixinServerGamePacketListenerUse}.
 */
public final class WarpDrop {

    /** 1-based index of the sneaking use to drop; 0 = count only; -1 = off. */
    public static volatile int dropAt = -1;
    public static volatile int count = 1;
    public static volatile int seen;
    public static volatile int dropped;
    /** The refused use gets no ack either: what Hypixel does with a use it takes in the tick of a block click it handled late. */
    public static volatile boolean unanswered;

    /** 1229-stale-refire: the server takes the sneaking use at this 1-based index {@link #lateTicks} connection ticks late,
     *  and every use behind it in its order; -1 = off. */
    public static volatile int lateAt = -1;
    public static volatile int lateTicks;
    private static final java.util.ArrayDeque<Runnable> late = new java.util.ArrayDeque<>();
    private static int lateLeft;
    private static boolean replaying;

    /** 1230-sim-icefill-drop: the plain (not sneaking) use at this 1-based index is refused (acked, no teleport); -1 = off. */
    public static volatile int plainDropAt = -1;
    /** 1230-sim-icefill-jitter: of the plain uses, this share arrives one server tick late and a fifth of it two, every use
     *  behind a late one in its order (so two can run in one server tick); null = off. */
    public static volatile java.util.Random jitter;
    public static volatile double jitterShare;
    public static volatile int plainSeen;

    private WarpDrop() {
    }

    public static boolean plainArmed() {
        return plainDropAt >= 0 || jitter != null;
    }

    public static void armPlain(int dropAt, java.util.Random random, double share) {
        plainSeen = 0;
        dropped = 0;
        late.clear();
        jitterShare = share;
        jitter = random;
        plainDropAt = dropAt;
    }

    /** Server thread, after {@link #drop}: true when {@code use} is kept to run later. */
    public static boolean hold(Runnable use) {
        if (replaying) {
            return false;
        }
        java.util.Random r = jitter;
        if (late.isEmpty() && r != null) {
            double roll = r.nextDouble();
            if (roll >= jitterShare) {
                return false;
            }
            // Released by the connection's tick, which comes after that server tick's packets: 2 = the next tick's.
            lateLeft = roll < jitterShare / 5 ? 3 : 2;
            late.add(use);
            return true;
        }
        if (late.isEmpty() && (lateAt < 0 || seen != lateAt)) {
            return false;
        }
        if (late.isEmpty()) {
            lateLeft = lateTicks;
            lateAt = -1;
        }
        late.add(use);
        return true;
    }

    /** Server thread, every tick of the player's connection. */
    public static void tickLate() {
        if (late.isEmpty() || --lateLeft > 0) {
            return;
        }
        replaying = true;
        while (!late.isEmpty()) {
            late.poll().run();
        }
        replaying = false;
    }

    public static void arm(int at) {
        seen = 0;
        dropped = 0;
        lateAt = -1;
        late.clear();
        count = 1;
        unanswered = false;
        dropAt = at;
    }

    /** 1205-sim-mw-oneuse-*: Hypixel main's rule (his 12-05 wire): of a client tick's sneaking uses only those at its first
     *  look are run; one at another look, with no move between them, gets no teleport and no answer. */
    public static volatile boolean oneLook;
    private static boolean usedThisTick;
    private static float yaw;
    private static float pitch;

    /** The client's tick end or a move reached the server: the next use's look is a first one again. */
    public static void nextLook() {
        usedThisTick = false;
    }

    public static boolean drop(ServerPlayer sp, float useYaw, float usePitch) {
        if (!replaying && sp != null && !sp.isShiftKeyDown() && plainDropAt > 0 && ++plainSeen == plainDropAt) {
            dropped++;
            return true;
        }
        if (replaying || sp == null || !sp.isShiftKeyDown()) {
            return false;
        }
        if (oneLook) {
            seen++;
            if (usedThisTick && (useYaw != yaw || usePitch != pitch)) {
                dropped++;
                return true;
            }
            usedThisTick = true;
            yaw = useYaw;
            pitch = usePitch;
            return false;
        }
        if (dropAt < 0) {
            return false;
        }
        if (++seen >= dropAt && dropAt > 0 && seen < dropAt + count) {
            dropped++;
            return true;
        }
        return false;
    }
}
