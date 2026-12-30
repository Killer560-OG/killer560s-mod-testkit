package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.logic.LayoutGuess1222Cases;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * 1222-sim-layout-guess-hud (map-predictor-1222): Predict Unseen Rooms on the real Dungeon Map HUD. A sim floor with the
 * rooms of his picture and, in slot 9, a Hypixel-style map item painted as his picture; the map reader, the worker thread,
 * the tick and the HUD's draw cache are the real ones.
 *
 * <ul>
 *   <li>off: no guess is drawn, and Special Room Guess splits the bottom right "?" room into three equal strips;</li>
 *   <li>on: every hidden room is drawn in a lightly dimmed type color, no opened room is painted over and nothing lies
 *       outside the map; the bottom right room is split by how likely each kind is, Special Room Guess's equal strips gone;</li>
 *   <li>200 more ticks of the same map: nothing is worked out again and the draw cache never replays an old picture;</li>
 *   <li>the item shows that room opened: it is the real puzzle room, at full color.</li>
 * </ul>
 * <ul>
 *   <li>mapguess-whole-1226, mapguess-doors-1226: the guess is one floor. Hidden tiles are joined into big rooms, every
 *       hidden tile is in exactly one guessed room, fainter doors are painted between them (also with Stream Safe on; the sim's
 *       Interactive Map shows the whole floor instead), and opening one room leaves at least half of the drawn rooms as they were.</li>
 * </ul>
 * A screenshot of each map is kept for a look by eye, one of them with about half the floor opened.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimLayoutGuess1222Tests implements FabricClientGameTest {

    static final String CASE = "1222-sim-layout-guess-hud";
    private static final String PL = "livemap.PredictedLayout";
    private static final String MAP = "livemap.LiveMapConfig";
    private static final String PCFG = "livemap.predict.PredictiveRoomsConfig";
    private static final String CACHE = "livemap.MapDrawCache";
    private static final String GEN = "roomsim.SimFloorGen";
    private static final int CORNER = 120;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(CASE)) {
            return;
        }
        LogTap.install();
        if (!loadRooms(ctx)) {
            Scenario.skipped(CASE, "needs real room captures and room database");
            return;
        }
        List<AutoCloseable> restore = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        int[] window = ctx.computeOnClient(mc -> new int[]{mc.getWindow().getScreenWidth(), mc.getWindow().getScreenHeight()});
        try {
            ctx.getInput().resizeWindow(1280, 720);
            ctx.runOnClient(mc -> {
                int scale = mc.options.guiScale().get();
                restore.add(0, () -> mc.options.guiScale().set(scale));
                mc.options.guiScale().set(4);
                restore.add(0, Mod.with("hud.HudConfig", "AutoScale", false));
                restore.add(0, Mod.with("mapping.MappingConfig", "ExtraInfoEnabled", false));
                restore.add(0, Mod.with("autopuzzles.AutoPuzzlesConfig", "AutoPuzzlesMasterEnabled", false));
                restore.add(0, Mod.with(MAP, "Enabled", true));
                restore.add(0, Mod.with(MAP, "RoomLabels", 1));
                restore.add(0, Mod.with(MAP, "ColourByType", true));
                restore.add(0, Mod.with(MAP, "FunnyMap", false));
                restore.add(0, Mod.with(PCFG, "Enabled", false)); // the rooms built here are not all the picture's
                restore.add(0, Mod.with(PCFG, "SpecialGuess", true));
                restore.add(0, Mod.with(PCFG, "LayoutGuess", false));
                restore.add(0, LayoutGuess1222Cases.puzzles(2)::run);
            });
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
                Mod.staticCall(CACHE, "setVerify", false);
                for (AutoCloseable r : restore) {
                    try {
                        r.close();
                    } catch (Exception e) {
                        println("restore failed: " + e);
                    }
                }
            });
            ctx.getInput().resizeWindow(window[0], window[1]);
            SimAutoClearSpeedTests.leave(ctx);
        }
        println(failures.isEmpty() ? "PASS" : "FAIL: " + String.join("; ", failures));
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        boolean read = scene(ctx);
        println("map item read: " + read + ", floor " + ctx.computeOnClient(mc -> Mod.staticCall("secrets.DungeonState", "getFloor")));
        int[] corner = square(ctx, 5, 5);

        // ---- off ----
        List<int[]> off = fills(ctx);
        int[] entrance = square(ctx, 4, 5);
        if (!read || !filled(off, entrance, typeColor(ctx, "ENTRANCE"))) {
            failures.add("the painted map is not on the HUD: no Entrance at " + Arrays.toString(entrance) + ": " + show(on(off, entrance)));
            return;
        }
        List<int[]> equal = strips(off, corner);
        println("off: " + off.size() + " fill(s), the corner's strips " + show(equal));
        if (off.stream().anyMatch(f -> !inside(f, corner) && SimPredictLook1227Tests.dimmedType(ctx, f[4]))) {
            failures.add("a guess is drawn with the switch off");
        }
        if (equal.size() != 3 || width(equal.get(2)) - width(equal.get(0)) > 2 || width(equal.get(0)) - width(equal.get(2)) > 2) {
            failures.add("Special Room Guess does not split the corner into three equal strips with the switch off: " + show(equal));
        }
        screenshot(ctx, "off");

        // ---- on ----
        ctx.runOnClient(mc -> Mod.set(PCFG, "setLayoutGuess", true));
        int waited = 0;
        while (waited < 200 && !ctx.computeOnClient(mc -> (Boolean) Mod.call(Mod.staticCall(PL, "current"), "any"))) {
            ctx.waitTicks(1);
            waited++;
        }
        ctx.waitTicks(5);
        List<int[]> guessed = fills(ctx);
        List<String> kinds = ctx.computeOnClient(mc -> LayoutGuess1222Cases.kinds(Mod.staticCall(PL, "current")));
        String likeliest = ctx.computeOnClient(mc -> (String) Mod.call(Mod.staticCall(PL, "current"), "type", CORNER));
        List<int[]> split = strips(guessed, corner);
        println("on: the guess came after " + waited + " tick(s); the corner is " + likeliest + " of " + kinds + ", its strips "
                + show(split));
        int drawn = 0;
        for (int row = 0; row < 6; row++) {
            for (int col = 0; col < 6; col++) {
                int idx = row * 2 * 11 + col * 2;
                boolean hidden = ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(PL, "drawsAt", idx));
                boolean dim = on(guessed, square(ctx, col, row)).stream().anyMatch(f -> SimPredictLook1227Tests.dimmedType(ctx, f[4])
                        && inside(f, square(ctx, 0, 0)[0], square(ctx, 0, 0)[1], corner[2], corner[3]) && width(f) > 8);
                drawn += hidden ? 1 : 0;
                if (hidden && !dim) {
                    failures.add("tile " + col + "," + row + " is guessed but not drawn dimmed");
                }
            }
        }
        println("on: " + drawn + " tile(s) drawn as guesses");
        if (drawn < 20) {
            failures.add("only " + drawn + " hidden tiles are drawn as guesses after " + waited + " ticks");
        }
        int[] first = square(ctx, 0, 0);
        for (int[] f : guessed) {
            if (SimPredictLook1227Tests.dimmedType(ctx, f[4]) && (f[0] < first[0] || f[1] < first[1] || f[2] > corner[2] || f[3] > corner[3])) {
                failures.add("a guess is drawn outside the map: " + show(List.of(f)));
            }
        }
        boolean joined = split.size() == kinds.size() && kinds.size() > 1;
        int left = corner[0];
        int widest = 0;
        for (int i = 0; joined && i < split.size(); i++) {
            joined = split.get(i)[0] == left;
            left = split.get(i)[2];
            widest = Math.max(widest, width(split.get(i)));
        }
        if (!joined || left != corner[2] || width(split.get(kinds.indexOf(likeliest))) != widest) {
            failures.add("the corner is not split into " + kinds + ", the likeliest (" + likeliest + ") the widest: " + show(split));
        }
        screenshot(ctx, "on");
        // what is painted first, the test hook after, so a jar without it still fails on its drawing
        whole(ctx, failures, guessed);
        elsewhere(ctx, failures);
        String plan = plan(ctx);
        tiles(ctx, failures, plan);

        // ---- the same map for 200 ticks ----
        int computes = ctx.computeOnClient(mc -> {
            Mod.staticCall(CACHE, "resetStats");
            Mod.staticCall(CACHE, "setVerify", true);
            return (Integer) Mod.staticCall(PL, "testComputes");
        });
        ctx.waitTicks(200);
        int after = ctx.computeOnClient(mc -> (Integer) Mod.staticCall(PL, "testComputes"));
        long[] stats = ctx.computeOnClient(mc -> {
            Mod.staticCall(CACHE, "setVerify", false);
            return (long[]) Mod.staticCall(CACHE, "stats");
        });
        println("200 ticks of the same map: worked out " + (after - computes) + " time(s); draw cache hits, builds, verified, "
                + "same-tick and old pictures " + Arrays.toString(stats));
        if (after != computes) {
            failures.add("the guess was worked out " + (after - computes) + " more time(s) while the map stayed the same");
        }
        if (!show(fills(ctx)).equals(show(guessed))) {
            failures.add("the drawing changed while the map stayed the same");
        }
        if (stats[2] < 50 || stats[4] != 0) {
            failures.add("the draw cache replayed an old picture or was not checked: " + Arrays.toString(stats) + " "
                    + ctx.computeOnClient(mc -> Mod.staticCall(CACHE, "lastMismatch")));
        }

        // ---- the map shows the corner ----
        showMap(ctx, LayoutGuess1222Cases.OPENED);
        ctx.waitTicks(40);
        List<int[]> opened = fills(ctx);
        println("opened: the corner " + show(on(opened, corner)));
        if (!filled(opened, corner, typeColor(ctx, "PUZZLE"))
                || on(opened, corner).stream().anyMatch(f -> inside(f, corner) && SimPredictLook1227Tests.dimmedType(ctx, f[4]))) {
            failures.add("the opened corner is not drawn as the real puzzle room at full color: " + show(on(opened, corner)));
        }
        screenshot(ctx, "opened");
        String next = plan(ctx);
        List<String> before = rooms(plan).stream().filter(r -> !hidden(r).contains(35)).toList();
        long kept = before.stream().filter(rooms(next)::contains).count();
        println("opened: " + kept + " of " + before.size() + " guessed rooms stayed as drawn");
        if (before.isEmpty() || kept * 2 < before.size()) {
            failures.add("opening one room redrew the guess: only " + kept + " of " + before.size() + " rooms stayed");
        }

        // ---- about half the floor ----
        showMap(ctx, HALF);
        ctx.waitTicks(60);
        String half = plan(ctx);
        println("half: " + half);
        if (rooms(half).isEmpty()) {
            failures.add("no guess with half the floor opened");
        }
        screenshot(ctx, "half");
    }

    /** His picture some rooms further on. */
    static final String[] HALF = {
            ". . . . . .",
            "           ",
            ". . ? . . .",
            "    W     #",
            ". ?DN . .#P",
            "    W # # D",
            ". .#N=N#N=N",
            "    === ===",
            ". .#N=NWN=N",
            "    D # E D",
            ". . ? .#E#P"};

    private static String plan(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (String) Mod.staticCall(PL, "testPlan"));
    }

    /** The guessed rooms of {@code testPlan}'s answer, without the doors. */
    private static List<String> rooms(String plan) {
        return Arrays.stream(plan.split(";")).filter(p -> !p.isEmpty() && !p.startsWith("door ")).toList();
    }

    /** A room's tiles, numbered row by row in sixes. */
    private static List<Integer> hidden(String room) {
        return Arrays.stream(room.substring(room.lastIndexOf(' ') + 1).split("\\+")).map(Integer::parseInt).toList();
    }

    private static long doors(ClientGameTestContext ctx, List<int[]> fills) {
        return fills.stream().filter(f -> SimPredictLook1227Tests.guessedDoor(ctx, f)).count();
    }

    /** The drawn guess is one floor: hidden tiles joined, doors between them, each hidden tile in one room. */
    private static void whole(ClientGameTestContext ctx, List<String> failures, List<int[]> fills) {
        int joins = 0;
        for (int row = 0; row < 6; row++) {
            for (int col = 0; col < 6; col++) {
                int idx = row * 2 * 11 + col * 2;
                for (int south = 0; south < 2; south++) {
                    if ((south == 0 ? col : row) == 5) {
                        continue;
                    }
                    int other = idx + (south == 0 ? 2 : 22);
                    if (!ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(PL, "drawsAt", idx)
                            && (Boolean) Mod.staticCall(PL, "drawsAt", other))) {
                        continue;
                    }
                    int[] a = square(ctx, col, row);
                    int[] b = square(ctx, col + 1 - south, row + south);
                    // one fill the whole side long, between the two squares
                    int[] gap = south == 0 ? new int[]{a[2], a[1], b[0], a[3]} : new int[]{a[0], a[3], a[2], b[1]};
                    joins += on(fills, gap).stream().anyMatch(f -> f[0] <= gap[0] && f[1] <= gap[1] && f[2] >= gap[2]
                            && f[3] >= gap[3] && f[0] >= a[0] && f[1] >= a[1] && f[2] <= b[2] && f[3] <= b[3]) ? 1 : 0;
                }
            }
        }
        long doors = doors(ctx, fills);
        println("whole floor: " + joins + " join(s) between hidden tiles, " + doors + " guessed door(s)");
        if (joins < 6) {
            failures.add("the hidden tiles are not joined into rooms: " + joins + " join(s) drawn");
        }
        if (doors < 8) {
            failures.add("only " + doors + " guessed door(s) drawn");
        }
    }

    /** Every hidden tile is in exactly one guessed room. */
    private static void tiles(ClientGameTestContext ctx, List<String> failures, String plan) {
        List<Integer> tiles = rooms(plan).stream().flatMap(r -> hidden(r).stream()).toList();
        println("guessed rooms: " + plan);
        if (tiles.size() != new TreeSet<>(tiles).size()) {
            failures.add("two guessed rooms share a tile: " + plan);
        }
        for (int t = 0; t < 36; t++) {
            int idx = t / 6 * 2 * 11 + t % 6 * 2;
            if (ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(PL, "drawsAt", idx)) && !tiles.contains(t)) {
                failures.add("hidden tile " + t + " is in no guessed room");
            }
        }
    }

    /** The map with Stream Safe on (the game's own copy) draws it; the sim's Interactive Map shows the whole floor, so no guess. */
    private static void elsewhere(ClientGameTestContext ctx, List<String> failures) {
        List<int[]> safe = ctx.computeOnClient(mc -> {
            // the map's own Stream Safe switch acts only under the card's Only Certain Features
            boolean only = (Boolean) Mod.staticCall("streamer.StreamerMode", "streamSafeOnly");
            try (AutoCloseable funny = Mod.with(MAP, "FunnyMap", true); AutoCloseable stream = Mod.with(MAP, "StreamSafe", true)) {
                Mod.staticCall("streamer.StreamerMode", "setStreamSafeOnly", true);
                return SimMapItemTests.extract(mc);
            } catch (Exception e) {
                throw new AssertionError("Stream Safe draw failed", e);
            } finally {
                Mod.staticCall("streamer.StreamerMode", "setStreamSafeOnly", only);
            }
        });
        ctx.runOnClient(mc -> {
            try {
                McCompat.setScreen(mc, (Screen) Mod.cls("livemap.InteractiveMapScreen").getConstructor(boolean.class)
                        .newInstance(false));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("cannot open the Interactive Map", e);
            }
        });
        ctx.waitTicks(5);
        List<int[]> screen = ctx.computeOnClient(mc -> {
            GuiRenderState state = new GuiRenderState();
            McCompat.screen(mc).extractRenderState(new GuiGraphicsExtractor(mc, state, -1, -1), -1, -1, 0f);
            return SimMapItemTests.quads(state);
        });
        screenshot(ctx, "interactive");
        // the same screen without the switch: a real door the map darkens reads like a guessed one, so only a difference counts
        ctx.runOnClient(mc -> Mod.set(PCFG, "setLayoutGuess", false));
        ctx.waitTicks(5);
        List<int[]> plain = ctx.computeOnClient(mc -> {
            GuiRenderState state = new GuiRenderState();
            McCompat.screen(mc).extractRenderState(new GuiGraphicsExtractor(mc, state, -1, -1), -1, -1, 0f);
            return SimMapItemTests.quads(state);
        });
        ctx.runOnClient(mc -> Mod.set(PCFG, "setLayoutGuess", true));
        ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
        ctx.waitTicks(2);
        println("guessed doors: Stream Safe " + doors(ctx, safe) + ", Interactive Map " + doors(ctx, screen));
        if (doors(ctx, safe) < 8) {
            failures.add("no guessed floor on the map with Stream Safe on");
        }
        if (screen.isEmpty() || screen.size() != plain.size() || doors(ctx, screen) != doors(ctx, plain)) {
            failures.add("the sim's Interactive Map paints a guess over its full floor or was not drawn: " + screen.size()
                    + " fill(s) with the switch on, " + plain.size() + " with it off");
        }
    }

    /** Loads the real room captures; false when this PC has none. */
    public static boolean loadRooms(ClientGameTestContext ctx) {
        ModUnderTest.require("killer560smod");
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            return false;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.RoomLibrary", "isReady"), 2400);
        return true;
    }

    /** Builds the floor of his picture and hands him the map item painted as it; whether the mod's map read it. */
    public static boolean scene(ClientGameTestContext ctx) {
        Map<Integer, String> floor = ctx.computeOnClient(mc -> floor());
        println("floor " + floor);
        if (floor.size() != 11) {
            throw new AssertionError("only " + floor.size() + " of the 11 rooms are captured: " + floor);
        }
        SimMapItemTests.build(ctx, floor);
        showMap(ctx, LayoutGuess1222Cases.SHOT);
        boolean read = false;
        for (int i = 0; i < 60 && !read; i++) {
            ctx.waitTicks(5);
            read = Boolean.TRUE.equals(SimMapItemTests.hook(ctx, "livemap.MapPainter", "mapItemCalibrated"));
        }
        ctx.waitTicks(20);
        return read;
    }

    /** Hands him the map item of a floor written as text. */
    public static void showMap(ClientGameTestContext ctx, String[] rows) {
        SimMapItemTests.giveMap(ctx, paint(rows));
    }

    /** Repaints the map item in his hotbar, as a map packet does. Client thread. */
    public static void repaint(net.minecraft.client.Minecraft mc, String[] rows) {
        byte[] px = paint(rows);
        System.arraycopy(px, 0, mc.level.getMapData(new net.minecraft.world.level.saveddata.maps.MapId(SimMapItemTests.MAP_ID)).colors,
                0, px.length);
    }

    /** The rooms of his picture by size and kind, and one-tile rooms up to the top left so the map shows all 6x6 tiles. */
    private static Map<Integer, String> floor() {
        Map<Integer, String> out = new LinkedHashMap<>();
        out.put(34, "Entrance");
        put(out, "2x2", "NORMAL", 20, 22);
        put(out, "1x1", "PUZZLE", 17, 35);
        put(out, "1x1", "NORMAL", 14, 32, 8, 2, 1, 0);
        return out;
    }

    private static void put(Map<Integer, String> out, String shape, String type, int... tiles) {
        int i = 0;
        for (Object name : new TreeSet<>(((Map<?, ?>) Mod.staticCall(GEN, "usableRooms")).keySet())) {
            if (i < tiles.length && shape.equals(Mod.staticCall(GEN, "shapeOf", name)) && type.equals(Mod.staticCall(GEN, "typeOf", name))) {
                out.put(tiles[i++], (String) name);
            }
        }
    }

    /** The map item's bytes for a floor written as text: rooms of 16 pixels, 4 between them, doors 6 across. */
    private static byte[] paint(String[] rows) {
        byte[] px = new byte[128 * 128];
        for (int z = 0; z < 11; z++) {
            for (int x = 0; x < 11 && x < rows[z].length(); x++) {
                boolean room = x % 2 == 0 && z % 2 == 0;
                int color = switch (rows[z].charAt(x)) {
                    case 'N', '=' -> 63;
                    case 'P' -> 66;
                    case 'E' -> 30;
                    case '?' -> 85;
                    case 'W' -> 119;
                    case 'B' -> 18; // the blood door
                    case 'D' -> room ? 0 : besideUnopened(rows, x, z) ? 85 : 63;
                    default -> 0;
                };
                boolean door = !room && rows[z].charAt(x) != '=';
                int[] o = SimMapItemTests.origin(x / 2, z / 2);
                int x0 = o[0] + (x % 2 == 0 ? 0 : 16);
                int y0 = o[1] + (z % 2 == 0 ? 0 : 16);
                int w = x % 2 == 0 ? 16 : 4;
                int h = z % 2 == 0 ? 16 : 4;
                for (int dy = 0; dy < h && color != 0; dy++) {
                    for (int dx = 0; dx < w; dx++) {
                        if (!door || (w == 16 ? dx >= 5 && dx <= 10 : dy >= 5 && dy <= 10)) {
                            SimMapItemTests.set(px, x0 + dx, y0 + dy, color);
                        }
                    }
                }
                for (int[] p : rows[z].charAt(x) == '?' ? QUESTION : new int[0][]) {
                    SimMapItemTests.set(px, x0 + p[0], y0 + p[1], 119);
                }
            }
        }
        return px;
    }

    private static final int[][] QUESTION = {{6, 4}, {7, 4}, {8, 4}, {9, 4}, {10, 5}, {10, 6}, {9, 7}, {8, 8}, {8, 9}, {8, 11}};

    private static boolean besideUnopened(String[] rows, int x, int z) {
        return x % 2 == 1 ? rows[z].charAt(x - 1) == '?' || rows[z].charAt(x + 1) == '?'
                : rows[z - 1].charAt(x) == '?' || rows[z + 1].charAt(x) == '?';
    }

    /** Room (col, row)'s square in {@link SimMapItemTests#extract}'s frame: offset 20, scale 2, the whole 6x6 grid shown. */
    private static int[] square(ClientGameTestContext ctx, int col, int row) {
        return ctx.computeOnClient(mc -> {
            float ppu = ((Number) Mod.get(MAP, "getRoomPx")).floatValue() / 16f;
            float margin = ((float[]) Mod.staticCall("livemap.LiveMapHudElement", "testFrame"))[1];
            int[] units = {col * 20, row * 20, col * 20 + 16, row * 20 + 16};
            return Arrays.stream(units).map(u -> 20 + 2 * Math.round(margin + u * ppu)).toArray();
        });
    }

    private static List<int[]> fills(ClientGameTestContext ctx) {
        return ctx.computeOnClient(SimMapItemTests::extract);
    }

    private static int typeColor(ClientGameTestContext ctx, String type) {
        return ctx.computeOnClient(mc -> (Integer) Mod.staticCall("livemap.MapPainter", "typeColor", type, Mod.cfg(MAP)));
    }

    private static boolean inside(int[] f, int... r) {
        return f[0] >= r[0] && f[1] >= r[1] && f[2] <= r[2] && f[3] <= r[3];
    }

    /** The fills over part of the square's width and all of its height. */
    private static List<int[]> strips(List<int[]> fills, int[] square) {
        List<int[]> out = new ArrayList<>(on(fills, square));
        out.removeIf(f -> f[1] != square[1] || f[3] != square[3] || f[0] < square[0] || f[2] > square[2]
                || width(f) == width(square));
        return out;
    }

    private static List<int[]> on(List<int[]> fills, int[] r) {
        return fills.stream().filter(f -> f[0] < r[2] && f[2] > r[0] && f[1] < r[3] && f[3] > r[1]).toList();
    }

    private static boolean filled(List<int[]> fills, int[] r, int color) {
        return fills.stream().anyMatch(f -> f[4] == color && f[0] <= r[0] && f[1] <= r[1] && f[2] >= r[2] && f[3] >= r[3]);
    }

    private static int width(int[] f) {
        return f[2] - f[0];
    }

    private static String show(List<int[]> fills) {
        StringBuilder sb = new StringBuilder(fills.isEmpty() ? "none" : "");
        for (int[] f : fills) {
            sb.append(String.format(Locale.ROOT, "%d,%d-%d,%d#%08X ", f[0], f[1], f[2], f[3], f[4]));
        }
        return sb.toString().trim();
    }

    private static void screenshot(ClientGameTestContext ctx, String name) {
        println("screenshot " + ctx.takeScreenshot(Report.fileName(CASE + "-" + name)));
    }

    private static void println(String line) {
        System.out.println("[" + CASE + "] " + line);
    }
}
