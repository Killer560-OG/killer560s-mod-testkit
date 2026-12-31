package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * mazemarket-1231: the dungeon map in slot 9 is first given with only the entrance on it, then shows the whole floor in one update.
 * <ul>
 *   <li>1231-hx-map-fullreveal: that update is read, and a room cleared after it; a picture that is no dungeon map changes
 *       nothing, and the map is read again when it is back.</li>
 * </ul>
 */
final class HxMapFull1231Cases {

    private static final String SCANNER = "livemap.DungeonMapScanner";
    private static final int ID = 9031;
    /** Grid cells: room (2,0) and the last room (10,10). */
    private static final int NEAR = 2;
    private static final int LAST = 10 * 11 + 10;

    private HxMapFull1231Cases() {
    }

    static void register(Session s) {
        s.test("1231-hx-map-fullreveal", HxMapFull1231Cases::reveal);
    }

    private static void reveal(Session c) {
        try (Settings set = new Settings(c).with("livemap.LiveMapConfig", "Enabled", true)) {
            dungeon(c);
            run(c, () -> Mod.staticCall(SCANNER, "reset"));
            int room = constant(c, "KIND_ROOM");
            int cleared = constant(c, "STATE_CLEARED");
            show(c, List.of(List.of(5, 5, 16, 16, 30)));
            c.hx().give(8, "minecraft:filled_map[map_id=" + ID + "]");
            c.waitUntil("the entrance-only map calibrated",
                    mc -> (Boolean) Mod.staticCall(SCANNER, "isCalibrated"), 80);
            c.ctx().waitTicks(10);
            c.check(at(c, "kindAt", NEAR) != room, "a room shows on the entrance-only map");

            show(c, floor(false));
            c.waitUntil("the whole floor is read when it shows in one update",
                    mc -> num("kindAt", NEAR) == room && num("kindAt", LAST) == room, 40);
            c.check(at(c, "stateAt", LAST) != cleared, "the last room reads cleared before it is");
            show(c, floor(true));
            c.waitUntil("the last room reads cleared", mc -> num("stateAt", LAST) == cleared, 40);

            show(c, List.of(List.of(0, 0, 128, 128, 34), List.of(30, 40, 60, 30, 18)));
            c.ctx().waitTicks(20);
            c.check(at(c, "kindAt", NEAR) == room && at(c, "kindAt", LAST) == room && at(c, "stateAt", LAST) == cleared,
                    "another picture in slot 9 changed the map");
            c.check(at(c, "stateAt", NEAR) != cleared, "the other picture cleared a room");
            List<List<Integer>> back = floor(true);
            back.add(List.of(31, 11, 4, 4, 34));
            show(c, back);
            c.waitUntil("the map is read again when it is back", mc -> num("stateAt", NEAR) == cleared, 40);
            c.note("entrance only -> 35 rooms at once read; cleared mark read; other picture ignored; map back read");
        } finally {
            run(c, () -> Mod.staticCall(SCANNER, "reset"));
            c.hx().call("give", "slot", 8, "stack", "minecraft:air");
        }
    }

    /** Every room of a 6x6 floor, the entrance at the first; the last one with its white check when {@code done}. */
    private static List<List<Integer>> floor(boolean done) {
        List<List<Integer>> rects = new ArrayList<>();
        for (int x = 0; x < 6; x++) {
            for (int z = 0; z < 6; z++) {
                rects.add(List.of(5 + 20 * x, 5 + 20 * z, 16, 16, x + z == 0 ? 30 : 63));
            }
        }
        if (done) {
            rects.add(List.of(111, 111, 4, 4, 34));
        }
        return rects;
    }

    private static void show(Session c, List<List<Integer>> rects) {
        c.hx().call("surface.map", "id", ID, "rects", rects);
    }

    private static int num(String method, int idx) {
        return ((Number) Mod.staticCall(SCANNER, method, idx)).intValue();
    }

    private static int at(Session c, String method, int idx) {
        return c.onClient(mc -> num(method, idx));
    }

    private static int constant(Session c, String name) {
        return c.onClient(mc -> ((Number) Mod.field(SCANNER, name)).intValue());
    }
}
