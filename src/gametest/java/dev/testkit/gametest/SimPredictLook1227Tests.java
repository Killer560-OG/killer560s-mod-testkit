package dev.testkit.gametest;

import dev.testkit.gametest.logic.LayoutGuess1222Cases;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 1227-sim-predict-look (predict-look-1227): a guess looks like the map it extends. On the floor of 1222's picture, with
 * names and the Wither Door Outline on: every guessed room tile is its whole square in a lightly dimmed type color with
 * nothing translucent on it, every guessed door has a real door's rectangle and a dimmed door color (a wither door with
 * its frame), and a real door and a real room keep those same rectangles. With a blood door the map shows into a room it
 * does not, that room is drawn dimmed red and labeled "Blood". Screenshots: the guess, the blood door, the corner opened,
 * half the floor opened.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimPredictLook1227Tests implements FabricClientGameTest {

    static final String CASE = "1227-sim-predict-look";
    private static final String PL = "livemap.PredictedLayout";
    private static final String MAP = "livemap.LiveMapConfig";
    private static final String PCFG = "livemap.predict.PredictiveRoomsConfig";
    private static final String PAINTER = "livemap.MapPainter";
    private static final String[] TYPES = {"ENTRANCE", "NORMAL", "PUZZLE", "TRAP", "CHAMPION", "BLOOD", "FAIRY", "RARE"};
    private static final int CORNER = 120;
    /** 1222's picture with a blood door under the top right tile, which only the Blood Room can be behind. */
    private static final String[] BLOOD_DOOR = with(LayoutGuess1222Cases.SHOT, 1, "          B");

    /** 1222's picture with one more room opened, so the map is drawn anew after the bet is lowered. */
    private static final String[] ONE_MORE = with(LayoutGuess1222Cases.SHOT, 4, ". . ? . .#N");

    private static String[] with(String[] rows, int row, String text) {
        String[] out = rows.clone();
        out[row] = text;
        return out;
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(CASE)) {
            return;
        }
        LogTap.install();
        if (!SimLayoutGuess1222Tests.loadRooms(ctx)) {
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
                restore.add(0, Mod.with(MAP, "RoomLabels", 4));
                restore.add(0, Mod.with(MAP, "ColourByType", true));
                restore.add(0, Mod.with(MAP, "FunnyMap", false));
                restore.add(0, Mod.with(MAP, "WitherDoorOutline", true));
                restore.add(0, Mod.with(PCFG, "Enabled", false));
                restore.add(0, Mod.with(PCFG, "SpecialGuess", true));
                restore.add(0, Mod.with(PCFG, "LayoutGuess", true));
                restore.add(0, LayoutGuess1222Cases.puzzles(2)::run);
            });
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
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
        if (!SimLayoutGuess1222Tests.scene(ctx)) {
            failures.add("the painted map was not read");
            return;
        }
        int waited = 0;
        while (waited < 200 && !ctx.computeOnClient(mc -> (Boolean) Mod.call(Mod.staticCall(PL, "current"), "any"))) {
            ctx.waitTicks(1);
            waited++;
        }
        ctx.waitTicks(10);
        List<String> texts = new ArrayList<>();
        List<int[]> fills = draw(ctx, texts);
        screenshot(ctx, "guess");
        String plan = ctx.computeOnClient(mc -> (String) Mod.staticCall(PL, "testPlan"));
        println("plan " + plan);

        int hidden = 0;
        for (int t = 0; t < 36; t++) {
            int idx = t / 6 * 2 * 11 + t % 6 * 2;
            if (idx == CORNER || !ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(PL, "drawsAt", idx))) {
                continue; // the corner is the split special room
            }
            hidden++;
            int[] sq = rect(ctx, t % 6 * 20, t / 6 * 20, 16, 16);
            List<int[]> on = on(fills, sq);
            if (on.stream().noneMatch(f -> covers(f, sq) && dimmedType(ctx, f[4])) && !striped(ctx, fills, sq)) {
                failures.add("guessed tile " + t + " is not its whole square in a lightly dimmed type color: " + show(on));
            }
            if (on.stream().anyMatch(f -> (f[4] >>> 24) != 0xFF && !background(ctx, f))) {
                failures.add("guessed tile " + t + " has something of its own drawn over it: " + show(on));
            }
        }
        println(hidden + " guessed tile(s) checked");
        if (hidden < 20) {
            failures.add("only " + hidden + " guessed tiles");
        }

        int doors = 0;
        int wither = 0;
        for (String part : plan.split(";")) {
            if (!part.startsWith("door ")) {
                continue;
            }
            String[] n = part.substring(5).split("[,-]");
            int[] sq = door(ctx, Integer.parseInt(n[0]), Integer.parseInt(n[1]), Integer.parseInt(n[2]), Integer.parseInt(n[3]));
            List<int[]> exact = fills.stream().filter(f -> Arrays.equals(Arrays.copyOf(f, 4), sq)).toList();
            if (exact.stream().anyMatch(f -> dimmedDoor(ctx, f[4]))) {
                doors++;
                wither += exact.stream().anyMatch(f -> dimmed(f[4], color(ctx, "getColorWitherDoor"))) ? 1 : 0;
            } else {
                failures.add(part + " has no dimmed door on a real door's rectangle " + Arrays.toString(sq) + ": " + show(on(fills, sq)));
            }
        }
        long frame = fills.stream().filter(f -> dimmed(f[4], color(ctx, "drawnWitherDoorOutlineColor"))).count();
        println(doors + " guessed door(s), " + wither + " wither, " + frame + " frame fill(s)");
        if (doors < 8 || wither < 1 || frame < 4) {
            failures.add("too few guessed doors: " + doors + ", " + wither + " wither, " + frame + " frame fill(s)");
        }
        // the real wither door of this frame: the Cathedral to the Library
        int[] real = door(ctx, 3, 4, 4, 4);
        if (fills.stream().noneMatch(f -> Arrays.equals(Arrays.copyOf(f, 4), real))) {
            failures.add("the real wither door is not on " + Arrays.toString(real) + ": " + show(on(fills, real)));
        }

        // this floor's pick is a long shot (about 1 in 3)
        println("texts " + texts);
        if (!texts.contains("Blood?") || texts.contains("Blood")) {
            failures.add("the unsure Blood Room is not labeled \"Blood?\": " + texts);
        }

        SimLayoutGuess1222Tests.showMap(ctx, BLOOD_DOOR);
        ctx.waitTicks(60);
        texts.clear();
        List<int[]> behind = draw(ctx, texts);
        screenshot(ctx, "blood");
        int[] bloodRoom = rect(ctx, 100, 0, 16, 16);
        if (on(behind, bloodRoom).stream().noneMatch(f -> covers(f, bloodRoom) && dimmed(f[4], color(ctx, "getColorBlood")))) {
            failures.add("the room behind the blood door is not drawn dimmed red: " + show(on(behind, bloodRoom)));
        }
        println("texts " + texts);
        if (texts.stream().filter("Blood"::equals).count() != 1 || texts.contains("Blood?")) {
            failures.add("the sure Blood Room has not one \"Blood\" label: " + texts);
        }
        // the same pick at a low chance again: it stays "Blood", and the rule lets go only when the pick moves
        SimLayoutGuess1222Tests.showMap(ctx, LayoutGuess1222Cases.SHOT);
        ctx.waitTicks(60);
        texts.clear();
        draw(ctx, texts);
        println("texts " + texts);
        if (!texts.contains("Blood") || texts.contains("Blood?")) {
            failures.add("the same pick did not stay \"Blood\": " + texts);
        }
        int[][] rule = {{-1, 5, 34, -1}, {-1, 5, 79, -1}, {-1, 5, 80, 5}, {5, 5, 34, 5}, {5, 7, 34, -1}, {5, 7, 90, 7}, {5, -1, 0, -1}};
        for (int[] r : rule) {
            int got = ctx.computeOnClient(mc -> (Integer) Mod.staticCall("livemap.PredictedLayout", "sureBlood", r[0], r[1], r[2] / 100f));
            if (got != r[3]) {
                failures.add("sureBlood(" + r[0] + ", " + r[1] + ", " + r[2] + "%) = " + got + ", want " + r[3]);
            }
        }

        SimLayoutGuess1222Tests.showMap(ctx, LayoutGuess1222Cases.OPENED);
        ctx.waitTicks(40);
        int[] corner = rect(ctx, 100, 100, 16, 16);
        List<int[]> opened = draw(ctx, new ArrayList<>());
        int puzzle = ctx.computeOnClient(mc -> (Integer) Mod.staticCall(PAINTER, "typeColor", "PUZZLE", Mod.cfg(MAP)));
        if (on(opened, corner).stream().noneMatch(f -> f[4] == puzzle && covers(f, corner))) {
            failures.add("the opened corner is not the real puzzle room on the same square: " + show(on(opened, corner)));
        }
        screenshot(ctx, "opened");
        SimLayoutGuess1222Tests.showMap(ctx, SimLayoutGuess1222Tests.HALF);
        ctx.waitTicks(60);
        screenshot(ctx, "half");
        // both of this floor's puzzles are found here: no guessed room may still be marked as one
        List<int[]> half = draw(ctx, new ArrayList<>());
        for (int t = 0; t < 36; t++) {
            int idx = t / 6 * 2 * 11 + t % 6 * 2;
            int[] sq = rect(ctx, t % 6 * 20, t / 6 * 20, 16, 16);
            if (ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(PL, "drawsAt", idx))
                    && inside(half, sq).stream().anyMatch(f -> dimmed(f[4], typeColor(ctx, "PUZZLE")))) {
                failures.add("tile " + t + " is still marked puzzle with both puzzles found: " + show(inside(half, sq)));
            }
        }
        // one puzzle still hidden. The bet is lowered so this small floor has rooms to mark: the drawing is what is on test
        ctx.runOnClient(mc -> Mod.staticCall("livemap.LiveMapFeature", "resetGrid", "1227 strips"));
        SimLayoutGuess1222Tests.showMap(ctx, LayoutGuess1222Cases.SHOT);
        ctx.waitTicks(60);
        setBet(ctx, 0.2f);
        ctx.waitTicks(40);
        SimLayoutGuess1222Tests.showMap(ctx, ONE_MORE);
        ctx.waitTicks(60);
        List<int[]> late = draw(ctx, new ArrayList<>());
        screenshot(ctx, "late");
        // and at the smallest map size
        Object roomPx = ctx.computeOnClient(mc -> Mod.get(MAP, "getRoomPx"));
        ctx.runOnClient(mc -> Mod.call(Mod.cfg(MAP), "setRoomPx", 1));
        ctx.waitTicks(10);
        screenshot(ctx, "small");
        ctx.runOnClient(mc -> Mod.call(Mod.cfg(MAP), "setRoomPx", roomPx));
        ctx.waitTicks(5);
        int marked = 0;
        for (int t = 0; t < 36; t++) {
            int idx = t / 6 * 2 * 11 + t % 6 * 2;
            int[] sq = rect(ctx, t % 6 * 20, t / 6 * 20, 16, 16);
            if (ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(PL, "drawsAt", idx)
                    && !(Boolean) Mod.staticCall("livemap.HeldMap", "roomShown", idx)) && striped(ctx, late, sq)) {
                marked++;
            }
        }
        println(marked + " striped guessed tile(s)");
        if (marked == 0) {
            failures.add("no guessed room has strips");
        }
        setBet(ctx, 0.5f);
        // chances in LayoutGuesser's order: normal, puzzle, trap, miniboss, blood, fairy, rare, entrance
        String[][] kinds = {{"60 20 10 10", ""}, {"45 25 15 15", "3 2 1"}, {"10 0 45 45", "3 2"}, {"10 2 88 0", "2"}, {"5 90 3 2", "1"}};
        for (String[] r : kinds) {
            float[] chance = new float[8];
            String[] parts = r[0].split(" ");
            for (int i = 0; i < parts.length; i++) {
                chance[i] = Integer.parseInt(parts[i]) / 100f;
            }
            int[] got = ctx.computeOnClient(mc -> (int[]) Mod.staticCall(PL, "undecided", (Object) chance));
            String text = Arrays.stream(got).mapToObj(Integer::toString).collect(java.util.stream.Collectors.joining(" "));
            if (!text.equals(r[1])) {
                failures.add("undecided(" + r[0] + ") = [" + text + "], want [" + r[1] + "]");
            }
        }
    }

    private static void setBet(ClientGameTestContext ctx, float bet) {
        ctx.runOnClient(mc -> {
            try {
                java.lang.reflect.Field field = Mod.cls(PL).getDeclaredField("specialBet");
                field.setAccessible(true);
                field.setFloat(null, bet);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static int typeColor(ClientGameTestContext ctx, String type) {
        return ctx.computeOnClient(mc -> (Integer) Mod.staticCall(PAINTER, "typeColor", type, Mod.cfg(MAP)));
    }

    private static List<int[]> inside(List<int[]> fills, int[] sq) {
        return fills.stream().filter(f -> f[0] >= sq[0] && f[1] >= sq[1] && f[2] <= sq[2] && f[3] <= sq[3]).toList();
    }

    /** The square is split into dimmed pieces of at least two special colors. */
    private static boolean striped(ClientGameTestContext ctx, List<int[]> fills, int[] sq) {
        List<int[]> in = inside(fills, sq);
        long area = in.stream().mapToLong(f -> (long) (f[2] - f[0]) * (f[3] - f[1])).sum();
        long colors = Arrays.stream(new String[]{"PUZZLE", "TRAP", "CHAMPION"}).filter(type -> {
            int real = typeColor(ctx, type);
            return in.stream().anyMatch(f -> dimmed(f[4], real));
        }).count();
        return area == (long) (sq[2] - sq[0]) * (sq[3] - sq[1]) && colors >= 2;
    }

    /** The map's own background (LiveMapHudElement.paintMap): the one fill over its whole frame, under everything. */
    private static boolean background(ClientGameTestContext ctx, int[] f) {
        return ctx.computeOnClient(mc -> {
            int end = 20 + 2 * Math.round(((float[]) Mod.staticCall("livemap.LiveMapHudElement", "testFrame"))[0]);
            return f[0] == 20 && f[1] == 20 && f[2] == end && f[3] == end
                    && f[4] == (Integer) Mod.call(Mod.cfg(MAP), "getMapBackground");
        });
    }

    /** The HUD map as {@link SimMapItemTests#extract} draws it, its texts added to {@code texts}. */
    private static List<int[]> draw(ClientGameTestContext ctx, List<String> texts) {
        return ctx.computeOnClient(mc -> {
            GuiRenderState state = new GuiRenderState();
            GuiGraphicsExtractor g = new GuiGraphicsExtractor(mc, state, -1, -1);
            g.pose().pushMatrix();
            try {
                g.pose().translate(20, 20);
                g.pose().scale(2f, 2f);
                Mod.cls("hud.HudElement").getMethod("render", GuiGraphicsExtractor.class, int.class, int.class)
                        .invoke(Mod.staticCall("hud.HudElementRegistry", "byId", "live_map"), g, 0, 0);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("render of live_map threw: " + e.getCause(), e);
            } finally {
                g.pose().popMatrix();
            }
            state.forEachText(t -> texts.add(TextRuns.string(t)));
            return SimMapItemTests.quads(state);
        });
    }

    /** A rectangle in map units, in {@link #draw}'s frame. */
    private static int[] rect(ClientGameTestContext ctx, int x, int y, int w, int h) {
        return ctx.computeOnClient(mc -> {
            float ppu = ((Number) Mod.get(MAP, "getRoomPx")).floatValue() / 16f;
            float margin = ((float[]) Mod.staticCall("livemap.LiveMapHudElement", "testFrame"))[1];
            int[] units = {x, y, x + w, y + h};
            return Arrays.stream(units).map(u -> 20 + 2 * Math.round(margin + u * ppu)).toArray();
        });
    }

    /** The real door rectangle ({@code MapPainter.doorUnits}) between two tiles. */
    private static int[] door(ClientGameTestContext ctx, int c0, int r0, int c1, int r1) {
        float[] u = ctx.computeOnClient(mc -> (float[]) Mod.staticCall(PAINTER, "doorUnits", c0 + c1, r0 + r1));
        return rect(ctx, (int) u[0], (int) u[1], (int) u[2], (int) u[3]);
    }

    private static int color(ClientGameTestContext ctx, String getter) {
        return ctx.computeOnClient(mc -> (Integer) Mod.call(Mod.cfg(MAP), getter));
    }

    /** {@code fill} is {@code real} dimmed as a guess is: between 66% and 80%. */
    static boolean dimmed(int fill, int real) {
        for (int i = 0; i <= 100; i++) {
            if (fill == SimMapItemTests.multiply(real, 0.66f + 0.14f * (i / 100f))) {
                return true;
            }
        }
        // the sure value is a float, so a channel can land one step off the sampled ones
        for (int shift = 0; shift <= 16; shift += 8) {
            int f = fill >> shift & 0xFF;
            int r = real >> shift & 0xFF;
            if (f < Math.round(r * 0.66f) || f > Math.round(r * 0.80f)) {
                return false;
            }
        }
        return (fill >>> 24) == (real >>> 24) && (real & 0xFFFFFF) != 0;
    }

    static boolean dimmedType(ClientGameTestContext ctx, int fill) {
        return Arrays.stream(TYPES).anyMatch(type -> dimmed(fill,
                ctx.computeOnClient(mc -> (Integer) Mod.staticCall(PAINTER, "typeColor", type, Mod.cfg(MAP)))));
    }

    static boolean dimmedDoor(ClientGameTestContext ctx, int fill) {
        return dimmedType(ctx, fill) || dimmed(fill, color(ctx, "getColorWitherDoor"))
                || dimmed(fill, ctx.computeOnClient(mc -> (Integer) Mod.call(Mod.cfg(MAP), "color",
                        Mod.field("livemap.MapThemes", "BLOOD_DOOR"))));
    }

    /** A guessed door in any frame: a dimmed door color in a door's 6 by 4 proportion. */
    static boolean guessedDoor(ClientGameTestContext ctx, int[] f) {
        int w = f[2] - f[0];
        int h = f[3] - f[1];
        float ratio = Math.max(w, h) / (float) Math.max(1, Math.min(w, h));
        return Math.min(w, h) > 2 && ratio > 1.3f && ratio < 1.75f && dimmedDoor(ctx, f[4]);
    }

    private static List<int[]> on(List<int[]> fills, int[] r) {
        return fills.stream().filter(f -> f[0] < r[2] && f[2] > r[0] && f[1] < r[3] && f[3] > r[1]).toList();
    }

    private static boolean covers(int[] f, int[] r) {
        return f[0] <= r[0] && f[1] <= r[1] && f[2] >= r[2] && f[3] >= r[3];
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
