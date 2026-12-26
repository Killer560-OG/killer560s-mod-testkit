package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Mod branch bloodroom-door-1225 (killer560, 2026-12-25: "you already see the blood door, so you know exactly where the
 * blood room will be so you can fill it in early"). His run: blood door at (1,10) west of Lava Ravine, the chunk of tile
 * (0,10) never sent. Floors are {@code LiveMapFeature.testLoadFloor} text, 6x6.
 */
final class BloodRoom1225Cases {

    private static final String LMF = "livemap.LiveMapFeature";
    private static final String MI = "livemap.MapInference";
    private static final String MP = "livemap.MapPainter";
    private static final int TILE = 10 * 11; // (0,10), behind the door
    private static final int LAVA = 8 * 11 + 2;

    private static final String[] ROOMS = {"Lava Ravine|1x2|NORMAL", "Entrance|1x1|ENTRANCE", "Blood|1x1|BLOOD"};

    private BloodRoom1225Cases() {
    }

    /** Lava Ravine (2,8)-(2,10), the Entrance east of it, the blood door west of it; rows 8 and 10 as given. */
    private static String[] floor(String row8, String row10) {
        return new String[]{"", "", "", "", "", "", "", "", row8, "  =", row10};
    }

    private static String[] his(String tile) {
        return floor("  a", tile + "BaDb");
    }

    /** The map item's reading of the same floor, Lava Ravine and the Entrance opened. */
    private static final String[] ITEM = floor("  N", ".BNDE");

    private static void run(boolean funny, Runnable body) {
        Object cfg = Mod.cfg("livemap.LiveMapConfig");
        boolean wasFunny = (Boolean) Mod.call(cfg, "isFunnyMapRaw");
        boolean byType = (Boolean) Mod.call(cfg, "isColourByType");
        int labels = (Integer) Mod.call(cfg, "getRoomLabels");
        try {
            Mod.call(cfg, "setFunnyMap", funny);
            Mod.call(cfg, "setColourByType", true);
            Mod.call(cfg, "setRoomLabels", 3);
            Mod.staticCall(LMF, "testLoadMap", (Object) new String[0]);
            body.run();
        } finally {
            Mod.staticCall(LMF, "testLoadFloor", new String[0], new String[0]);
            Mod.staticCall(LMF, "testLoadMap", (Object) new String[0]);
            Mod.staticCall(MI, "testCurrent", (Object) null);
            Mod.call(cfg, "setFunnyMap", wasFunny);
            Mod.call(cfg, "setColourByType", byType);
            Mod.call(cfg, "setRoomLabels", labels);
        }
    }

    private static void load(String[] rows) {
        Mod.staticCall(LMF, "testLoadFloor", rows, ROOMS);
    }

    private static String inferred() {
        return (String) Mod.staticCall(MI, "testCurrent", "F7");
    }

    private static GuiGraphicsExtractor graphics(GuiRenderState state) {
        return new GuiGraphicsExtractor(Minecraft.getInstance(), state, -1, -1);
    }

    /** What the inference paints, on the HUD and the Interactive Map alike. */
    private static List<String> inferredFills() {
        GuiRenderState state = new GuiRenderState();
        Mod.staticCall(MI, "draw", graphics(state), Mod.cfg("livemap.LiveMapConfig"), 0f, 0f, 1f);
        return MapInfer1105Cases.fills(state);
    }

    private static String blood() {
        return String.format(java.util.Locale.ROOT, "#%08X", (Integer) Mod.call(Mod.cfg("livemap.LiveMapConfig"), "getColorBlood"));
    }

    /** The labels the HUD map writes, each "text@tileX,tileZ" by its center. */
    private static List<String> labels() {
        Mod.staticCall("livemap.LiveMapHudElement", "testPaint", graphics(new GuiRenderState()), 0, 0, -1);
        List<String> out = new ArrayList<>();
        for (Object label : (List<?>) Mod.field(MP, "LABEL_CACHE")) {
            out.add(String.join(" ", (String[]) Mod.call(label, "lines")) + "@"
                    + (int) ((Float) Mod.call(label, "cx") / 20) + "," + (int) ((Float) Mod.call(label, "cy") / 20));
        }
        return out;
    }

    private static List<String> bloodLabels() {
        return labels().stream().filter(s -> s.startsWith("Blood@")).toList();
    }

    private static int groupColor(int cell) {
        int gid = (Integer) Mod.staticCall(LMF, "groupIdAt", cell);
        List<?> groups = (List<?>) Mod.staticCall(LMF, "groupsView");
        return (Integer) Mod.staticCall(MP, "roomColor", groups.get(gid), Mod.cfg("livemap.LiveMapConfig"));
    }

    static void drawn(LogicCase c) {
        run(true, () -> {
            load(his("."));
            c.eq("Funny Map: the tile behind the blood door is the Blood Room", "Blood@0,10", inferred());
            c.eq("... painted as one tile in the Blood color", "[0,100-16,116" + blood() + "]", inferredFills().toString());
            c.eq("... and labeled Blood on the HUD map", "[Blood@0,5]", bloodLabels().toString());
            load(his("#"));
            c.eq("its chunk seen empty (not filled in yet): still drawn", "Blood@0,10", inferred());
            load(his("="));
            c.eq("the real room arrives unidentified: nothing inferred", "", inferred());
            c.eq("... and it is the Blood color itself", blood(), String.format(java.util.Locale.ROOT, "#%08X", groupColor(TILE)));
            load(his("c"));
            c.eq("identified: nothing inferred", "", inferred());
            c.eq("... no extra fill", "[]", inferredFills().toString());
            c.eq("... one Blood label, not two", "[Blood@0,5]", bloodLabels().toString());
        });
        run(false, () -> {
            load(his("."));
            Mod.staticCall(LMF, "testLoadMapColors", (Object) ITEM);
            c.eq("map item map: the Blood Room from the map item's door", "Blood@0,10", inferred());
            c.eq("... labeled Blood", "[Blood@0,5]", bloodLabels().toString());
            String guess = (String) Mod.staticCall("livemap.PredictedLayout", "testLive", "F7", true, 0, "");
            c.check("layout guess: that tile is known to be Blood", guess.contains("| known 0,5 BLOOD"), guess);
        });
    }

    static void unproven(LogicCase c) {
        run(true, () -> {
            load(floor("  a", "cBaDb"));
            c.eq("both sides of the blood door known: nothing inferred", "", inferred());
            load(floor("", ".B="));
            c.eq("neither side known (a lone unidentified dead end): nothing inferred", "", inferred());
            c.eq("... and nothing painted", "[]", inferredFills().toString());
            load(floor("  a", ".BaBb"));
            c.eq("two blood doors (a misread): nothing inferred", "", inferred());
        });
    }

    private static int lavaGroup() {
        return (Integer) Mod.staticCall(LMF, "groupIdAt", LAVA);
    }

    private static int preBlood() {
        Object layout = Mod.staticCall("livemap.DungeonLayout", "capture");
        return (Integer) Mod.staticCall("autosecret.AutoSecretFeature", "preBloodRoom", layout, new ArrayList<>());
    }

    static void preBloodRoom(LogicCase c) {
        run(true, () -> {
            load(his("."));
            c.eq("the Blood Room is unscanned", -1, (Integer) Mod.staticCall(LMF, "groupIdAt", TILE));
            inferred(); // puts the floor at F7
            c.check("Lava Ravine is a room", lavaGroup() >= 0, "group " + lavaGroup());
            c.eq("the room before blood is Lava Ravine all the same", lavaGroup(), preBlood());
            load(floor("", ".B="));
            c.eq("neither side known: no room before blood", -1, preBlood());
            load(his("c"));
            c.eq("the Blood Room scanned: still Lava Ravine", lavaGroup(), preBlood());
        });
    }

    static void rushPath(LogicCase c) {
        run(true, () -> {
            load(his("."));
            Object layout = Mod.staticCall("livemap.DungeonLayout", "capture");
            Map<?, ?> path = (Map<?, ?>) Mod.staticCall("bloodrush.BloodRushHelperFeature", "computeRushPath", layout, true);
            int entrance = (Integer) Mod.staticCall(LMF, "groupIdAt", 10 * 11 + 4);
            c.check("the path starts at the Entrance", entrance >= 0 && path.containsKey(entrance), path.keySet().toString());
            c.check("the path goes on to the room with the blood door, its far side unknown",
                    path.containsKey(lavaGroup()), "Lava Ravine is " + lavaGroup() + ", path " + path.keySet());
        });
    }

    static void longRoom(LogicCase c) {
        run(true, () -> {
            // An unidentified 1x2 room beside the blood door, on a calibrated map that shows it unopened.
            load(floor("  =", ".B="));
            // The map's separator in the gap is what joins two unidentified tiles.
            Mod.staticCall(LMF, "testLoadMap", (Object) new String[]{"", "", "", "", "", "", "", "", "  u", "  s", "..u"});
            List<?> groups = (List<?>) Mod.staticCall(LMF, "groupsView");
            Object room = groups.get(lavaGroup());
            c.check("it is one room of two tiles, unexplored", ((int[]) Mod.field(room, "tiles")).length == 2
                    && (Boolean) Mod.staticCall(MP, "unexplored", room), "tiles " + java.util.Arrays.toString((int[]) Mod.field(room, "tiles")));
            c.eq("a long room is never taken for the Blood Room", false, Mod.staticCall(MP, "unopenedBloodRoom", room));
            c.eq("... so the Blood Room is the other side", "Blood@0,10", inferred());
        });
    }
}
