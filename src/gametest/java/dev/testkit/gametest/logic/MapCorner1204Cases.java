package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/**
 * Mod branch mapcorner-1204 (killer560, 2026-12-04: "part of the map is kind of off-centered ... not showing if a room gets
 * cleared"). F5/M5 grids are 5 or 6 cells wide per run, so the corner of a 5-wide run is 16, not the table's 5: his log
 * measured (16,5) on three of four runs and the table read every room 11 px off.
 * 1204-logic-map-corner: the measured corner is used when it is a centered corner of the floor, the table otherwise.
 */
final class MapCorner1204Cases {

    private MapCorner1204Cases() {
    }

    private static String corner(int floor, int mx, int mz, int len) {
        return (String) Mod.staticCall("livemap.LiveMapFeature", "testCorner", floor, mx, mz, len);
    }

    static void corner(LogicCase c) {
        try {
            c.check("F5 5 wide x 6 tall (16,5) is kept, not forced to (5,5)", "16,5,16".equals(corner(5, 16, 5, 16)));
            c.check("M5 6x6 (5,5) stays", "5,5,16".equals(corner(5, 5, 5, 16)));
            c.check("F5 6 wide x 5 tall (5,16) is kept", "5,16,16".equals(corner(5, 5, 16, 16)));
            c.check("F5 5x5 (16,16) is kept", "16,16,16".equals(corner(5, 16, 16, 16)));
            c.check("F4 5 wide (16,16) is kept", "16,16,16".equals(corner(4, 16, 16, 16)));
            c.check("F7 a bogus x of 9 falls back to the table (5,5)", "5,5,16".equals(corner(7, 9, 5, 16)));
            c.check("F3 18px stays on the table (11,11,18)", "11,11,18".equals(corner(3, 0, 0, 18)));
            c.check("an unknown floor keeps the measurement", "7,9,16".equals(corner(8, 7, 9, 16)));
        } catch (RuntimeException e) {
            c.check("hook ran: " + e, false);
        }
    }
}
