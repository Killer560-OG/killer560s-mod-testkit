package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Mod branch map-names-1129 (killer560, 2026-11-29 12:40:51 AM, before the start: "why does the map look goofy").
 * Cathedral and Crypt were named twice: the map had completed both rooms from their scanned tiles (Map Inference), and
 * a party report anchored on each room's far tile (4,10 and 8,10) drew a second, dimmed box with its own small
 * "Cathedral ?/8" / "Crypt ?/5" on top. Lava Ravine's name sat on its one scanned tile of three.
 * 1129-logic-map-names-onename replays that floor from his log (the "Map cells:", "[MapInference]" and "party report
 * accepted" lines of 00:40:19-21): every room has ONE name over the map's own labels, the party reports and Predictive
 * Rooms together, each name box is where it is on the fully scanned floor (same size rule), inside its own room and
 * clear of every other room's tiles.
 */
final class MapLabel1129Cases {

    private static final String LMF = "livemap.LiveMapFeature";
    private static final String MI = "livemap.MapInference";
    private static final String MP = "livemap.MapPainter";

    private MapLabel1129Cases() {
    }

    /** Name|shape|TYPE per room letter, as {@code LiveMapFeature.testLoadFloor} takes them. */
    private static final String[] ROOMS = {
        "Mossy|1x4|NORMAL", "Lava Ravine|L|NORMAL", "Entrance|1x1|ENTRANCE", "Overgrown|1x1|NORMAL", "Mage|1x2|NORMAL",
        "Teleport Maze|1x1|PUZZLE", "Old Trap|1x1|TRAP", "Buttons|2x2|NORMAL", "Red Green|1x1|NORMAL",
        "Golden Oasis|1x1|NORMAL", "Perch|1x1|NORMAL", "Mushroom|1x1|NORMAL", "Long Hall|1x1|NORMAL",
        "Creeper Beams|1x1|PUZZLE", "Cathedral|2x2|NORMAL", "Fairy|1x1|FAIRY", "Crypt|1x2|NORMAL",
    };

    /** Each room's tiles (gx, gz pairs) at 00:40:19, then the tiles the scan had not reached. */
    private static final int[][] SEEN = {
        {0, 0, 2, 0, 4, 0, 6, 0}, {8, 0}, {0, 2}, {2, 2}, {4, 2, 4, 4}, {6, 2}, {8, 2}, {0, 4, 2, 4, 0, 6, 2, 6}, {6, 4},
        {8, 4}, {4, 6}, {6, 6}, {8, 6}, {0, 8}, {2, 8, 4, 8}, {6, 8}, {8, 8},
    };
    private static final int[][] LATER = {
        {}, {10, 0, 10, 2}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {2, 10, 4, 10}, {}, {8, 10},
    };
    /** The 17 doors his log had by then (gx, gz pairs). */
    private static final int[] DOORS = {
        0, 7, 1, 2, 2, 1, 3, 2, 3, 4, 4, 5, 5, 4, 5, 6, 5, 8, 6, 3, 6, 7, 6, 9, 7, 0, 7, 4, 7, 8, 8, 3, 8, 5,
    };
    /** The label box {centerX, centerZ, width, height} in map units (a tile is 16, a gap 4) each name must have. */
    private static final float[][] WANT = {
        {38, 8, 76, 16}, {98, 8, 36, 16}, null, {28, 28, 16, 16}, {48, 38, 16, 36}, {68, 28, 16, 16}, {88, 28, 16, 16},
        {18, 58, 36, 36}, {68, 48, 16, 16}, {88, 48, 16, 16}, {48, 68, 16, 16}, {68, 68, 16, 16}, {88, 68, 16, 16},
        {8, 88, 16, 16}, {38, 98, 36, 36}, null, {88, 98, 16, 36},
    };

    private static int idx(int gx, int gz) {
        return gx + gz * 11;
    }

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
            // The joins between two tiles of the room side by side, as the world scan finds them.
            for (int[] a : tiles) {
                for (int[] b : tiles) {
                    if (Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) == 2 && (a[0] == b[0] || a[1] == b[1])) {
                        rows[(a[1] + b[1]) / 2][(a[0] + b[0]) / 2] = '=';
                    }
                }
            }
        }
        rows[5][1] = '='; // Buttons' center
        // Cathedral's and Crypt's joins down were scanned before their lower tiles ("(2,9) (3,9) (4,9)", "(8,9)").
        rows[9][2] = '=';
        rows[9][3] = '=';
        rows[9][4] = '=';
        rows[9][8] = '=';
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

    private static boolean predictionNamed(int gx, int gz) {
        return (Boolean) Mod.staticCall("livemap.PredictedRoomsPainter", "alreadyNamed", (Object) new int[]{idx(gx, gz)});
    }

    static void oneName(LogicCase c) {
        Object before = null;
        int[] reports = {idx(4, 10), idx(8, 10), idx(10, 8), idx(10, 10)};
        try {
            before = Mod.staticCall(MP, "beginFullScan"); // his Funny Map: every scanned tile drawn
            Mod.staticCall(LMF, "testLoadFloor", floor(false), ROOMS);
            // The feature acted: the floor is the one his game had, with the same three rooms completed.
            c.eq("the inference his log has at 00:40:19",
                    "Lava Ravine@9,0 Lava Ravine@10,0 Lava Ravine@10,1 Lava Ravine@10,2 Cathedral@2,9 Cathedral@3,9"
                            + " Cathedral@4,9 Crypt@8,9 Cathedral@2,10 Cathedral@3,10 Cathedral@4,10 Crypt@8,10",
                    Mod.staticCall(MI, "testCurrent", "F7"));

            // The party reports his log accepted at 00:40:20-21, one he got later on a tile nothing draws (Gravel), and
            // one of a room the map names elsewhere.
            Mod.staticCall(MP, "testReport", reports[0], "Cathedral");
            Mod.staticCall(MP, "testReport", reports[1], "Crypt");
            Mod.staticCall(MP, "testReport", reports[2], "Gravel");
            Mod.staticCall(MP, "testReport", reports[3], "Mossy");
            c.eq("a report on a tile nothing draws keeps its box and name (acted)", "box+name",
                    Mod.staticCall(MP, "testReportedDrawn", reports[2]));
            c.eq("Cathedral's far tile is drawn as Cathedral: no second box or name", "none",
                    Mod.staticCall(MP, "testReportedDrawn", reports[0]));
            c.eq("Crypt's far tile is drawn as Crypt: no second box or name", "none",
                    Mod.staticCall(MP, "testReportedDrawn", reports[1]));
            c.eq("a report of a room the map already names draws no second name", "box",
                    Mod.staticCall(MP, "testReportedDrawn", reports[3]));
            // Predictive Rooms: a tile the map completed is already named, an undrawn one is not.
            c.check("Predictive Rooms: Cathedral's inferred tile is already named", predictionNamed(4, 10));
            c.check("Predictive Rooms: Crypt's inferred tile is already named", predictionNamed(8, 10));
            c.check("Predictive Rooms: Lava Ravine's inferred tile is already named", predictionNamed(10, 2));
            c.check("Predictive Rooms: a scanned tile is already named", predictionNamed(2, 8));
            c.check("Predictive Rooms: an undrawn tile is not named (acted)", !predictionNamed(10, 8));

            float[][] early = new float[ROOMS.length][];
            for (int room = 0; room < ROOMS.length; room++) {
                early[room] = (float[]) Mod.staticCall(MP, "testGroupLabelBox", name(room));
            }
            Mod.staticCall(LMF, "testLoadFloor", floor(true), ROOMS);
            c.eq("once the scan has every tile of them nothing is inferred", "", Mod.staticCall(MI, "testCurrent", "F7"));
            int checked = 0;
            for (int room = 0; room < ROOMS.length; room++) {
                float[] late = (float[]) Mod.staticCall(MP, "testGroupLabelBox", name(room));
                c.check(name(room) + " has a label box before and after", early[room] != null && late != null);
                if (early[room] == null || late == null || WANT[room] == null) {
                    continue; // Entrance and Fairy carry no name
                }
                checked++;
                c.eq(name(room) + " on the scanned floor: the size rule's box", Arrays.toString(WANT[room]),
                        Arrays.toString(late));
                c.eq(name(room) + " before the start: the same box", Arrays.toString(WANT[room]),
                        Arrays.toString(early[room]));
                // Inside the map and inside its own room: the box touches no tile of any other room.
                c.check(name(room) + " box inside the map", early[room][0] - early[room][2] / 2 >= 0
                        && early[room][1] - early[room][3] / 2 >= 0 && early[room][0] + early[room][2] / 2 <= 116
                        && early[room][1] + early[room][3] / 2 <= 116);
                for (int other = 0; other < ROOMS.length; other++) {
                    for (int[] t : other == room ? new ArrayList<int[]>() : tiles(other, true)) {
                        c.check(name(room) + " box clear of " + name(other) + " tile " + t[0] + "," + t[1],
                                !overlaps(early[room], t[0], t[1]));
                    }
                }
                boolean inside = false;
                List<int[]> own = tiles(room, true);
                for (int[] a : own) {
                    for (int[] b : own) {
                        float x0 = Math.min(a[0], b[0]) / 2 * 20f;
                        float z0 = Math.min(a[1], b[1]) / 2 * 20f;
                        float x1 = Math.max(a[0], b[0]) / 2 * 20f + 16;
                        float z1 = Math.max(a[1], b[1]) / 2 * 20f + 16;
                        boolean straight = a[0] == b[0] || a[1] == b[1] || own.size() == 4;
                        inside |= straight && early[room][0] - early[room][2] / 2 >= x0
                                && early[room][0] + early[room][2] / 2 <= x1 && early[room][1] - early[room][3] / 2 >= z0
                                && early[room][1] + early[room][3] / 2 <= z1;
                    }
                }
                c.check(name(room) + " box lies inside the room's own tiles", inside);
            }
            c.check(checked + " names placed (acted)", checked == 15);
        } finally {
            for (int report : reports) {
                Mod.staticCall(MP, "testReport", report, (Object) null);
            }
            if (before != null) {
                Mod.staticCall(MP, "endFullScan", before);
            }
            Mod.staticCall(LMF, "testLoadFloor", new String[0], new String[0]);
            Mod.staticCall(MI, "testCurrent", (Object) null);
        }
    }
}
