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

    private WarpDrop() {
    }

    public static void arm(int at) {
        seen = 0;
        dropped = 0;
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
        if (sp == null || !sp.isShiftKeyDown()) {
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
