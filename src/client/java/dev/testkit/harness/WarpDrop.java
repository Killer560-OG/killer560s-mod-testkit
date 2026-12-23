package dev.testkit.harness;

import net.minecraft.server.level.ServerPlayer;

/**
 * 1121-sim-acgaps2-warp-lost: the sim server drops ONE sneaking use (an etherwarp) as Hypixel does now and then (his
 * acslow-1121 log, door 81: use seq 15 never answered). Counts every sneaking use it sees while armed; the {@link #dropAt}-th
 * (1-based) is thrown away unanswered. Read and written from the server thread through {@code MixinServerGamePacketListenerUse}.
 */
public final class WarpDrop {

    /** 1-based index of the sneaking use to drop; 0 = count only; -1 = off. */
    public static volatile int dropAt = -1;
    public static volatile int seen;
    public static volatile int dropped;

    private WarpDrop() {
    }

    public static void arm(int at) {
        seen = 0;
        dropped = 0;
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
        if (++seen == dropAt) {
            dropped++;
            return true;
        }
        return false;
    }
}
