package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;

/**
 * Mod branch predict-shape-1228 (killer560, 2026-12-28, his Market: two of its three tiles scanned, the third left dark for
 * 8 s: "you should be able to tell which way the market tip goes based off of a single portion of the room scan"). A tile's
 * core names its piece and the blocks round it the turn, so the room gets its missing tiles, unless more than one way to lie
 * is left. Floors are {@code testLoadFloor} text with the cores a real scan reads; on a jar without the feature the pieces'
 * turns have nowhere to go and the rooms simply stay as short as they were.
 * <ul>
 * <li>1228-logic-map-shape-turns: every tile of every captured room of two or more tiles, in all four turns.</li>
 * <li>1228-logic-map-shape-market: his floor: two tiles, and each tile alone.</li>
 * <li>1228-logic-map-shape-undecided: more than one way left stays as it was; a known neighbor or the map's edge settles it.</li>
 * <li>1228-logic-map-shape-against: what was really seen wins: another room, an empty slot, a door, the map item.</li>
 * </ul>
 */
public final class MapShape1228Cases {

    private static final String LMF = "livemap.LiveMapFeature";
    private static final String RP = "livemap.RoomPieces";
    private static final String DB = "roomdatabase.RoomDatabase";
    private static final int G = 11;
    private static final int START = -185;

    /** Market's cores by piece: an end, the corner, the other end (autopilot/door-table.json). */
    private static final int[] MARKET = {1579240396, -1497503669, 577032090};
    private static final int MOSSY_MIDDLE = 757634350;
    private static final int MOSSY_END = 1867739625;
    /** His floor: the corner at 8,4, one end at 8,6, the other at 10,4 with its clay corner at -10,-136 and turned 90. */
    private static final int CORNER = 4 * G + 8;
    private static final int SOUTH = 6 * G + 8;
    private static final int EAST = 4 * G + 10;
    private static final int[] HIS_CLAY = {-10, -136, 90};
    private static final String[] ROOMS = {"Market|L|NORMAL|5", "Mossy|1x4|NORMAL|3", "Admin|1x1|NORMAL|4"};

    private MapShape1228Cases() {
    }

    /** Puts a floor in as the scan leaves it: rows, then per read tile {cell, core} and per tile whose turn was read {cell, x, z, rot}. */
    public static void load(String[] rows, String[] rooms, int[][] cores, int[]... clay) {
        Mod.staticCall(LMF, "testLoadMap", (Object) new String[0]);
        Mod.staticCall(LMF, "testLoadFloor", rows, rooms);
        for (int[] c : cores) {
            ((int[]) Mod.field(LMF, "coreGrid"))[c[0]] = c[1];
        }
        if (Mod.has(RP)) {
            Mod.staticCall(RP, "table");
            Mod.setField(RP, "ready", true);
            for (int[] c : clay) {
                ((int[][]) Mod.field(LMF, "pieceClay"))[c[0]] = new int[]{c[1], c[2], c[3]};
            }
        }
        Mod.setField(LMF, "groupsDirty", true);
    }

    public static void clear() {
        Mod.staticCall(LMF, "testLoadFloor", new String[0], new String[0]);
        Mod.staticCall(LMF, "testLoadMap", (Object) new String[0]);
    }

    private static Object group(int cell) {
        int gid = (Integer) Mod.staticCall(LMF, "groupIdAt", cell);
        return gid < 0 ? null : ((List<?>) Mod.staticCall(LMF, "groupsView")).get(gid);
    }

    /** "Name tile tile" of the room on a cell, tiles as x,z in order. */
    public static String room(int cell) {
        Object g = group(cell);
        if (g == null) {
            return "none";
        }
        Object e = Mod.field(g, "entry");
        StringBuilder sb = new StringBuilder(e == null ? "?" : (String) Mod.field(e, "name"));
        Arrays.stream((int[]) Mod.field(g, "tiles")).sorted().forEach(t -> sb.append(' ').append(t % G).append(',').append(t / G));
        return sb.toString();
    }

    private static String[] floor(String... from4) {
        String[] rows = new String[4 + from4.length];
        Arrays.fill(rows, "");
        System.arraycopy(from4, 0, rows, 4, from4.length);
        return rows;
    }

    static void market(LogicCase c) {
        String whole = "Market 8,4 10,4 8,6";
        try {
            load(floor("        a=a", "        =", "        a"), ROOMS, new int[][]{{CORNER, MARKET[1]}, {SOUTH, MARKET[2]}, {EAST, MARKET[0]}});
            c.eq("the whole room scanned", whole, room(CORNER));
            String label = Arrays.toString((float[]) Mod.staticCall(LMF, "testLabel", "Market"));
            int cells = ((int[]) Mod.field(group(CORNER), "cells")).length;

            load(floor("        a", "        =", "        a"), ROOMS, new int[][]{{CORNER, MARKET[1]}, {SOUTH, MARKET[2]}});
            c.eq("his floor at 00:07:21, corner and one end: the other end is known", whole, room(CORNER));
            c.eq("... the same cells as the whole room", cells, ((int[]) Mod.field(group(CORNER), "cells")).length);
            c.eq("... and its name in the same place", label, Arrays.toString((float[]) Mod.staticCall(LMF, "testLabel", "Market")));
            c.check("... nothing says the third tile was scanned", !(Boolean) Mod.staticCall(LMF, "isWorldScanned", EAST), "");
            int main = (Integer) Mod.field(group(CORNER), "mainIdx");
            c.eq("... and the room's main tile is a scanned one", CORNER, main);
            Object layout = Mod.staticCall("livemap.DungeonLayout", "capture");
            int id = (Integer) Mod.call(layout, "roomOfCell", EAST);
            c.eq("the layout automations read has it too", (Integer) Mod.call(layout, "roomOfCell", CORNER), id);
            c.check("... with no clay corner before the marker is seen", Mod.call(layout, "clayRotation", id) == null, "");
            c.eq("... and a warp to it goes to the nearest scanned tile, never to blocks not loaded", CORNER,
                    (Integer) Mod.call(layout, "aimTile", id, EAST));

            int[][] alone = {{EAST, MARKET[0]}, {CORNER, MARKET[1]}, {SOUTH, MARKET[2]}};
            for (int[] one : alone) {
                String[] rows = floor(one[0] == EAST ? "          a" : one[0] == CORNER ? "        a" : "", "", one[0] == SOUTH ? "        a" : "");
                load(rows, ROOMS, new int[][]{one}, new int[]{one[0], HIS_CLAY[0], HIS_CLAY[1], HIS_CLAY[2]});
                c.eq("tile " + one[0] % G + "," + one[0] / G + " alone, its turn read", whole, room(one[0]));
            }
        } finally {
            clear();
        }
    }

    static void undecided(LogicCase c) {
        int mid = 4 * G + 4;
        try {
            load(floor("        a"), ROOMS, new int[][]{{CORNER, MARKET[1]}});
            c.eq("one tile and its blocks do not say the turn: left alone", "Market 8,4", room(CORNER));
            load(floor("    b=b"), ROOMS, new int[][]{{mid, MOSSY_MIDDLE}, {mid + 2, MOSSY_MIDDLE}});
            c.eq("Mossy's two middle tiles look alike, and settle it together", "Mossy 2,4 4,4 6,4 8,4", room(mid));
            load(floor("    b"), ROOMS, new int[][]{{mid, MOSSY_MIDDLE}});
            c.eq("one of them alone: could lie eight ways", "Mossy 4,4", room(mid));
            // Rooms north and south leave it east-west, where either middle still fits: 2-8 or 0-6.
            String[] rows = {"", "", "    c", "", "    b", "", "    c"};
            load(rows, ROOMS, new int[][]{{mid, MOSSY_MIDDLE}, {mid - 2 * G, 1}, {mid + 2 * G, 1}});
            c.eq("known neighbors on two sides: still two ways", "Mossy 4,4", room(mid));
            rows[4] = "    b   c";
            load(rows, ROOMS, new int[][]{{mid, MOSSY_MIDDLE}, {mid - 2 * G, 1}, {mid + 2 * G, 1}, {mid + 4, 1}});
            c.eq("a third one leaves a single way", "Mossy 0,4 2,4 4,4 6,4", room(mid));
            String[] edge = {"b", "", "c"};
            load(edge, ROOMS, new int[][]{{0, MOSSY_END}, {2 * G, 1}});
            c.eq("an end in the map's corner with a room below: the edge settles it", "Mossy 0,0 2,0 4,0 6,0", room(0));
        } finally {
            clear();
        }
    }

    static void against(LogicCase c) {
        String two = "Market 8,4 8,6";
        int[][] cores = {{CORNER, MARKET[1]}, {SOUTH, MARKET[2]}, {EAST, 1}};
        int[][] his = {cores[0], cores[1]};
        try {
            load(floor("        a", "        =", "        a"), ROOMS, his);
            c.eq("nothing against it: the third tile is known (the feature acted)", "Market 8,4 10,4 8,6", room(CORNER));
            load(floor("        a c", "        =", "        a"), ROOMS, cores);
            c.eq("another room was read there: Market keeps its two", two, room(CORNER));
            c.eq("... and the other room its own tile", "Admin 10,4", room(EAST));
            load(floor("        a #", "        =", "        a"), ROOMS, his);
            c.eq("the slot was read empty: not drawn", two, room(CORNER));
            load(floor("        aD", "        =", "        a"), ROOMS, his);
            c.eq("a door was read in between: not drawn", two, room(CORNER));
            load(floor("        a#", "        =", "        a"), ROOMS, his);
            c.eq("a wall was read in between: not drawn", two, room(CORNER));
            load(floor("        a", "        =", "        a"), ROOMS, his);
            String[] item = floor("        rdr", "        s", "        r");
            Mod.staticCall(LMF, "testLoadMap", (Object) item);
            c.eq("the dungeon map shows a door in between: not drawn", two, room(CORNER));
            load(floor("        a", "        =", "        a"), ROOMS, his, new int[]{SOUTH, -10, -136, 0});
            c.eq("a tile turned a way that does not fit the others: not drawn", two, room(CORNER));
        } finally {
            clear();
        }
    }

    // Every captured room

    private static int[] turn(int rot, int x, int z) {
        return switch (rot) {
            case 90 -> new int[]{-z, x};
            case 180 -> new int[]{-x, -z};
            case 270 -> new int[]{z, -x};
            default -> new int[]{x, z};
        };
    }

    @SuppressWarnings("unchecked")
    static void turns(LogicCase c) {
        if (!Mod.has(RP)) {
            c.check("the jar reads a tile's turn", false, "no livemap.RoomPieces");
            return;
        }
        Mod.staticCall("roomsim.RoomLibrary", "load");
        Map<String, ?> table = (Map<String, ?>) Mod.staticCall(RP, "table");
        Class<?> blockAt = Mod.cls("livemap.RoomPieces$BlockAt");
        int rooms = 0;
        int read = 0;
        int settled = 0;
        List<String> wrong = new ArrayList<>();
        for (String name : (List<String>) Mod.staticCall("roomsim.RoomLibrary", "names")) {
            Object shape = table.get(name);
            int size = shape == null ? 0 : ((int[][]) Mod.field(shape, "tiles")).length;
            if (size < 2) {
                continue;
            }
            rooms++;
            Map<Integer, ?> cores = (Map<Integer, ?>) Mod.field(shape, "cores");
            Object cap = Mod.staticCall("roomsim.RoomLibrary", "get", name);
            int margin = (Integer) Mod.field(cap, "margin");
            int sx = (Integer) Mod.field(cap, "sizeX");
            int sz = (Integer) Mod.field(cap, "sizeZ");
            int minY = (Integer) Mod.field(cap, "minY");
            int maxY = (Integer) Mod.field(cap, "maxY");
            short[] blocks = (short[]) Mod.call(cap, "blockArray");
            List<String> palette = new ArrayList<>();
            for (String p : (List<String>) Mod.field(cap, "palette")) {
                palette.add(p.contains("[") ? p.substring(0, p.indexOf('[')) : p);
            }
            int first = margin + 15;
            for (int rot : new int[]{0, 90, 180, 270}) {
                // The capture's first tile stands where the whole of it, turned, still lies on the six by six floor.
                int[] far = turn(rot, 1, 1);
                int bx = START + (far[0] < 0 ? 160 : 0);
                int bz = START + (far[1] < 0 ? 160 : 0);
                Object at = Proxy.newProxyInstance(blockAt.getClassLoader(), new Class<?>[]{blockAt}, (p, m, a) -> {
                    int[] l = turn((360 - rot) % 360, (Integer) a[0] - bx, (Integer) a[2] - bz);
                    int x = first + l[0];
                    int y = (Integer) a[1];
                    int z = first + l[1];
                    int i = x < 0 || z < 0 || x >= sx || z >= sz || y < minY || y > maxY ? -1
                            : blocks[(y - minY) * sx * sz + z * sx + x];
                    return i < 0 ? "minecraft:air" : palette.get(i);
                });
                Set<Integer> known = new HashSet<>();
                List<int[]> tiles = new ArrayList<>();   // cell, core, world x, world z
                for (int tx = 0; tx < (sx - 1) / 32 || tx == 0; tx++) {
                    for (int tz = 0; tz < (sz - 1) / 32 || tz == 0; tz++) {
                        int[] w = turn(rot, 32 * tx, 32 * tz);
                        int wx = bx + w[0];
                        int wz = bz + w[1];
                        int core = (Integer) Mod.staticCall(DB, "coreOfColumn", (IntFunction<String>) y -> {
                            try {
                                return (String) Proxy.getInvocationHandler(at).invoke(at, null, new Object[]{wx, y, wz});
                            } catch (Throwable e) {
                                throw new IllegalStateException(e);
                            }
                        });
                        if (cores.containsKey(core)) {
                            int cell = (wx - START) / 16 + (wz - START) / 16 * G;
                            known.add(cell);
                            tiles.add(new int[]{cell, core, wx, wz});
                        }
                    }
                }
                String corner = null;
                for (int[] t : tiles) {
                    read++;
                    int[] clay = (int[]) Mod.staticCall(RP, "read", name, t[1], t[2], t[3], at);
                    if (clay == null) {
                        continue;
                    }
                    String[] names = new String[G * G];
                    int[] coreAt = new int[G * G];
                    int[][] clayAt = new int[G * G][];
                    names[t[0]] = name;
                    coreAt[t[0]] = t[1];
                    clayAt[t[0]] = clay;
                    Set<Integer> foot = (Set<Integer>) Mod.staticCall(RP, "footprint",
                            Mod.staticCall(RP, "fits", name, List.of(t[0]), names, coreAt, clayAt, 6, 6));
                    corner = corner == null ? Arrays.toString(clay) : corner;
                    if (foot == null || foot.size() != size || !foot.containsAll(known) || !corner.equals(Arrays.toString(clay))) {
                        wrong.add(name + " turned " + rot + " tile " + t[0] + ": " + Arrays.toString(clay) + " covers " + foot
                                + ", the room is on " + known + " with corner " + corner);
                    } else {
                        settled++;
                    }
                }
            }
        }
        c.check("every multi-tile room was looked at", rooms >= 47 && read >= 4 * 130, rooms + " rooms, " + read + " tiles");
        c.eq("no tile gives a wrong room, corner or turn", "[]", wrong.toString());
        c.eq("every tile alone settles its room", read, settled);
    }
}
