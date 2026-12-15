package dev.testkit.gametest.logic;

import java.util.List;
import dev.testkit.gametest.mod.Mod;

/**
 * Mod branch br-minimap-1202 (killer560, 2026-12-02): Blood Rush Helper's "Dungeon Map Mini Boss" marks on the Dungeon Map where
 * the miniboss of a big room will stand, in the room's real rotation. Test floor: Hallway (1x4, mini spot 17,69,15 of its table) at
 * a quarter turn, an ordinary room (Slime) beside it, and Wizard (a room Auto Clear ignores the mini of).
 * 1202-logic-br-minimap-draw: the marker is at the right map pixel for the rotated frame, the ordinary room and the ignored room get none.
 * 1202-logic-br-minimap-clear: the room shown cleared, its mini seen dead, loses the marker; a mini in sight moves it.
 * 1202-logic-br-minimap-off: switch OFF draws nothing; the Blood Rush Helper off changes nothing.
 */
final class BrMiniMap1202Cases {

    private static final String LMF = "livemap.LiveMapFeature";
    private static final String MK = "livemap.MiniBossMapMarker";
    private static final String CFG = "bloodrush.BloodRushConfig";
    private static final String[] ROWS = {"a=a=a=a.b.c", "...........", "...........", "...........", "...........", "...........",
        "...........", "...........", "...........", "...........", "..........."};
    private static final String[] ROOMS = {"Hallway|1x4|NORMAL", "Slime|1x1|NORMAL", "Wizard|1x1|NORMAL"};
    private static final int CLAY_X = -185, CLAY_Z = -185, ROT = 90;
    private static final float OX = 10, OY = 20, PPU = 2;

    private BrMiniMap1202Cases() {
    }

    private static void load(String[] map) {
        Mod.staticCall(LMF, "testLoadFloor", ROWS, ROOMS);
        Mod.staticCall(LMF, "testLoadMap", (Object) map);
        for (String n : new String[]{"Hallway", "Slime", "Wizard"}) {
            Mod.staticCall(LMF, "testSetRotation", n, CLAY_X, CLAY_Z, ROT);
        }
        Mod.staticCall(MK, "testDead", "Hallway", false);
        Mod.staticCall(MK, "testSighted", "Hallway", Double.NaN, 0.0);
    }

    private static void unload() {
        Mod.staticCall(LMF, "testLoadFloor", new String[0], new String[0]);
        Mod.staticCall(LMF, "testLoadMap", (Object) new String[0]);
    }

    private static String[] mapRows(char hall) {
        String[] r = new String[11];
        java.util.Arrays.fill(r, "...........");
        String h = String.valueOf(hall).repeat(7);
        r[0] = h + ".r.r";
        return r;
    }

    private static String pixels() {
        return (String) Mod.staticCall(MK, "testPixels", OX, OY, PPU);
    }

    private static String expected() {
        String[] w = ((String) Mod.staticCall(MK, "testWorldSpot", "Hallway", CLAY_X, CLAY_Z, ROT)).split(",");
        int sx = (Integer) Mod.field(LMF, "START_X");
        int px = Math.round(OX + (float) ((Double.parseDouble(w[0]) + 0.5 - sx) * 0.625 + 8) * PPU);
        int py = Math.round(OY + (float) ((Double.parseDouble(w[1]) + 0.5 - sx) * 0.625 + 8) * PPU);
        return "Hallway:" + px + "," + py + ";";
    }

    static void draw(LogicCase c) throws Exception {
        try (AutoCloseable a = Mod.with(CFG, "Enabled", true); AutoCloseable b = Mod.with(CFG, "MiniMap", true)) {
            load(mapRows('r'));
            c.check("Hallway is in the shipped spot table", Boolean.TRUE.equals(Mod.staticCall(MK, "testHasSpots", "Hallway")));
            c.check("Slime (an ordinary 1x1) has no spot", Boolean.FALSE.equals(Mod.staticCall(MK, "testHasSpots", "Slime")));
            String got = pixels();
            c.check("the rotated room's marker is the table spot turned with the room, at its map pixel (expected "
                    + expected() + ")", expected().equals(got), "got <" + got + ">");
            c.check("no marker for the ordinary room", !got.contains("Slime"), got);
            c.check("no marker for Wizard, whose mini Auto Clear ignores", !got.contains("Wizard"), got);
        } finally {
            unload();
        }
    }

    static void cleared(LogicCase c) throws Exception {
        try (AutoCloseable a = Mod.with(CFG, "Enabled", true); AutoCloseable b = Mod.with(CFG, "MiniMap", true)) {
            load(mapRows('r'));
            c.check("shows before anything", expected().equals(pixels()), pixels());
            Mod.staticCall(MK, "testSighted", "Hallway", -100.5, -90.5);
            String live = pixels();
            c.check("a mini in sight moves the marker onto it", !live.isEmpty() && !live.equals(expected()), live);
            Mod.staticCall(MK, "testSighted", "Hallway", Double.NaN, 0.0);
            Mod.staticCall(MK, "testDead", "Hallway", true);
            c.check("a mini seen dead takes the marker away", pixels().isEmpty(), pixels());
            Mod.staticCall(MK, "testDead", "Hallway", false);
            c.check("and it is back when forgotten (the hook acted)", expected().equals(pixels()), pixels());
            load(mapRows('c'));
            c.check("a room the map shows cleared has none", pixels().isEmpty(), pixels());
        } finally {
            unload();
        }
    }

    /** map-mini-ignore-stairs: Stairs' marker is its lower miniboss (never the upper one Auto Clear leaves alone). */
    static void stairs(LogicCase c) {
        String spot = (String) Mod.staticCall(MK, "testWorldSpot", "Stairs", 0, 0, 0);
        c.check("Stairs marks the lower miniboss's spot", "12,47".equals(spot), spot);
    }

    /** mapmini-1214: the switch and color sit on the Dungeon Map card (helper off), not on the Blood Rush Helper's. */
    static void tab(LogicCase c) throws Exception {
        // The map card hides its rows while off, and the color while its switch is off.
        try (AutoCloseable h = Mod.with(CFG, "Enabled", false); AutoCloseable m = Mod.with("livemap.LiveMapConfig", "Enabled", true);
                AutoCloseable mm = Mod.with(CFG, "MiniMap", true)) {
            String map = labels("com.killer560.hub.gui.tab.LiveMapTab");
            c.check("Dungeon Map has the switch and color", map.contains("Dungeon Map Mini Boss") && map.contains("Mini Boss Map Color"), map);
        }
        try (AutoCloseable h = Mod.with(CFG, "Enabled", true)) {
            String rush = labels("com.killer560.hub.gui.tab.BloodRushHelperTab");
            c.check("Blood Rush Helper has neither", rush.contains("Hide Secret Waypoints") && !rush.contains("Mini Boss"), rush);
        }
    }

    private static String labels(String tabClass) throws Exception {
        Class<?> k = Class.forName(tabClass);
        List<?> widgets = (List<?>) k.getMethod("buildWidgets", int.class, int.class, int.class, Runnable.class)
                .invoke(k.getConstructor().newInstance(), 0, 0, 300, (Runnable) () -> { });
        StringBuilder sb = new StringBuilder();
        for (Object w : widgets) {
            sb.append(((net.minecraft.client.gui.components.AbstractWidget) w).getMessage().getString()).append('|');
        }
        return sb.toString();
    }

    static void off(LogicCase c) throws Exception {
        try (AutoCloseable a = Mod.with(CFG, "Enabled", true)) {
            try (AutoCloseable b = Mod.with(CFG, "MiniMap", true)) {
                load(mapRows('r'));
                c.check("switch on draws it (so the off check means something)", expected().equals(pixels()), pixels());
            }
            try (AutoCloseable b = Mod.with(CFG, "MiniMap", false)) {
                c.check("switch off draws nothing", pixels().isEmpty(), pixels());
            }
            try (AutoCloseable b = Mod.with(CFG, "MiniMap", true); AutoCloseable h = Mod.with(CFG, "Enabled", false)) {
                c.check("draws with the Blood Rush Helper off", expected().equals(pixels()), pixels());
            }
        } finally {
            unload();
        }
    }
}
