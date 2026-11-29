package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Mod branch map-names-1128 (killer560, 2026-11-28 8:50 PM, screenshot 8:18:32 PM with "Starting in: 0:03": "the map is
 * still not showing names in the right spots"). Before the start the world scan had Skull's first tile of two,
 * Deathmite's first two of three and the top row of Atlas's square; Map Inference already painted each of them whole
 * from its database shape, and the names sat on the scanned tiles alone.
 * 1128-logic-map-names-inferred replays that floor from his log (the "Map cells:" and "[MapInference]" lines of
 * 20:18:30): the inference is the one his game logged, every name is centered on the whole painted room, exactly where
 * it is once the scan has every tile, and no name box touches another room's tile (the Entrance, where his head was,
 * included).
 */
final class MapLabel1128Cases {

    private static final String LMF = "livemap.LiveMapFeature";
    private static final String MI = "livemap.MapInference";

    private MapLabel1128Cases() {
    }

    /** Name|shape|TYPE per room letter, as {@code LiveMapFeature.testLoadFloor} takes them. */
    private static final String[] ROOMS = {
        "Hallway|1x4|NORMAL", "Banners|1x1|NORMAL", "Entrance|1x1|ENTRANCE", "Black Flag|1x1|NORMAL", "Spider|L|NORMAL",
        "Leaves|1x1|NORMAL", "Slime|1x3|NORMAL", "Layers|L|NORMAL", "Mushroom|1x1|NORMAL", "Skull|1x2|NORMAL",
        "Fairy|1x1|FAIRY", "Steps|1x1|NORMAL", "Atlas|2x2|NORMAL", "Deathmite|1x3|NORMAL",
    };

    /** Each room's tiles (gx, gz pairs) at 20:18:30, then the tiles the scan added by 20:18:41. */
    private static final int[][] SEEN = {
        {0, 0, 2, 0, 4, 0, 6, 0}, {8, 0}, {0, 2}, {2, 2}, {4, 2, 6, 2, 4, 4}, {8, 2}, {0, 4, 0, 6, 0, 8},
        {2, 4, 2, 6, 4, 6}, {6, 4}, {8, 4}, {6, 6}, {8, 6}, {2, 8, 4, 8}, {6, 8, 8, 8},
    };
    private static final int[][] LATER = {
        {}, {}, {}, {}, {}, {}, {}, {}, {}, {10, 4}, {}, {}, {2, 10, 4, 10}, {10, 8},
    };
    /** The doors his log had by then (gx, gz pairs). */
    private static final int[] DOORS = {1, 2, 2, 1, 2, 3, 3, 2, 6, 5, 7, 0, 7, 6, 6, 7, 8, 1, 8, 3, 8, 9};
    /** The label box {centerX, centerZ, width, height} in map units (a tile is 16, a gap 4) each name must have. */
    private static final float[][] WANT = {
        {38, 8, 76, 16}, {88, 8, 16, 16}, null, {28, 28, 16, 16}, {58, 28, 36, 16}, {88, 28, 16, 16}, {8, 68, 16, 56},
        {38, 68, 36, 16}, {68, 48, 16, 16}, {98, 48, 36, 16}, null, {88, 68, 16, 16}, {38, 98, 36, 36}, {88, 88, 56, 16},
    };

    private static String[] floor(boolean later) {
        char[][] rows = new char[11][11];
        for (char[] row : rows) {
            Arrays.fill(row, '.');
        }
        for (int room = 0; room < SEEN.length; room++) {
            List<int[]> tiles = tiles(room, later);
            for (int[] t : tiles) {
                rows[t[1]][t[0]] = (char) ('a' + room);
            }
            // The joins between two tiles of the room side by side, and a square's center, as the world scan finds them.
            for (int[] a : tiles) {
                for (int[] b : tiles) {
                    if (Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) == 2 && (a[0] == b[0] || a[1] == b[1])) {
                        rows[(a[1] + b[1]) / 2][(a[0] + b[0]) / 2] = '=';
                    }
                }
            }
        }
        if (later) {
            rows[9][3] = '='; // Atlas's center
        } else {
            // Atlas's joins down from its top row were scanned before its lower tiles ("Atlas tiles=2 cells=6").
            rows[9][2] = '=';
            rows[9][3] = '=';
            rows[9][4] = '=';
        }
        for (int i = 0; i < DOORS.length; i += 2) {
            rows[DOORS[i + 1]][DOORS[i]] = 'D';
        }
        String[] text = new String[11];
        for (int i = 0; i < 11; i++) {
            text[i] = new String(rows[i]);
        }
        return text;
    }

    private static List<int[]> tiles(int room, boolean later) {
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i < SEEN[room].length; i += 2) {
            out.add(new int[]{SEEN[room][i], SEEN[room][i + 1]});
        }
        for (int i = 0; later && i < LATER[room].length; i += 2) {
            out.add(new int[]{LATER[room][i], LATER[room][i + 1]});
        }
        return out;
    }

    private static String name(int room) {
        return ROOMS[room].substring(0, ROOMS[room].indexOf('|'));
    }

    /** Whether the box and the tile at grid (gx, gz) share any area. */
    private static boolean overlaps(float[] box, int gx, int gz) {
        float x0 = gx / 2 * 20f;
        float z0 = gz / 2 * 20f;
        return box[0] - box[2] / 2 < x0 + 16 && box[0] + box[2] / 2 > x0 && box[1] - box[3] / 2 < z0 + 16
                && box[1] + box[3] / 2 > z0;
    }

    static void inferred(LogicCase c) {
        Object before = null;
        try {
            before = Mod.staticCall("livemap.MapPainter", "beginFullScan"); // his Funny Map: every scanned tile drawn
            Mod.staticCall(LMF, "testLoadFloor", floor(false), ROOMS);
            // The feature acted: the floor is the one his game had, with the same three rooms completed.
            c.eq("the inference his log has at 20:18:30",
                    "Skull@9,4 Skull@10,4 Deathmite@9,8 Deathmite@10,8 Atlas@2,9 Atlas@3,9 Atlas@4,9 Atlas@2,10 Atlas@3,10"
                            + " Atlas@4,10", Mod.staticCall(MI, "testCurrent", "F7"));
            float[][] early = new float[ROOMS.length][];
            for (int room = 0; room < ROOMS.length; room++) {
                early[room] = (float[]) Mod.staticCall("livemap.MapPainter", "testGroupLabelBox", name(room));
            }
            Mod.staticCall(LMF, "testLoadFloor", floor(true), ROOMS);
            c.eq("once the scan has every tile of them nothing is inferred", "", Mod.staticCall(MI, "testCurrent", "F7"));
            int checked = 0;
            for (int room = 0; room < ROOMS.length; room++) {
                float[] late = (float[]) Mod.staticCall("livemap.MapPainter", "testGroupLabelBox", name(room));
                c.check(name(room) + " has a label box before and after", early[room] != null && late != null);
                if (early[room] == null || late == null || WANT[room] == null) {
                    continue; // Entrance and Fairy carry no name
                }
                checked++;
                c.eq(name(room) + " after the scan: unchanged placement", Arrays.toString(WANT[room]), Arrays.toString(late));
                c.eq(name(room) + " before the start: centered on the whole painted room", Arrays.toString(WANT[room]),
                        Arrays.toString(early[room]));
                // Inside its own room: the box touches no tile of any other room (the Entrance, where he stood, too).
                for (int other = 0; other < ROOMS.length; other++) {
                    for (int[] t : other == room ? new ArrayList<int[]>() : tiles(other, true)) {
                        c.check(name(room) + " box clear of " + name(other) + " tile " + t[0] + "," + t[1],
                                !overlaps(early[room], t[0], t[1]));
                    }
                }
                // And its center is on one of the room's own tiles or joins (never the L's empty corner or blank map).
                boolean inside = false;
                List<int[]> own = tiles(room, true);
                for (int[] a : own) {
                    for (int[] b : own) {
                        float x0 = Math.min(a[0], b[0]) / 2 * 20f;
                        float z0 = Math.min(a[1], b[1]) / 2 * 20f;
                        float x1 = Math.max(a[0], b[0]) / 2 * 20f + 16;
                        float z1 = Math.max(a[1], b[1]) / 2 * 20f + 16;
                        boolean straight = a[0] == b[0] || a[1] == b[1] || own.size() == 4;
                        inside |= straight && early[room][0] >= x0 && early[room][0] <= x1 && early[room][1] >= z0
                                && early[room][1] <= z1;
                    }
                }
                c.check(name(room) + " center lies on the room", inside);
            }
            c.check(checked + " names placed (acted)", checked == 12);
        } finally {
            if (before != null) {
                Mod.staticCall("livemap.MapPainter", "endFullScan", before);
            }
            Mod.staticCall(LMF, "testLoadFloor", new String[0], new String[0]);
            Mod.staticCall(MI, "testCurrent", (Object) null);
        }
    }
}
