package dev.testkit.server.hx.dungeon;

/**
 * {@code dungeon.oneLook}: Hypixel main's rule for several right clicks (uses) in one client tick. The look of the
 * tick's first use is the only one that runs: every use at that look runs, a use at another look with no move or tick
 * end between them does nothing and gets no answer of its own (a later use's ack covers it). Alpha runs them all, as the
 * test server does with this off. Set and read on the server thread only.
 */
public final class HxOneLook {

    private static boolean on;
    private static boolean used;
    private static float yaw;
    private static float pitch;
    private static int dropped;
    /** {@code dungeon.grimPass}: GrimAC flags but cancels and sets back nothing (read by its mixin on the netty thread). */
    public static volatile boolean grimPass;

    private HxOneLook() {
    }

    /** Turns the rule on or off and starts the count again; returns the uses dropped until now. */
    static int set(boolean to) {
        int was = dropped;
        on = to;
        used = false;
        dropped = 0;
        return was;
    }

    static int dropped() {
        return dropped;
    }

    /** A use at this look came: true when Hypixel main would not run it. */
    public static boolean drops(float useYaw, float usePitch) {
        if (!on) {
            return false;
        }
        if (!used) {
            used = true;
            yaw = useYaw;
            pitch = usePitch;
            return false;
        }
        if (useYaw == yaw && usePitch == pitch) {
            return false;
        }
        dropped++;
        return true;
    }

    /** A move or the client's tick end came: the next use's look is a first one again. */
    public static void next() {
        used = false;
    }
}
