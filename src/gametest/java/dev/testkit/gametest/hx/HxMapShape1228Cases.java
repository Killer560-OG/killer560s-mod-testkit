package dev.testkit.gametest.hx;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.gametest.logic.MapShape1228Cases;
import dev.testkit.gametest.mod.Mod;

import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch predict-shape-1228, through the real world scan: the captured blocks round the center of one end of Market stand
 * at tile 0,4, turned 270, and he comes nearer from outside the grid a chunk at a time, so that tile's chunk arrives while
 * the room's other two tiles (2,4 and 2,2) are still past the view distance.
 * <ul>
 *   <li>1228-hx-map-shape: from that one tile the map has all three of Market's, with the other two not scanned.</li>
 * </ul>
 */
final class HxMapShape1228Cases {

    private static final String MAP = "livemap.LiveMapFeature";
    private static final int END = 4 * 11;
    private static final int CORNER = 4 * 11 + 2;
    private static final int OTHER = 2 * 11 + 2;
    private static final int[] CORES = {1579240396, -1497503669};
    private static final int FLOOR_Y = 100;
    private static final double Z = -120.5;

    private HxMapShape1228Cases() {
    }

    static void register(Session s) {
        s.test("1228-hx-map-shape", HxMapShape1228Cases::oneTile);
    }

    private static int[] turn(int rot, int x, int z) {
        return rot == 90 ? new int[]{-z, x} : rot == 180 ? new int[]{-x, -z} : rot == 270 ? new int[]{z, -x} : new int[]{x, z};
    }

    /** {@code dungeon.paste} arguments for tile 0,4: the blocks within 7 of the center of Market's first tile, turned 270. */
    @SuppressWarnings("unchecked")
    private static JsonObject end(boolean air) {
        Mod.staticCall("roomsim.RoomLibrary", "load");
        Object cap = Mod.staticCall("roomsim.RoomLibrary", "get", "Market");
        int margin = (Integer) Mod.field(cap, "margin");
        int sx = (Integer) Mod.field(cap, "sizeX");
        int sz = (Integer) Mod.field(cap, "sizeZ");
        int minY = (Integer) Mod.field(cap, "minY");
        int maxY = (Integer) Mod.field(cap, "maxY");
        short[] blocks = (short[]) Mod.call(cap, "blockArray");
        List<String> palette = (List<String>) Mod.field(cap, "palette");
        int[][] at = new int[2][];
        for (int x = margin + 15; x < sx; x += 32) {
            for (int z = margin + 15; z < sz; z += 32) {
                int cx = x;
                int cz = z;
                int core = (Integer) Mod.staticCall("roomdatabase.RoomDatabase", "coreOfColumn", (IntFunction<String>) y -> {
                    int i = y < minY || y > maxY ? -1 : blocks[(y - minY) * sx * sz + cz * sx + cx];
                    String s = i < 0 ? "minecraft:air" : palette.get(i);
                    return s.contains("[") ? s.substring(0, s.indexOf('[')) : s;
                });
                for (int p = 0; p < 2; p++) {
                    if (core == CORES[p]) {
                        at[p] = new int[]{x, z};
                    }
                }
            }
        }
        if (at[0] == null || at[1] == null) {
            throw new AssertionError("Market's capture does not show its end and corner cores");
        }
        // Unturned, the corner lies 32 south of the first end: that says how the capture is turned.
        int own = 0;
        while (!Arrays.equals(turn(own, 0, 32), new int[]{at[1][0] - at[0][0], at[1][1] - at[0][1]})) {
            own += 90;
        }
        byte[] raw = new byte[2 * 31 * 31 * (maxY - minY + 1)];
        Arrays.fill(raw, (byte) -1);
        for (int y = minY; y <= maxY && !air; y++) {
            for (int dx = -7; dx <= 7; dx++) {
                for (int dz = -7; dz <= 7; dz++) {
                    int[] o = turn(90, dx, dz);   // back from 270
                    int[] l = turn(own, o[0], o[1]);
                    int b = blocks[(y - minY) * sx * sz + (at[0][1] + l[1]) * sx + at[0][0] + l[0]];
                    int i = 2 * ((y - minY) * 31 * 31 + (15 + dz) * 31 + 15 + dx);
                    raw[i] = (byte) (b >> 8);
                    raw[i + 1] = (byte) b;
                }
            }
        }
        JsonObject a = new JsonObject();
        a.addProperty("sizeX", 31);
        a.addProperty("sizeZ", 31);
        a.addProperty("minY", minY);
        a.addProperty("maxY", maxY);
        a.addProperty("margin", 0);
        a.addProperty("cellX", 0);
        a.addProperty("cellZ", 2);
        JsonArray p = new JsonArray();
        palette.forEach(p::add);
        a.add("palette", p);
        a.addProperty("blocks", Base64.getEncoder().encodeToString(raw));
        return a;
    }

    private static Object entry(int idx) {
        return ((Object[]) Mod.field(MAP, "roomEntryGrid"))[idx];
    }

    /** Neither read as something nor seen empty. */
    private static boolean unread(int idx) {
        return !(Boolean) Mod.staticCall(MAP, "isWorldScanned", idx) && !(Boolean) Mod.staticCall(MAP, "seenEmpty", idx);
    }

    private static void platform(Session c, String block) {
        c.server().command(String.format("fill -423 %d -123 -216 %d -119 %s", FLOOR_Y, FLOOR_Y, block));
    }

    private static void oneTile(Session c) {
        String me = self(c);
        try {
            run(c, () -> Mod.staticCall("secrets.DungeonRun", "resetForTest"));
            hub(c);
            c.server().command("forceload add -424 -136 -170 -106");
            platform(c, "stone");
            JsonObject end = c.onClient(mc -> end(false));
            c.hx().call("dungeon.paste", end);
            HxRejoin1111Cases.awayAndBack(c, -419.5, FLOOR_Y + 1, Z);
            run(c, () -> Mod.staticCall("secrets.DungeonRun", "resetForTest"));
            dungeon(c);
            c.check(dev.testkit.gametest.Scenario.ensureRoomDatabase(c.ctx()) > 0, "no saved room database to copy in");
            c.waitUntil("the world scan running", mc -> "scanning".equals(Mod.field(MAP, "loggedScanState")), 100);
            c.check(c.onClient(mc -> unread(END)), "the tile is read before he came near it");
            for (int x = -404; x < -218 && c.onClient(mc -> entry(END)) == null; x += 16) {
                c.server().command(String.format(Locale.ROOT, "tp %s %.1f %d %.1f", me, x + 0.5, FLOOR_Y + 1, Z));
                for (int t = 0; t < 30 && c.onClient(mc -> entry(END)) == null; t++) {
                    c.ctx().waitTicks(1);
                }
            }
            c.check(c.onClient(mc -> entry(END)) != null, "tile 0,4 was never identified");
            c.ctx().waitTicks(20);   // the tables are read off the client thread the first time
            c.check("Market".equals(c.onClient(mc -> Mod.field(entry(END), "name"))), "tile 0,4 is not Market");
            c.check(c.onClient(mc -> unread(CORNER) && unread(OTHER)), "the other tiles' chunks came too: the case proves nothing");
            String room = c.onClient(mc -> MapShape1228Cases.room(END));
            c.check("Market 2,2 0,4 2,4".equals(room), "from its one scanned tile the map has: " + room);
            int[] clay = c.onClient(mc -> ((int[][]) Mod.field(MAP, "pieceClay"))[END]);
            c.check(Arrays.equals(new int[]{-200, -106, 270}, clay), "its corner and turn were read as " + Arrays.toString(clay));
            c.note("one tile of Market scanned, all three on the map: " + room + ", corner and turn " + Arrays.toString(clay));
        } finally {
            JsonObject air = c.onClient(mc -> end(true));
            c.hx().call("dungeon.paste", air);
            c.server().command(String.format(Locale.ROOT, "tp %s -419.5 151 -419.5", me));
            platform(c, "air");
            c.server().command("forceload remove all");
            hub(c);
        }
    }
}
