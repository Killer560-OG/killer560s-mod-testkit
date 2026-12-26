package dev.testkit.harness;

import java.util.ArrayList;
import java.util.List;

/**
 * Hypixel main's packet limiter as far as it is known: the most {@code client_tick_end} and the most packets of any kind it
 * ever took in one window without a kick (148 of his recorded connections, 2026-11-16 to 12-25). Its one recorded "Sending
 * packets too fast!" came at 349 tick ends in 15 s and 649 in 30 s. The real limit is somewhere between, so a run over
 * these numbers is not proven kicked, only no longer proven safe.
 */
public final class PacketPace {
    private static final int[][] SAFE = { // seconds, tick ends, all packets
            {10, 221, 1231}, {15, 321, 1810}, {30, 621, 3414}};

    private PacketPace() {
    }

    /** The fullest window of each length, as "10 s: 205 tick ends (221), 430 packets (1231)". */
    public static String worst(List<WireCapture.Sent> wire) {
        List<String> out = new ArrayList<>();
        for (int[] s : SAFE) {
            out.add(s[0] + " s: " + most(wire, s[0], true) + " tick ends (" + s[1] + "), " + most(wire, s[0], false)
                    + " packets (" + s[2] + ")");
        }
        return String.join("; ", out);
    }

    /** The windows over the safe line; empty when the run stays under it. */
    public static List<String> over(List<WireCapture.Sent> wire) {
        List<String> out = new ArrayList<>();
        for (int[] s : SAFE) {
            int ends = most(wire, s[0], true);
            int all = most(wire, s[0], false);
            if (ends > s[1]) {
                out.add(ends + " tick ends in " + s[0] + " s, " + s[1] + " is the most known safe");
            }
            if (all > s[2]) {
                out.add(all + " packets in " + s[0] + " s, " + s[2] + " is the most known safe");
            }
        }
        return out;
    }

    private static int most(List<WireCapture.Sent> wire, int seconds, boolean tickEnds) {
        long[] at = wire.stream().filter(p -> !tickEnds || p.type().equals("minecraft:client_tick_end"))
                .mapToLong(WireCapture.Sent::nanos).toArray();
        int most = 0;
        for (int from = 0, to = 0; to < at.length; to++) {
            while (at[to] - at[from] > seconds * 1_000_000_000L) {
                from++;
            }
            most = Math.max(most, to - from + 1);
        }
        return most;
    }
}
