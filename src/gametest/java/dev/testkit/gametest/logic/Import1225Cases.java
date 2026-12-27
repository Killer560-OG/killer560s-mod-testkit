package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Mod sweepbugs-import-1225: an import is taken whole or not at all.
 *
 * <ul>
 *   <li>1225-logic-import-box: an etherwarp waypoint export with a box side that is no number is refused, nothing of it is
 *       added and the list can still be saved. A good box still imports and comes back from the file.</li>
 *   <li>1225-logic-layout-filename: an inventory layout is the file it is in. A copy renamed to sit beside another layout still
 *       has that one's name inside; it must load, apply and be deleted as itself.</li>
 * </ul>
 */
final class Import1225Cases {

    private static final String EW = "etherwarp.EtherwarpWaypointsStore";
    private static final String LAYOUTS = "invsort.InventoryLayoutStore";
    private static final String ROOM = "Nope Room 1225";

    private Import1225Cases() {
    }

    static void box(LogicCase c) {
        try {
            for (String side : new String[]{"\"NaN\"", "1e999", "\"-Infinity\""}) {
                String said = importBox("0.5", side);
                c.check("a side of " + side + " is refused", said.contains("not an Odin waypoint export"), said);
                c.eq("a side of " + side + " adds no waypoint", 0, room().size());
                c.eq("the list still saves after " + side, "saved", save());
                Mod.staticCall(EW, "clearRoom", ROOM);
            }
            String said = importBox("0.5", "1.0");
            c.check("a half block's box imports", said.contains("Imported 2 waypoints in 1 rooms"), said);
            c.eq("it saves", "saved", save());
            Mod.staticCall(EW, "load");
            c.eq("both waypoints are in the file", 2, room().size());
            if (room().size() == 2) {
                float[] box = (float[]) Mod.call(Mod.field(room().get(1), "look"), "box");
                c.eq("with the box", "[0.0, 0.0, 0.0, 1.0, 0.5, 1.0]", java.util.Arrays.toString(box));
            }
        } finally {
            Mod.staticCall(EW, "clearRoom", ROOM);
            save();
        }
    }

    /** A plain waypoint first, then one whose box has these two sides. */
    private static String importBox(String maxY, String maxZ) {
        return (String) Mod.staticCall("etherwarp.EtherwarpFeature", "importOdin", "{\"" + ROOM + "\":["
                + "{\"x\":1.0,\"y\":70.0,\"z\":2.0,\"color\":\"#00FF00FF\",\"filled\":true,\"depth\":true},"
                + "{\"x\":3.0,\"y\":70.0,\"z\":4.0,\"color\":\"#00FF00FF\",\"filled\":true,\"depth\":true,\"aabb\":{\"minX\":0.0,"
                + "\"minY\":0.0,\"minZ\":0.0,\"maxX\":1.0,\"maxY\":" + maxY + ",\"maxZ\":" + maxZ + "}}]}");
    }

    private static List<?> room() { return (List<?>) Mod.staticCall(EW, "forRoom", ROOM); }

    private static String save() {
        try {
            Mod.staticCall(EW, "save");
            return "saved";
        } catch (Throwable t) {
            Throwable r = t;
            while (r.getCause() != null) r = r.getCause();
            return "threw " + r;
        }
    }

    static void layoutFile(LogicCase c) throws Exception {
        Path dir = (Path) Mod.staticCall(LAYOUTS, "directory");
        Path own = dir.resolve("tk 1225 own.json");
        Path copy = dir.resolve("tk 1225 copy.json");
        try {
            Files.writeString(own, layout("TERMINATOR"));
            Files.writeString(copy, layout("HYPERION"));
            Mod.staticCall(LAYOUTS, "load");
            Object store = Mod.staticCall(LAYOUTS, "getInstance");
            for (String[] want : new String[][]{{"tk 1225 own", "{0=TERMINATOR}"}, {"tk 1225 copy", "{0=HYPERION}"}}) {
                Object l = Mod.call(store, "get", want[0]);
                c.eq("the name of " + want[0], want[0], l == null ? null : Mod.call(l, "name"));
                c.eq("the slots of " + want[0], want[1], l == null ? null : String.valueOf(Mod.call(l, "entries")));
            }
            c.eq("the copy can be deleted", true, Mod.call(store, "delete", "tk 1225 copy"));
            c.check("its own file is gone", !Files.exists(copy), copy + " is still there");
            c.check("the other layout's file stays", Files.exists(own), own + " was deleted");
            c.check("the copy is off the list", Mod.call(store, "get", "tk 1225 copy") == null, "still listed");
            c.check("the other layout stays on it", Mod.call(store, "get", "tk 1225 own") != null, "gone from the list");
        } finally {
            Files.deleteIfExists(own);
            Files.deleteIfExists(copy);
            Mod.staticCall(LAYOUTS, "load");
        }
    }

    private static String layout(String item) {
        return "{\"version\": 1, \"name\": \"tk 1225 own\", \"slots\": {\"0\": \"" + item + "\"}}";
    }
}
