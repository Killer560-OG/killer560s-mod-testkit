package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Mod noammmap-1216: the Dungeon Map in its NoammAddons theme, painted for one real floor and compared with numbers measured
 * off a reference picture of that look (rooms, joins, doors, colors, frame, own marker, room text). The Extra Info lines under
 * the map stay the mod's own and are not compared.
 */
final class NoammMap1216Cases {
    private static final String MAP = "livemap.LiveMapConfig";
    private static final String LMF = "livemap.LiveMapFeature";
    private static final String HUD = "livemap.LiveMapHudElement";
    private static final Path SHOTS = dev.testkit.gametest.Machine.logs("noammmap-shots");

    /** The reference picture: the frame's outer edge at x 0 / y 2, room tiles 61 px, 3.8125 px a map unit. */
    private static final float PPU = 3.8125f;
    private static final int[] X0 = {20, 96, 173, 249, 325, 401};
    private static final int[] Y0 = {22, 98, 175, 251, 327, 403};
    private static final int T = 61;
    /** Where the case paints that picture in its own screenshot. */
    private static final int DX = 8, DY = 0;

    // Measured off the reference. Rows top to bottom, columns left to right.
    /** Each room tile's fill; "-" a tile the reference had not drawn yet. */
    private static final String[] TILES = {
        "794600 e39be2 3d003d 3c2300 00ff00 7f4100",
        "794600 794600 794600 794600 794600 794600",
        "794600 3c2300 3c2300 3d003d 794600 3c2300",
        "590000 3c2300 3c2300 7f6400 3c2300 3c2300",
        "3c2300 3c2300 3c2300 3c2300 3c2300 3c2300",
        "- 3d003d 3c2300 3c2300 3c2300 3c2300",
    };
    /** The gap right of each tile: "." empty, J a room's own join, D a door with its first and last y. */
    private static final String[] HGAPS = {
        "D:794600:41:63 . D:3d003d:41:63 . .",
        ". J:794600 J:794600 D:794600:117:139 J:794600",
        ". J:3c2300 . D:3d003d:194:215 .",
        ". J:3c2300 . D:7f6400:270:291 D:3c2300:270:291",
        "J:3c2300 D:3c2300:346:368 D:3c2300:346:368 D:3c2300:346:368 D:3c2300:346:368",
        ". . J:3c2300 J:3c2300 J:3c2300",
    };
    /** The gap under each tile, a door with its first and last x. */
    private static final String[] VGAPS = {
        "J:794600 D:794600:115:137 . D:3c2300:268:289 D:00ff00:344:366 D:7f4100:420:442",
        "J:794600 . D:3c2300:192:213 . J:794600 .",
        "D:b20000:39:61 J:3c2300 J:3c2300 . D:3c2300:344:366 J:3c2300",
        ". . . . . D:3c2300:420:442",
        "J:3c2300 D:3d003d:115:137 . . . D:3c2300:420:442",
    };
    /** Each tile's left, top, right and bottom edge pixel; -1 on a side its own room carries on. */
    private static final String[] EDGES = {
        "20,22,80,-1 96,22,156,82 173,22,232,82 249,22,309,82 325,22,385,82 401,22,461,82",
        "20,-1,80,-1 96,98,-1,158 -1,98,-1,158 -1,98,309,158 325,98,-1,-1 -1,98,461,158",
        "20,-1,80,234 96,175,-1,-1 -1,175,232,-1 249,175,309,234 325,-1,385,234 401,175,461,-1",
        "20,251,80,311 96,-1,-1,311 -1,-1,232,311 249,251,309,311 325,251,385,311 401,-1,461,311",
        "20,327,-1,-1 -1,327,156,387 173,327,232,387 249,327,309,387 325,327,385,387 401,327,461,387",
        "- 96,403,156,463 173,403,-1,463 -1,403,-1,463 -1,403,-1,463 -1,403,461,463",
    };
    /** Room text: name | first and last tile (col,row) | the bright text's box | W white (opened) or G gray (unexplored). */
    private static final String[] TEXT = {
        "Catwalk|0,0,0,2|20,114,78,140|W",
        "Water Board|2,0,2,0|174,36,229,65|G",
        "Tomioka|3,0,3,0|249,46,307,56|G",
        "Old Trap|5,0,5,0|408,27,451,75|G",
        "Red Blue|1,1,3,1|183,103,220,151|W",
        "Melon|4,1,5,1|368,112,416,142|W",
        "Museum|1,2,2,3|131,226,196,256|G",
        "Quiz|3,2,3,2|258,196,297,209|G",
        "Pressure Plates|5,2,5,3|396,223,464,260|G",
        "Blood|0,3,0,3|25,273,74,285|G",
        "King Midas|3,3,3,3|252,264,303,293|G",
        "Dome|4,3,4,3|332,264,375,294|G",
        "Market|0,4,1,4|55,340,119,370|G",
        "Redstone Key|2,4,2,4|168,337,235,374|G",
        "Arrow Trap|3,4,3,4|251,331,305,379|G",
        "Silver Sword|4,4,4,4|326,331,382,379|G",
        "Temple|5,4,5,4|401,341,459,370|G",
        "Creeper Beams|1,5,1,5|96,420,156,443|G",
        "Waterfall|2,5,5,5|273,416,358,447|G",
    };
    /** The reference's own marker in the Fairy tile: pixels that are not the tile's pink, and the black ones of them. */
    private static final int MARKER_PIXELS = 562, MARKER_BLACK = 289;

    /** That floor as the world scan leaves it: letters are rooms, = joins, D doors, E the Entrance door, B the Blood door. */
    private static final String[] FLOOR = {
        "aDb.cDd.e.f",
        "=.D...D.E.D",
        "a.g=g=gDh=h",
        "=...D...=..",
        "a.i=i.jDh.k",
        "B.===...D.=",
        "l.i=i.mDnDk",
        "..........D",
        "o=oDpDqDrDs",
        "=.D.......D",
        "o.t.u=u=u=u",
    };
    private static final String[] ROOMS = {"Catwalk|1x3|NORMAL|6", "Fairy|1x1|FAIRY", "Water Board|1x1|PUZZLE", "Tomioka|1x1|NORMAL",
        "Entrance|1x1|ENTRANCE", "Old Trap|1x1|TRAP|4", "Red Blue|1x3|NORMAL|4", "Melon|L|NORMAL|7", "Museum|2x2|NORMAL|5",
        "Quiz|1x1|PUZZLE", "Pressure Plates|1x2|NORMAL|6", "Blood|1x1|BLOOD", "King Midas|1x1|CHAMPION", "Dome|1x1|NORMAL|2",
        "Market|L|NORMAL|5", "Redstone Key|1x1|NORMAL|3", "Arrow Trap|1x1|NORMAL|1", "Silver Sword|1x1|NORMAL|1",
        "Temple|1x1|NORMAL|3", "Creeper Beams|1x1|PUZZLE", "Waterfall|1x4|NORMAL|8"};
    /** The rooms the reference shows opened and cleared (white names): Catwalk, Fairy, Entrance, Red Blue, Melon. */
    private static final String OPENED = "abegh";

    private static final int[] BASE = {0x794600, 0x00ff00, 0xe39be2, 0x7b007b, 0xff8200, 0xffc800, 0xb20000};

    private NoammMap1216Cases() {
    }

    static void exact(UiCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Funny Map is cheat-only, skipped");
            return;
        }
        Map<Path, byte[]> saved = DungeonB2Cases.snapshotConfig(c, MAP);
        try {
            Method paint = Mod.cls(HUD).getDeclaredMethod("testPaint", GuiGraphicsExtractor.class, int.class, int.class, int.class);
            paint.setAccessible(true);
            int[] win = c.onClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight()});
            c.check(win[0] >= DX + 470 && win[1] >= DY + 470, "the window is " + win[0] + "x" + win[1] + ", too small for the picture");
            String groups = c.onClient(mc -> {
                Object cfg = Mod.cfg(MAP);
                Mod.call(cfg, "setMapThemeName", "NOAMM");
                Mod.call(cfg, "setFunnyMap", true);
                Mod.call(cfg, "setRoomLabels", 4);
                Mod.call(cfg, "setTextShadow", true);
                Mod.call(cfg, "setDarkenUnopened", 0f);
                // Map Text Scale at its lowest is that map's text size.
                Mod.call(cfg, "setFontScale", 0.5f);
                Mod.call(cfg, "setIconScale", 1f);
                Mod.staticCall(LMF, "testLoadFloor", FLOOR, ROOMS);
                return (String) Mod.staticCall(LMF, "testLoadMap", (Object) cells());
            });
            c.note("floor: " + groups);
            int roomPx = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(MAP), "getRoomPx"));
            ChromaWaveCases.Canvas canvas = c.onClient(mc -> {
                ChromaWaveCases.Canvas s = new ChromaWaveCases.Canvas((g, scr) -> {
                    float gs = (float) mc.getWindow().getWidth() / scr.width;
                    // The HUD draws roomPx/16 screen units a map unit; the frame's outer edge sits 0.75 units inside its box.
                    float k = PPU / gs / (roomPx / 16f);
                    g.pose().pushMatrix();
                    g.pose().translate((DX - 0.75f * PPU) / gs, (DY + 2 - 0.75f * PPU) / gs);
                    g.pose().scale(k, k);
                    try {
                        paint.invoke(null, g, 0, 0, 2);
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                    g.pose().popMatrix();
                });
                McCompat.setScreen(mc, s);
                return s;
            });
            c.ticks(8);
            c.check(c.onClient(mc -> McCompat.screen(mc) == canvas), "the test canvas is open");
            String name = c.name() + "-ours";
            Path taken = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(name));
            dev.testkit.harness.Report.screenshot(name, taken);
            try {
                Files.createDirectories(SHOTS);
                Files.copy(taken, SHOTS.resolve(name + ".png"), StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception e) {
                c.note("could not copy " + name + " to " + SHOTS + ": " + e);
            }
            Shot s = new Shot(javax.imageio.ImageIO.read(taken.toFile()));
            c.note("screenshot " + s.img.getWidth() + "x" + s.img.getHeight() + " -> " + SHOTS.resolve(name + ".png"));

            List<String> bad = new ArrayList<>();
            int compared = geometry(s, bad);
            c.note("tiles, joins, doors and edges compared: " + compared + ", off: " + bad.size());
            c.check(compared >= 150, "only " + compared + " geometry values were compared");
            c.check(bad.isEmpty(), bad.size() + " geometry values differ from the reference: " + head(bad));

            List<String> textBad = new ArrayList<>();
            int texts = text(s, textBad, c);
            c.check(texts == TEXT.length, "room text found in " + texts + " of " + TEXT.length + " rooms");
            c.check(textBad.isEmpty(), textBad.size() + " room texts sit or look different: " + head(textBad));

            // The frame: a line one pixel thick at the picture's edge, the rooms 20 px in (the EDGES table).
            c.check(s.px(0, 300) == 0xFFFFFF && s.px(-1, 300) != 0xFFFFFF && s.px(1, 300) != 0xFFFFFF,
                    "left frame line: " + hex(s.px(-1, 300)) + " " + hex(s.px(0, 300)) + " " + hex(s.px(1, 300)) + ", want one white pixel at 0");
            c.check(s.px(240, 2) == 0xFFFFFF && s.px(240, 1) != 0xFFFFFF && s.px(240, 3) != 0xFFFFFF,
                    "top frame line: " + hex(s.px(240, 1)) + " " + hex(s.px(240, 2)) + " " + hex(s.px(240, 3)) + ", want one white pixel at 2");
            float[] frame = c.onClient(mc -> (float[]) Mod.staticCall(HUD, "testFrame"));
            c.check(frame[2] == 0.75f && frame[3] == 0.25f, "frame inset " + frame[2] + " and line " + frame[3] + ", want 0.75 and 0.25");

            // His own marker: the vanilla map pointer in green with a black edge, the reference's size.
            int non = 0, black = 0, green = 0;
            for (int y = Y0[0]; y < Y0[0] + T; y++) {
                for (int x = X0[1]; x < X0[1] + T; x++) {
                    int v = s.px(x, y);
                    non += v != 0xE39BE2 ? 1 : 0;
                    black += v == 0 ? 1 : 0;
                    green += v >= 0 && (v & 0xFF00FF) == 0 && (v >> 8) >= 0xB0 ? 1 : 0;
                }
            }
            float pointer = c.onClient(mc -> ((Number) Mod.staticCall("livemap.MapPainter", "lastSelfPointer")).floatValue());
            c.note("own marker: " + non + " px (" + black + " black, " + green + " green), reference " + MARKER_PIXELS + " ("
                    + MARKER_BLACK + " black); drawn " + pointer + " units");
            c.check(pointer > 0, "the pointer marker was never drawn");
            c.check(Math.abs(non - MARKER_PIXELS) <= MARKER_PIXELS * 0.12 && Math.abs(black - MARKER_BLACK) <= MARKER_BLACK * 0.15
                    && green > 150, "own marker is " + non + " px, " + black + " black, " + green + " green; the reference "
                    + MARKER_PIXELS + " px, " + MARKER_BLACK + " black, green inside");
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.staticCall(LMF, "testLoadFloor", new String[0], new String[0]);
                Mod.staticCall(LMF, "testLoadMap", (Object) new String[0]);
                return null;
            });
            DungeonB2Cases.restoreConfig(c, saved, MAP);
        }
    }

    /** The map item's reading for {@link #FLOOR}: opened or unexplored room tiles, joins and doors. */
    private static String[] cells() {
        String[] out = new String[FLOOR.length];
        for (int z = 0; z < FLOOR.length; z++) {
            StringBuilder sb = new StringBuilder();
            for (char ch : FLOOR[z].toCharArray()) {
                sb.append(ch >= 'a' && ch <= 'z' ? (OPENED.indexOf(ch) >= 0 ? 'c' : 'u')
                        : ch == '=' ? 's' : ch == 'D' || ch == 'B' || ch == 'E' ? 'd' : '.');
            }
            out[z] = sb.toString();
        }
        return out;
    }

    private static String head(List<String> list) {
        return String.join("; ", list.subList(0, Math.min(14, list.size())));
    }

    private static String hex(int v) {
        return v < 0 ? "none" : String.format("%06x", v);
    }

    /** The screenshot read at the reference's coordinates. */
    private record Shot(BufferedImage img) {
        int px(int x, int y) {
            x += DX;
            y += DY;
            return x < 0 || y < 0 || x >= img.getWidth() || y >= img.getHeight() ? -1 : img.getRGB(x, y) & 0xFFFFFF;
        }

        /** The last coordinate still {@code color}, walking from (x, y) by (sx, sy). */
        int run(int x, int y, int sx, int sy, int color) {
            while (px(x + sx, y + sy) == color) {
                x += sx;
                y += sy;
            }
            return sx != 0 ? x : y;
        }
    }

    private static boolean palette(int v) {
        for (int b : BASE) {
            if (v == b || v == ((b >> 1) & 0x7F7F7F)) {
                return true;
            }
        }
        return false;
    }

    /** Four points just inside the tile's corners, clear of its text: top left, top right, bottom left, bottom right. */
    private static int[][] corners(int col, int row) {
        int x0 = X0[col], y0 = Y0[row], x1 = x0 + T - 1, y1 = y0 + T - 1;
        return new int[][]{{x0 + 3, y0 + 3}, {x1 - 3, y0 + 3}, {x0 + 3, y1 - 3}, {x1 - 3, y1 - 3}};
    }

    private static int tile(Shot s, int col, int row) {
        int[][] k = corners(col, row);
        for (int i = 0; i < 4; i++) {
            int v = s.px(k[i][0], k[i][1]);
            int same = 0;
            for (int[] p : k) {
                same += s.px(p[0], p[1]) == v ? 1 : 0;
            }
            if (palette(v) && same >= 2) {
                return v;
            }
        }
        return -1;
    }

    /** The gap right of (horiz) or under a tile, in the tables' format. */
    private static String gap(Shot s, int col, int row, boolean horiz) {
        int g = (horiz ? X0[col] : Y0[row]) + T + 7;
        int along = horiz ? Y0[row] : X0[col];
        for (int off : new int[]{3, T - 4}) {
            int v = horiz ? s.px(g, along + off) : s.px(along + off, g);
            if (palette(v)) {
                return "J:" + hex(v);
            }
        }
        int mx = horiz ? g : along + 30, my = horiz ? along + 30 : g;
        int m = s.px(mx, my);
        if (!palette(m)) {
            return ".";
        }
        return "D:" + hex(m) + ":" + s.run(mx, my, horiz ? 0 : -1, horiz ? -1 : 0, m) + ":" + s.run(mx, my, horiz ? 0 : 1, horiz ? 1 : 0, m);
    }

    private static int edge(Shot s, int color, int[] a, int[] b, int sx, int sy) {
        for (int[] p : new int[][]{a, b}) {
            if (s.px(p[0], p[1]) == color) {
                return s.run(p[0], p[1], sx, sy, color);
            }
        }
        return -9;
    }

    /** Compares every tile, gap and edge with the tables; returns how many values were compared. */
    private static int geometry(Shot s, List<String> bad) {
        int n = 0;
        String[][] hg = new String[6][5];
        String[][] vg = new String[5][6];
        for (int r = 0; r < 6; r++) {
            for (int col = 0; col < 5; col++) {
                hg[r][col] = gap(s, col, r, true);
                n += gapCheck("gap right of tile " + col + "," + r, HGAPS[r].split(" ")[col], hg[r][col], bad);
            }
        }
        for (int r = 0; r < 5; r++) {
            for (int col = 0; col < 6; col++) {
                vg[r][col] = gap(s, col, r, false);
                n += gapCheck("gap under tile " + col + "," + r, VGAPS[r].split(" ")[col], vg[r][col], bad);
            }
        }
        for (int r = 0; r < 6; r++) {
            String[] wantTiles = TILES[r].split(" ");
            String[] wantEdges = EDGES[r].split(" ");
            for (int col = 0; col < 6; col++) {
                if (wantTiles[col].equals("-")) {
                    continue;
                }
                int v = tile(s, col, r);
                n++;
                if (!hex(v).equals(wantTiles[col])) {
                    bad.add("tile " + col + "," + r + " is " + hex(v) + ", reference " + wantTiles[col]);
                    continue;
                }
                int[][] k = corners(col, r);
                int[] got = {
                    col > 0 && hg[r][col - 1].startsWith("J") ? -1 : edge(s, v, k[0], k[2], -1, 0),
                    r > 0 && vg[r - 1][col].startsWith("J") ? -1 : edge(s, v, k[0], k[1], 0, -1),
                    col < 5 && hg[r][col].startsWith("J") ? -1 : edge(s, v, k[1], k[3], 1, 0),
                    r < 5 && vg[r][col].startsWith("J") ? -1 : edge(s, v, k[2], k[3], 0, 1)};
                String[] want = wantEdges[col].split(",");
                for (int i = 0; i < 4; i++) {
                    int w = Integer.parseInt(want[i]);
                    n++;
                    if (w < 0 ? got[i] != w : Math.abs(got[i] - w) > 1) {
                        bad.add("tile " + col + "," + r + " " + "left,top,right,bottom".split(",")[i] + " edge at " + got[i] + ", reference " + w);
                    }
                }
            }
        }
        return n;
    }

    private static int gapCheck(String what, String want, String got, List<String> bad) {
        String[] w = want.split(":");
        String[] g = got.split(":");
        // The Blood door is the door color only while it stands; the test world has no door block there.
        boolean bloodOpen = w.length == 4 && w[1].equals("b20000") && g.length == 4 && g[1].equals("590000");
        boolean same = w.length == g.length && w[0].equals(g[0]) && (w.length < 2 || w[1].equals(g[1]) || bloodOpen);
        for (int i = 2; same && i < w.length; i++) {
            same = Math.abs(Integer.parseInt(w[i]) - Integer.parseInt(g[i])) <= 1;
        }
        if (!same) {
            bad.add(what + " is " + got + ", reference " + want);
        }
        return 1;
    }

    /** Room text: found in every room, in the reference's color, its box centered where the reference's is (3 px; the
     *  reference used a font pack, so widths differ) and as tall (5 px). Returns the rooms with text. */
    private static int text(Shot s, List<String> bad, UiCase c) {
        int found = 0;
        StringBuilder all = new StringBuilder();
        for (String row : TEXT) {
            String[] p = row.split("\\|");
            int[] t = ints(p[1]);
            int[] want = ints(p[2]);
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1, white = 0, gray = 0, old = 0;
            for (int y = Y0[t[1]] - 6; y < Y0[t[3]] + T + 6; y++) {
                for (int x = X0[t[0]] - 6; x < X0[t[2]] + T + 6; x++) {
                    int v = s.px(x, y);
                    old += v == 0x707070 ? 1 : 0;
                    if (v < 0 || Math.min(v >> 16, Math.min((v >> 8) & 255, v & 255)) < 0x70) {
                        continue;
                    }
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                    white += v == 0xFFFFFF ? 1 : 0;
                    gray += v == 0xAAAAAA ? 1 : 0;
                }
            }
            if (maxX < 0) {
                bad.add(p[0] + " has no text" + (old > 0 ? " (old gray 707070 found)" : ""));
                continue;
            }
            found++;
            all.append(p[0]).append(' ').append(minX).append(',').append(minY).append(',').append(maxX).append(',').append(maxY).append("; ");
            String kind = white > gray ? "W" : "G";
            float dx = (minX + maxX - want[0] - want[2]) / 2f, dy = (minY + maxY - want[1] - want[3]) / 2f;
            int dh = (maxY - minY) - (want[3] - want[1]);
            if (!kind.equals(p[3]) || Math.abs(dx) > 3 || Math.abs(dy) > 3 || Math.abs(dh) > 5) {
                bad.add(p[0] + " text " + kind + " box " + minX + "," + minY + "," + maxX + "," + maxY + ", reference " + p[3] + " " + p[2]);
            }
        }
        c.note("text boxes: " + all);
        return found;
    }

    private static int[] ints(String csv) {
        String[] p = csv.split(",");
        int[] out = new int[p.length];
        for (int i = 0; i < p.length; i++) {
            out[i] = Integer.parseInt(p[i]);
        }
        return out;
    }
}
