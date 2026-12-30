package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.SolverDrawProbe;
import dev.testkit.harness.SolverDrawProbe.Draw;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Coverage gaps in the puzzle solvers and secrets (covgap-puzzles, 2026-12-06): settings and solver output no case
 * asserted. The Hx server has no dungeon, so ONE room is written into the live map's grid under the name a solver waits
 * for, over a cleared cell, and the puzzle's own blocks and entities are placed where the solver reads them. What a
 * solver draws is read from {@link SolverDrawProbe} (the geometry {@code SolverEspRender} passed on, past its Highlight
 * switch); every "draws nothing" check sits beside a "draws" check over the same number of frames.
 * <ul>
 *   <li>1206-hx-solverdraw-boulder: a known floor pattern is solved (4 clicks at the bundled positions), Show All Clicks
 *       off boxes only the next click and on all four, and a real right click on the next button moves the solver on.</li>
 *   <li>1206-hx-solverdraw-weirdos: three named stands and their chat lines give the answer; the correct chest is boxed,
 *       and Show Wrong Chests adds the two wrong ones.</li>
 *   <li>1206-hx-solverdraw-icepath: one wall and a silverfish give a three-stop path; the line is drawn, and Show Next
 *       Box adds a box on the next stop.</li>
 *   <li>1206-hx-solverdraw-water: three wool columns and the layout marker load the bundled timings; Show Tracer draws
 *       the next lever's box and a line to the one after, off draws neither.</li>
 *   <li>1206-hx-solverdraw-blaze: Show Lines joins the kill order with lines; Waypoint Style Fill swaps outlines for
 *       filled boxes and Fill + Outline draws both.</li>
 *   <li>1206-hx-solverdraw-beams: two lit lantern pairs are boxed; Show Tracer adds a line per pair.</li>
 *   <li>1206-hx-solverdraw-maze: the room's pads are boxed; Show Tracer draws one line to the best pad in that pad's own
 *       color (white, red once visited).</li>
 *   <li>1206-hx-solverdraw-icefill: the path line is drawn in Line Color, and follows a color change.</li>
 *   <li>1206-hx-fullblock-custom: Full Block's Custom shape for levers, buttons, chests and Wither Essence follows the
 *       Width / Height / Length sliders (0 = vanilla size, 100 = a full block), and Full is the whole block. Cheat jar.</li>
 *   <li>1206-hx-wp-type-colors: Secret Waypoints builds a chest, item, essence, bat, Redstone Key and lever waypoint
 *       each in its own configured color, and a color change reaches the next snapshot.</li>
 * </ul>
 */
final class HxSolverDraw1206Cases {

    private static final String MAP = "livemap.LiveMapFeature";
    private static final String PS = "puzzlesolvers.";
    private static final String ESP = PS + "SolverEspConfig";
    private static final String SECRETS = "secrets.SecretsConfig";
    private static final String WP = "secretwaypoints.SecretWaypointsFeature";
    private static final String WP_CFG = "secretwaypoints.SecretWaypointsConfig";
    /** Cell of the 11x11 grid the room is written into. */
    private static final int TILE = 0;
    private static final int FLOOR_Y = 54;
    private static final String TAG = "covgap1206";
    private static final String ESSENCE_ID = "[I;677717835,815216974,-2125861790,-1670195120]";

    private HxSolverDraw1206Cases() {
    }

    static void register(Session s) {
        s.test("1206-hx-solverdraw-boulder", HxSolverDraw1206Cases::boulder);
        s.test("1206-hx-solverdraw-weirdos", HxSolverDraw1206Cases::weirdos);
        s.test("1206-hx-solverdraw-icepath", HxSolverDraw1206Cases::icePath);
        s.test("1206-hx-solverdraw-water", HxSolverDraw1206Cases::water);
        s.test("1206-hx-solverdraw-blaze", HxSolverDraw1206Cases::blaze);
        s.test("1206-hx-solverdraw-beams", HxSolverDraw1206Cases::beams);
        s.test("1206-hx-solverdraw-maze", HxSolverDraw1206Cases::maze);
        s.test("1206-hx-solverdraw-icefill", HxSolverDraw1206Cases::iceFill);
        s.test("1206-hx-fullblock-custom", HxSolverDraw1206Cases::fullBlockCustom);
        s.test("1206-hx-wp-type-colors", HxSolverDraw1206Cases::waypointColors);
    }

    // ---- the stage ---------------------------------------------------------------------------------------------------

    private static BlockPos center() {
        return (BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", TILE);
    }

    private static int[] clay() {
        BlockPos a = center();
        return new int[]{a.getX() - 15, a.getZ() - 15, 0};
    }

    /** A room-relative block in the world, through the solvers' own converter. */
    private static BlockPos real(Session c, int x, int y, int z) {
        int[] cr = clay();
        return c.onClient(mc -> (BlockPos) Mod.staticCall(PS + "PuzzleCoords", "real", x, y, z, cr));
    }

    private static void set(Session c, BlockPos p, String block) {
        c.server().command("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " " + block);
    }

    private static void seen(Session c, BlockPos p, boolean air) {
        c.waitUntil("the block at " + p.toShortString() + " on the client", mc -> mc.level.getBlockState(p).isAir() == air, 200);
    }

    /** Clears the cell, floors it, puts him at its center in a dungeon and names the cell {@code room} in the live map. */
    private static void stage(Session c, String room, Consumer<Object> entry) {
        dungeon(c);
        BlockPos a = center();
        int x0 = a.getX() - 16;
        int x1 = a.getX() + 16;
        int z0 = a.getZ() - 16;
        int z1 = a.getZ() + 16;
        c.server().command("forceload add " + x0 + " " + z0 + " " + x1 + " " + z1);
        c.server().command("kill @e[tag=" + TAG + "]");
        // Top down, so nothing loose above falls into the part already cleared.
        for (int top = 129; top > FLOOR_Y; top -= 25) {
            c.server().command(String.format("fill %d %d %d %d %d %d air", x0, Math.max(FLOOR_Y + 1, top - 24), z0, x1, top, z1));
        }
        c.server().command(String.format("fill %d %d %d %d %d %d stone", x0, FLOOR_Y, z0, x1, FLOOR_Y, z1));
        c.ctx().waitTicks(5);
        c.hx().call("dungeon.tp", "x", a.getX() + 0.5, "y", FLOOR_Y + 1.0, "z", a.getZ() + 0.5, "yaw", 0f, "pitch", 0f);
        seen(c, new BlockPos(a.getX(), FLOOR_Y, a.getZ()), false);
        seen(c, new BlockPos(a.getX(), FLOOR_Y + 12, a.getZ()), true);
        c.ctx().waitTicks(10);
        c.onClient(mc -> {
            Object[] grid = (Object[]) Mod.field(MAP, "grid");
            Object[] entries = (Object[]) Mod.field(MAP, "roomEntryGrid");
            try {
                Object e = Mod.cls("roomdatabase.RoomEntry").getConstructor().newInstance();
                e.getClass().getField("name").set(e, room);
                e.getClass().getField("type").set(e, "PUZZLE");
                e.getClass().getField("shape").set(e, "1x1");
                if (entry != null) {
                    entry.accept(e);
                }
                entries[TILE] = e;
            } catch (ReflectiveOperationException x) {
                throw new AssertionError(x);
            }
            int[] cr = clay();
            grid[TILE] = Mod.enumValue(MAP + "$Tile", "ROOM");
            ((int[]) Mod.field(MAP, "rotationGrid"))[TILE] = 0;
            ((int[]) Mod.field(MAP, "clayXGrid"))[TILE] = cr[0];
            ((int[]) Mod.field(MAP, "clayZGrid"))[TILE] = cr[1];
            Mod.setField(MAP, "rotationVersion", (Integer) Mod.field(MAP, "rotationVersion") + 1);
            Mod.setField(MAP, "groupsDirty", true);
            return null;
        });
        c.waitUntil("standing in the written room " + room, mc -> room.equals(here()) && mc.player.onGround()
                && Mod.staticCall(MAP, "currentRoomClayAndRotation") != null, 100);
    }

    private static String here() {
        Object e = Mod.staticCall(MAP, "currentRoomEntry");
        try {
            return e == null ? null : (String) e.getClass().getField("name").get(e);
        } catch (ReflectiveOperationException x) {
            throw new AssertionError(x);
        }
    }

    private static void clean(Session c, List<AutoCloseable> undo) {
        for (int i = undo.size() - 1; i >= 0; i--) {
            AutoCloseable u = undo.get(i);
            c.ctx().runOnClient(mc -> {
                try {
                    u.close();
                } catch (Exception e) {
                    System.out.println("[1206-solverdraw] restore failed: " + e);
                }
            });
        }
        SolverDrawProbe.disarm();
        c.ctx().runOnClient(mc -> Mod.staticCall(MAP, "resetGrid", "testkit"));
        c.server().command("kill @e[tag=" + TAG + "]");
        c.server().command("forceload remove all");
        hub(c);
    }

    /** Switches the solver and its Highlight on for the case, in Waypoint Style Outline (one draw per box). */
    private static void on(Session c, List<AutoCloseable> undo, String config, String solver) {
        undo.add(c.onClient(mc -> Mod.with(config, "Enabled", true)));
        undo.add(c.onClient(mc -> {
            Object esp = Mod.cfg(ESP);
            Object s = Mod.enumValue(ESP + "$Solver", solver);
            boolean old = (Boolean) Mod.call(esp, "isEnabled", s);
            Object oldStyle = Mod.call(esp, "getWaypointStyle", s);
            Mod.call(esp, "setEnabled", s, true);
            Mod.call(esp, "setWaypointStyle", s, Mod.enumValue(ESP + "$WaypointStyle", "OUTLINE"));
            return () -> {
                Mod.call(esp, "setEnabled", s, old);
                Mod.call(esp, "setWaypointStyle", s, oldStyle);
            };
        }));
    }

    /** The solver's Waypoint Style: OUTLINE, FULL or FILL_OUTLINE ({@link #on} puts the old one back). */
    private static void style(Session c, String solver, String style) {
        c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(ESP), "setWaypointStyle", Mod.enumValue(ESP + "$Solver", solver),
                Mod.enumValue(ESP + "$WaypointStyle", style)));
    }

    private static void with(Session c, List<AutoCloseable> undo, String config, String property, Object value) {
        undo.add(c.onClient(mc -> Mod.with(config, property, value)));
    }

    /** The distinct things {@code solver} handed to the renderer over the next frames. */
    private static List<Draw> draws(Session c, String solver) {
        c.ctx().waitTicks(3);
        c.ctx().runOnClient(mc -> SolverDrawProbe.arm());
        c.ctx().waitTicks(10);
        List<Draw> out = new ArrayList<>();
        for (Draw d : SolverDrawProbe.disarm()) {
            if (d.solver().equals(solver)) {
                out.add(d);
            }
        }
        return out;
    }

    private static List<Draw> boxes(List<Draw> all) {
        return all.stream().filter(d -> !d.kind().equals("LINE")).toList();
    }

    private static List<Draw> lines(List<Draw> all) {
        return all.stream().filter(d -> d.kind().equals("LINE")).toList();
    }

    private static List<Draw> kind(List<Draw> all, String kind) {
        return all.stream().filter(d -> d.kind().equals(kind)).toList();
    }

    private static boolean boxed(List<Draw> boxes, BlockPos p) {
        Vec3 mid = Vec3.atCenterOf(p);
        return boxes.stream().anyMatch(d -> d.box().inflate(0.51).contains(mid));
    }

    private static boolean near(float a, int channel) {
        return Math.abs(a - channel / 255f) < 0.01f;
    }

    private static boolean rgb(Draw d, int argb) {
        return near(d.r(), (argb >> 16) & 255) && near(d.g(), (argb >> 8) & 255) && near(d.b(), argb & 255);
    }

    // ---- Boulder -----------------------------------------------------------------------------------------------------

    static void boulder(Session c) {
        String cfg = PS + "BoulderSolverConfig";
        String feature = PS + "BoulderSolverFeature";
        String key = "100000111101111011101110001110111010000000";
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            stage(c, "Boulder", null);
            int i = 0;
            BlockPos lastTile = null;
            for (int z = 24; z >= 9; z -= 3) {
                for (int x = 24; x >= 6; x -= 3) {
                    if (key.charAt(i++) == '1') {
                        lastTile = real(c, x, 66, z);
                        set(c, lastTile, "minecraft:stone");
                    }
                }
            }
            seen(c, lastTile, false);
            @SuppressWarnings("unchecked")
            List<List<Number>> solution = c.onClient(mc -> ((Map<String, List<List<Number>>>) Mod.field(feature, "SOLUTIONS")).get(key));
            c.check(solution != null && solution.size() == 4, "the bundled Boulder solutions no longer hold the 4-click floor: " + solution);
            List<BlockPos> clicks = new ArrayList<>();
            for (List<Number> s : solution) {
                clicks.add(real(c, s.get(2).intValue(), 65, s.get(3).intValue()));
            }
            on(c, undo, cfg, "BOULDER");
            with(c, undo, cfg, "ShowAllClicks", false);
            c.waitUntil("Boulder Solver matching the floor", mc -> (Integer) Mod.staticCall(feature, "getRemainingClicks") == 4, 100);
            c.check(clicks.get(0).equals(c.onClient(mc -> Mod.staticCall(feature, "getNextClick"))), "next click is not the solution's first: "
                    + c.onClient(mc -> Mod.staticCall(feature, "getNextClick")) + " vs " + clicks.get(0));

            List<Draw> one = boxes(draws(c, "BOULDER"));
            c.note("Show All Clicks off: " + one.size() + " box(es); solution " + clicks);
            c.check(one.size() == 1 && boxed(one, clicks.get(0)), "Show All Clicks off should box only the next click " + clicks.get(0) + ": " + one);
            c.ctx().runOnClient(mc -> Mod.set(cfg, "setShowAllClicks", true));
            List<Draw> all = boxes(draws(c, "BOULDER"));
            c.note("Show All Clicks on: " + all.size() + " box(es)");
            c.check(all.size() == 4, "Show All Clicks on should box all 4 clicks, boxed " + all.size() + ": " + all);
            for (BlockPos p : clicks) {
                c.check(boxed(all, p), "no box on the click at " + p);
            }

            // A real right click on the next button, from beside it and looking at it.
            c.ctx().runOnClient(mc -> Mod.set(cfg, "setShowAllClicks", false));
            BlockPos b = clicks.get(0);
            set(c, b, "minecraft:stone");
            set(c, b.offset(1, -1, 0), "minecraft:stone");
            seen(c, b, false);
            seen(c, b.offset(1, -1, 0), false);
            c.hx().call("dungeon.tp", "x", b.getX() + 1.5, "y", (double) b.getY(), "z", b.getZ() + 0.5, "yaw", 90f, "pitch", 66f);
            c.waitUntil("standing beside the button", mc -> mc.player.onGround() && mc.player.distanceToSqr(b.getX() + 1.5, b.getY(), b.getZ() + 0.5) < 0.05, 60);
            c.ctx().waitTicks(5);
            c.check("Boulder".equals(c.onClient(mc -> here())), "left the Boulder room walking to the button");
            c.ctx().runOnClient(mc -> mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(new Vec3(b.getX() + 1.0, b.getY() + 0.5, b.getZ() + 0.5), Direction.EAST, b, false)));
            c.waitUntil("the click counted (3 left)", mc -> (Integer) Mod.staticCall(feature, "getRemainingClicks") == 3, 20);
            List<Draw> next = boxes(draws(c, "BOULDER"));
            c.check(next.size() == 1 && boxed(next, clicks.get(1)), "after the first click the box should sit on " + clicks.get(1) + ": " + next);
        } finally {
            clean(c, undo);
        }
    }

    // ---- Three Weirdos -----------------------------------------------------------------------------------------------

    static void weirdos(Session c) {
        String cfg = PS + "WeirdosSolverConfig";
        String feature = PS + "WeirdosSolverFeature";
        String[] names = {"Ardis", "Baxter", "Carver"};
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            stage(c, "Three Weirdos", null);
            on(c, undo, cfg, "WEIRDOS");
            with(c, undo, cfg, "ShowWrongChests", false);
            BlockPos a = center();
            for (int i = 0; i < 3; i++) {
                c.server().command(String.format(Locale.ROOT, "summon minecraft:armor_stand %.1f 69 %.1f {NoGravity:1b,Invulnerable:1b,"
                        + "CustomName:\"%s\",CustomNameVisible:1b,Tags:[\"%s\"]}", a.getX() - 3.5 + 4 * i, a.getZ() + 4.5, names[i], TAG));
            }
            c.waitUntil("the three named stands on the client", mc -> {
                int n = 0;
                for (Entity e : mc.level.entitiesForRendering()) {
                    if (e instanceof ArmorStand && List.of(names).contains(e.getName().getString())) {
                        n++;
                    }
                }
                return n == 3;
            }, 100);
            c.hx().chat("[NPC] Ardis: The reward is in my chest!");
            c.hx().chat("[NPC] Baxter: My chest has the reward and I'm telling the truth!");
            c.hx().chat("[NPC] Carver: My chest has the reward!");
            c.waitUntil("the answer and two wrong chests", mc -> Mod.staticCall(feature, "getCorrectChestPos") != null
                    && (Integer) Mod.staticCall(feature, "getWrongChestCount") == 2, 60);
            BlockPos correct = c.onClient(mc -> (BlockPos) Mod.staticCall(feature, "getCorrectChestPos"));
            // Baxter is the middle stand; his chest is one room-relative block over from it, at the dungeon floor's height.
            c.check(correct.getY() == 69 && Math.abs(correct.getX() - (a.getX() + 0.5)) <= 2 && Math.abs(correct.getZ() - (a.getZ() + 4.5)) <= 2,
                    "the correct chest " + correct + " is not beside Baxter's stand");

            List<Draw> off = boxes(draws(c, "WEIRDOS"));
            c.note("Show Wrong Chests off: " + off);
            c.check(off.size() == 1 && off.get(0).slot() == 0 && boxed(off, correct), "only the correct chest should be boxed: " + off);
            c.ctx().runOnClient(mc -> Mod.set(cfg, "setShowWrongChests", true));
            List<Draw> shown = boxes(draws(c, "WEIRDOS"));
            long wrong = shown.stream().filter(d -> d.slot() == 1).count();
            c.note("Show Wrong Chests on: " + shown.size() + " boxes, " + wrong + " wrong");
            c.check(shown.size() == 3 && wrong == 2 && boxed(shown, correct), "the correct chest and two wrong ones should be boxed: " + shown);
            c.check(shown.stream().filter(d -> d.slot() == 1).noneMatch(d -> d.box().contains(Vec3.atCenterOf(correct))), "a wrong box sits on the correct chest");
        } finally {
            clean(c, undo);
        }
    }

    // ---- Ice Path ----------------------------------------------------------------------------------------------------

    static void icePath(Session c) {
        String cfg = PS + "IcePathSolverConfig";
        String feature = PS + "IcePathSolverFeature";
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            stage(c, "Ice Path", null);
            // Board cell (row, col) is room-relative (23 - col, 67, 24 - row). A wall at row 0 col 10 stops a slide along
            // row 0 on the exit (cols 7-9); the silverfish starts at row 16 col 4.
            BlockPos wall = real(c, 13, 67, 24);
            BlockPos fish = real(c, 19, 67, 8);
            set(c, wall, "minecraft:stone");
            seen(c, wall, false);
            c.server().command(String.format(Locale.ROOT, "summon minecraft:silverfish %.1f %d %.1f {NoAI:1b,NoGravity:1b,Silent:1b,"
                    + "Invulnerable:1b,PersistenceRequired:1b,Tags:[\"%s\"]}", fish.getX() + 0.5, fish.getY(), fish.getZ() + 0.5, TAG));
            on(c, undo, cfg, "ICE_PATH");
            with(c, undo, cfg, "ShowNextBox", false);
            with(c, undo, cfg, "ShowHitbox", false);
            c.waitUntil("a three-stop path from the silverfish", mc -> ((List<?>) Mod.staticCall(feature, "getPath")).size() == 3, 100);
            @SuppressWarnings("unchecked")
            List<Vec3> path = c.onClient(mc -> new ArrayList<>((List<Vec3>) Mod.staticCall(feature, "getPath")));
            c.check(BlockPos.containing(path.get(0)).atY(0).equals(fish.atY(0)), "the path does not start at the silverfish: " + path);

            List<Draw> off = draws(c, "ICE_PATH");
            c.note("Show Next Box off: " + off);
            c.check(lines(off).size() == 1 && lines(off).get(0).points() == 3, "the path should be one three-point line: " + off);
            c.check(boxes(off).isEmpty(), "Show Next Box off still boxed something: " + boxes(off));
            c.ctx().runOnClient(mc -> Mod.set(cfg, "setShowNextBox", true));
            List<Draw> shown = draws(c, "ICE_PATH");
            c.note("Show Next Box on: " + shown);
            c.check(lines(shown).size() == 1, "the path line went away with Show Next Box on: " + shown);
            c.check(boxes(shown).size() == 1 && boxed(boxes(shown), BlockPos.containing(path.get(1))),
                    "Show Next Box should box the next stop " + path.get(1) + ": " + boxes(shown));
        } finally {
            clean(c, undo);
        }
    }

    // ---- Water Board -------------------------------------------------------------------------------------------------

    static void water(Session c) {
        String cfg = PS + "WaterSolverConfig";
        String feature = PS + "WaterSolverFeature";
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            on(c, undo, cfg, "WATER");
            with(c, undo, cfg, "OptimizedPath", false);
            with(c, undo, cfg, "CrosshairTracer", false);
            with(c, undo, cfg, "ShowTracer", true);
            stage(c, "Water Board", null);
            // Purple, orange and blue wool pushed out (slots 012) and layout marker 0.
            BlockPos last = null;
            for (int z : new int[]{19, 18, 17}) {
                last = real(c, 15, 56, z);
                set(c, last, "minecraft:purple_wool");
            }
            BlockPos marker = real(c, 14, 77, 27);
            set(c, marker, "minecraft:terracotta");
            seen(c, last, false);
            seen(c, marker, false);
            c.waitUntil("the bundled lever timings loaded", mc -> Mod.staticCall(feature, "nextClick") != null, 100);
            Object next = c.onClient(mc -> Mod.staticCall(feature, "nextClick"));
            BlockPos first = (BlockPos) Mod.call(next, "pos");

            List<Draw> shown = draws(c, "WATER");
            c.note("Show Tracer on: " + shown + "; next click " + next);
            c.check(!boxes(shown).isEmpty() && boxes(shown).stream().allMatch(d -> d.box().inflate(0.51).contains(Vec3.atCenterOf(first))),
                    "Show Tracer should box the next lever at " + first + ": " + boxes(shown));
            c.check(lines(shown).size() == 1 && lines(shown).get(0).points() == 2, "Show Tracer should draw one line to the click after: " + lines(shown));
            c.ctx().runOnClient(mc -> Mod.set(cfg, "setShowTracer", false));
            List<Draw> off = draws(c, "WATER");
            c.check(off.isEmpty(), "Show Tracer off still drew " + off);
            c.check(c.onClient(mc -> Mod.staticCall(feature, "nextClick")) != null, "the timings were dropped while the tracer was off");
        } finally {
            clean(c, undo);
        }
    }

    // ---- Blaze -------------------------------------------------------------------------------------------------------

    static void blaze(Session c) {
        String cfg = PS + "BlazeSolverConfig";
        String feature = PS + "BlazeSolverFeature";
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            stage(c, "Testkit Blaze Stage", null);
            on(c, undo, cfg, "BLAZE");
            with(c, undo, cfg, "ShowLines", false);
            BlockPos a = center();
            for (int i = 0; i < 3; i++) {
                c.server().command(String.format(Locale.ROOT, "summon minecraft:armor_stand %.1f %d %.1f {NoGravity:1b,Invulnerable:1b,"
                        + "Marker:0b,Tags:[\"%s\"]}", a.getX() - 2.5 + 3 * i, FLOOR_Y + 3, a.getZ() + 5.5, TAG));
            }
            c.waitUntil("three stands on the client", mc -> stands(mc).size() == 3, 100);
            c.ctx().runOnClient(mc -> Mod.staticCall(feature, "setForcedBlazesForTest", stands(mc)));

            List<Draw> plain = draws(c, "BLAZE");
            c.note("Show Lines off, Waypoint Style Outline: " + plain.size() + " draws");
            c.check(kind(plain, "OUTLINE").size() == 3 && lines(plain).isEmpty() && kind(plain, "FILLED").isEmpty(),
                    "three outlines and nothing else expected: " + plain);
            c.ctx().runOnClient(mc -> Mod.set(cfg, "setShowLines", true));
            List<Draw> joined = draws(c, "BLAZE");
            c.check(kind(joined, "OUTLINE").size() == 3 && lines(joined).size() == 2, "Show Lines should join three blazes with two lines: " + joined);
            style(c, "BLAZE", "FULL");
            List<Draw> filled = draws(c, "BLAZE");
            c.check(kind(filled, "FILLED").size() == 3 && kind(filled, "OUTLINE").isEmpty() && lines(filled).size() == 2,
                    "Waypoint Style Fill should fill the three boxes and keep the lines: " + filled);
            style(c, "BLAZE", "FILL_OUTLINE");
            List<Draw> both = draws(c, "BLAZE");
            c.check(kind(both, "FILLED").size() == 3 && kind(both, "OUTLINE").size() == 3,
                    "Waypoint Style Fill + Outline should draw both for each blaze: " + both);
        } finally {
            c.ctx().runOnClient(mc -> Mod.staticCall(feature, "setForcedBlazesForTest", (Object) null));
            clean(c, undo);
        }
    }

    private static List<Entity> stands(Minecraft mc) {
        List<Entity> out = new ArrayList<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof ArmorStand && e.getY() > FLOOR_Y + 2 && e.distanceTo(mc.player) < 12) {
                out.add(e);
            }
        }
        out.sort(java.util.Comparator.comparingDouble(Entity::getX));
        return out;
    }

    // ---- Creeper Beams -----------------------------------------------------------------------------------------------

    static void beams(Session c) {
        String cfg = PS + "BeamsSolverConfig";
        String feature = PS + "BeamsSolverFeature";
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            stage(c, "Creeper Beams", null);
            int[] cr = clay();
            // Two candidate pairs that share no lantern.
            List<BlockPos[]> pairs = c.onClient(mc -> {
                List<BlockPos[]> out = new ArrayList<>();
                java.util.Set<BlockPos> used = new java.util.HashSet<>();
                for (Object cand : (List<?>) Mod.field(feature, "CANDIDATES")) {
                    BlockPos p = (BlockPos) Mod.staticCall(PS + "PuzzleCoords", "real", Mod.call(cand, "x1"), Mod.call(cand, "y1"), Mod.call(cand, "z1"), cr);
                    BlockPos q = (BlockPos) Mod.staticCall(PS + "PuzzleCoords", "real", Mod.call(cand, "x2"), Mod.call(cand, "y2"), Mod.call(cand, "z2"), cr);
                    if (out.size() < 2 && !used.contains(p) && !used.contains(q)) {
                        used.add(p);
                        used.add(q);
                        out.add(new BlockPos[]{p, q});
                    }
                }
                return out;
            });
            c.check(pairs.size() == 2, "found only " + pairs.size() + " disjoint candidate pairs");
            for (BlockPos[] p : pairs) {
                set(c, p[0], "minecraft:sea_lantern");
                set(c, p[1], "minecraft:sea_lantern");
            }
            seen(c, pairs.get(1)[1], false);
            on(c, undo, cfg, "BEAMS");
            with(c, undo, cfg, "ShowMode", c.onClient(mc -> Mod.enumValue(cfg + "$ShowMode", "ALL")));
            with(c, undo, cfg, "ShowTracer", false);
            c.waitUntil("both lit pairs active", mc -> ((List<?>) Mod.field(feature, "activePairs")).size() == 2, 100);

            List<Draw> off = draws(c, "BEAMS");
            c.note("Show Tracer off: " + off.size() + " draws");
            c.check(boxes(off).size() == 4 && lines(off).isEmpty(), "four lantern boxes and no line expected: " + off);
            for (BlockPos[] p : pairs) {
                c.check(boxed(boxes(off), p[0]) && boxed(boxes(off), p[1]), "a lit lantern has no box: " + p[0] + " / " + p[1]);
            }
            c.ctx().runOnClient(mc -> Mod.set(cfg, "setShowTracer", true));
            List<Draw> shown = draws(c, "BEAMS");
            c.check(boxes(shown).size() == 4 && lines(shown).size() == 2 && lines(shown).stream().allMatch(d -> d.points() == 2),
                    "Show Tracer should add one line per pair: " + shown);
        } finally {
            clean(c, undo);
        }
    }

    // ---- Teleport Maze -----------------------------------------------------------------------------------------------

    static void maze(Session c) {
        String cfg = PS + "TeleportMazeSolverConfig";
        String feature = PS + "TeleportMazeSolverFeature";
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            stage(c, "Teleport Maze", null);
            on(c, undo, cfg, "TELEPORT_MAZE");
            with(c, undo, cfg, "CurrentCellOnly", false);
            with(c, undo, cfg, "BestPadOnly", false);
            with(c, undo, cfg, "ShowTracer", true);
            c.waitUntil("the room's pads placed", mc -> !((Collection<?>) Mod.staticCall(feature, "getTpPads")).isEmpty(), 100);
            int pads = c.onClient(mc -> ((Collection<?>) Mod.staticCall(feature, "getTpPads")).size());
            // The best pad comes from a teleport inside the maze; none happens here, so one is named.
            BlockPos best = c.onClient(mc -> {
                BlockPos p = (BlockPos) ((Collection<?>) Mod.staticCall(feature, "getTpPads")).iterator().next();
                Mod.setField(feature, "best", p);
                return p;
            });

            List<Draw> shown = draws(c, "TELEPORT_MAZE");
            c.note(pads + " pads; Show Tracer on: " + boxes(shown).size() + " boxes, lines " + lines(shown));
            c.check(boxes(shown).size() == pads && boxed(boxes(shown), best), "every pad should be boxed (" + pads + "), boxed " + boxes(shown).size());
            // The tracer starts at the camera, so each frame may hand over a new strip; all carry the pad's own color:
            // white for a pad nobody stepped on, red once it was visited.
            c.check(!lines(shown).isEmpty() && lines(shown).stream().allMatch(d -> d.points() == 2 && rgb(d, 0xFFFFFFFF)),
                    "Show Tracer should draw a two-point white line to an unvisited pad: " + lines(shown));
            c.ctx().runOnClient(mc -> visitedPads(feature).add(best));
            List<Draw> visited = draws(c, "TELEPORT_MAZE");
            c.check(!lines(visited).isEmpty() && lines(visited).stream().allMatch(d -> d.points() == 2
                            && Math.abs(d.r() - 1f) < 0.01f && Math.abs(d.g() - 0.33f) < 0.01f && Math.abs(d.b() - 0.33f) < 0.01f),
                    "the tracer should turn red with its visited pad: " + lines(visited));
            c.check(boxes(visited).stream().anyMatch(d -> d.box().inflate(0.51).contains(Vec3.atCenterOf(best))
                            && Math.abs(d.g() - 0.33f) < 0.01f), "the visited pad's box should be red too: " + boxes(visited));
            c.ctx().runOnClient(mc -> Mod.set(cfg, "setShowTracer", false));
            List<Draw> off = draws(c, "TELEPORT_MAZE");
            c.check(boxes(off).size() == pads && lines(off).isEmpty(), "Show Tracer off should keep the pads and drop the line: " + lines(off));
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.setField(feature, "best", null);
                visitedPads(feature).clear();
            });
            clean(c, undo);
        }
    }

    @SuppressWarnings("unchecked")
    private static java.util.Set<BlockPos> visitedPads(String feature) {
        return (java.util.Set<BlockPos>) Mod.field(feature, "visited");
    }

    // ---- Ice Fill ----------------------------------------------------------------------------------------------------

    static void iceFill(Session c) {
        String cfg = PS + "IceFillSolverConfig";
        String feature = PS + "IceFillSolverFeature";
        int first = 0xFF2040C0;
        int second = 0xFFE01060;
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            stage(c, "Ice Fill", null);
            on(c, undo, cfg, "ICE_FILL");
            with(c, undo, cfg, "LineColorArgb", first);
            c.ctx().waitTicks(10);
            // No ice floor is built here: the path is put where the scan would leave it.
            BlockPos a = center();
            c.ctx().runOnClient(mc -> {
                @SuppressWarnings("unchecked")
                List<Vec3> path = (List<Vec3>) Mod.field(feature, "currentPath");
                Mod.setField(feature, "pathOptimized", Mod.get(cfg, "isOptimizedPath"));
                path.clear();
                for (int i = 0; i < 3; i++) {
                    path.add(new Vec3(a.getX() + 0.5 + i, FLOOR_Y + 1.1, a.getZ() + 3.5));
                }
            });
            List<Draw> one = draws(c, "ICE_FILL");
            c.note("Line Color " + Integer.toHexString(first) + ": " + one);
            c.check(lines(one).size() == 1 && lines(one).get(0).points() == 3 && rgb(lines(one).get(0), first),
                    "the path should be one line in the Line Color: " + one);
            c.ctx().runOnClient(mc -> Mod.set(cfg, "setLineColorArgb", second));
            List<Draw> two = draws(c, "ICE_FILL");
            c.check(lines(two).size() == 1 && rgb(lines(two).get(0), second), "the line did not follow the Line Color change: " + two);
        } finally {
            c.ctx().runOnClient(mc -> ((List<?>) Mod.field(feature, "currentPath")).clear());
            clean(c, undo);
        }
    }

    // ---- Full Block: Custom shape ------------------------------------------------------------------------------------

    private static double lerp(double basePixels, int pct) {
        double base = basePixels / 16.0;
        return base + (1.0 - base) * (pct / 100.0);
    }

    private static AABB attachedFloor(double w, double h, double l, int wp, int hp, int lp) {
        double ww = lerp(w, wp);
        double hh = lerp(h, hp);
        return new AABB(0.5 - ww / 2, 0, 0.5 - hh / 2, 0.5 + ww / 2, lerp(l, lp), 0.5 + hh / 2);
    }

    private static AABB standing(double w, double h, double l, int wp, int hp, int lp) {
        double ww = lerp(w, wp);
        double ll = lerp(l, lp);
        return new AABB(0.5 - ww / 2, 0, 0.5 - ll / 2, 0.5 + ww / 2, lerp(h, hp), 0.5 + ll / 2);
    }

    private static boolean same(AABB a, AABB b) {
        return Math.abs(a.minX - b.minX) < 1e-6 && Math.abs(a.minY - b.minY) < 1e-6 && Math.abs(a.minZ - b.minZ) < 1e-6
                && Math.abs(a.maxX - b.maxX) < 1e-6 && Math.abs(a.maxY - b.maxY) < 1e-6 && Math.abs(a.maxZ - b.maxZ) < 1e-6;
    }

    private static AABB shape(Session c, BlockPos p) {
        return c.onClient(mc -> mc.level.getBlockState(p).getShape(mc.level, p).bounds());
    }

    static void fullBlockCustom(Session c) {
        c.skipLegit("Full Block is cheat-build only");
        if (!Mod.isCheat()) {
            return;
        }
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            stage(c, "Testkit Hitbox Stage", null);
            BlockPos a = center().atY(FLOOR_Y + 1);
            BlockPos lever = a.offset(3, 0, 0);
            BlockPos button = a.offset(0, 0, 3);
            BlockPos chest = a.offset(-3, 0, 0);
            BlockPos skull = a.offset(0, 0, -3);
            set(c, lever, "minecraft:lever[face=floor,facing=north]");
            set(c, button, "minecraft:stone_button[face=floor,facing=north]");
            set(c, chest, "minecraft:chest[facing=north]");
            set(c, skull, "minecraft:player_head[rotation=8]{profile:{id:" + ESSENCE_ID + ",name:\"WitherEssence\"}}");
            seen(c, lever, false);
            seen(c, button, false);
            seen(c, chest, false);
            c.waitUntil("the skull read as Wither Essence", mc -> (Boolean) Mod.staticCall("secrets.SecretsFeature", "isWitherEssence", mc.level, skull), 100);
            Map<String, AABB> vanilla = new java.util.LinkedHashMap<>();
            with(c, undo, SECRETS, "MasterEnabled", false);
            vanilla.put("Lever", shape(c, lever));
            vanilla.put("Button", shape(c, button));
            vanilla.put("Chest", shape(c, chest));
            vanilla.put("Essence", shape(c, skull));
            c.ctx().runOnClient(mc -> Mod.set(SECRETS, "setMasterEnabled", true));
            for (String sw : new String[]{"LeversEnabled", "ButtonsEnabled", "ChestsEnabled", "EssenceEnabled"}) {
                with(c, undo, SECRETS, sw, true);
            }
            with(c, undo, SECRETS, "BossOnly", false);
            with(c, undo, SECRETS, "IgnoreUseless", false);
            Object full = c.onClient(mc -> Mod.enumValue(SECRETS + "$Shape", "FULL"));
            Object custom = c.onClient(mc -> Mod.enumValue(SECRETS + "$Shape", "CUSTOM"));
            AABB block = new AABB(0, 0, 0, 1, 1, 1);
            int[] pct = {50, 20, 80};
            Object[][] types = {
                    {"Lever", lever, attachedFloor(6, 8, 6, pct[0], pct[1], pct[2]), attachedFloor(6, 8, 6, 0, 0, 0)},
                    {"Button", button, attachedFloor(6, 4, 2, pct[0], pct[1], pct[2]), attachedFloor(6, 4, 2, 0, 0, 0)},
                    {"Chest", chest, standing(14, 14, 14, pct[0], pct[1], pct[2]), standing(14, 14, 14, 0, 0, 0)},
                    {"Essence", skull, standing(8, 8, 8, pct[0], pct[1], pct[2]), standing(8, 8, 8, 0, 0, 0)}};
            for (Object[] t : types) {
                String name = (String) t[0];
                BlockPos p = (BlockPos) t[1];
                with(c, undo, SECRETS, name + "Shape", full);
                AABB gotFull = shape(c, p);
                c.check(same(gotFull, block), name + " Full should be the whole block, is " + gotFull + " (vanilla " + vanilla.get(name) + ")");
                with(c, undo, SECRETS, name + "WidthPct", pct[0]);
                with(c, undo, SECRETS, name + "HeightPct", pct[1]);
                with(c, undo, SECRETS, name + "LengthPct", pct[2]);
                c.ctx().runOnClient(mc -> Mod.set(SECRETS, "set" + name + "Shape", custom));
                AABB got = shape(c, p);
                c.note(name + ": vanilla " + vanilla.get(name) + ", Custom 50/20/80 " + got);
                c.check(same(got, (AABB) t[2]), name + " Custom 50/20/80 should be " + t[2] + ", is " + got);
                c.ctx().runOnClient(mc -> {
                    Mod.set(SECRETS, "set" + name + "WidthPct", 0);
                    Mod.set(SECRETS, "set" + name + "HeightPct", 0);
                    Mod.set(SECRETS, "set" + name + "LengthPct", 0);
                });
                AABB zero = shape(c, p);
                c.check(same(zero, (AABB) t[3]), name + " Custom 0/0/0 should be its normal size " + t[3] + ", is " + zero);
                c.ctx().runOnClient(mc -> {
                    Mod.set(SECRETS, "set" + name + "WidthPct", 100);
                    Mod.set(SECRETS, "set" + name + "HeightPct", 100);
                    Mod.set(SECRETS, "set" + name + "LengthPct", 100);
                });
                AABB hundred = shape(c, p);
                c.check(same(hundred, block), name + " Custom 100/100/100 should be the whole block, is " + hundred);
            }
        } finally {
            clean(c, undo);
        }
    }

    // ---- Secret Waypoints: a color per type ----------------------------------------------------------------------------

    private static Object pos(int x, int y, int z) {
        try {
            Object p = Mod.cls("roomdatabase.RoomEntry$Pos").getConstructor().newInstance();
            p.getClass().getField("x").set(p, x);
            p.getClass().getField("y").set(p, y);
            p.getClass().getField("z").set(p, z);
            return p;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** label -> {r, g, b} of the waypoints in the current snapshot. */
    private static Map<String, float[]> snapshot(Session c) {
        return c.onClient(mc -> {
            Map<String, float[]> out = new java.util.LinkedHashMap<>();
            for (Object w : new ArrayList<>((List<?>) Mod.field(WP, "CACHED"))) {
                out.put((String) Mod.call(w, "label"), new float[]{(Float) Mod.call(w, "r"), (Float) Mod.call(w, "g"), (Float) Mod.call(w, "b")});
            }
            return out;
        });
    }

    private static boolean colored(Map<String, float[]> snap, String label, int argb) {
        float[] v = snap.get(label);
        return v != null && near(v[0], (argb >> 16) & 255) && near(v[1], (argb >> 8) & 255) && near(v[2], argb & 255);
    }

    static void waypointColors(Session c) {
        String[] labels = {"Chest", "Item", "Wither Essence", "Bat", "Redstone Key", "Lever"};
        String[] props = {"ChestColor", "ItemColor", "WitherColor", "BatColor", "RedstoneKeyColor", "LeverColor"};
        int[] colors = {0xFF103050, 0xFF305010, 0xFF501030, 0xFF7090B0, 0xFFB09070, 0xFF90B070};
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            for (int i = 0; i < props.length; i++) {
                with(c, undo, WP_CFG, props[i], colors[i]);
            }
            with(c, undo, WP_CFG, "Enabled", true);
            with(c, undo, WP_CFG, "CommunityRoutes", false);
            stage(c, "Testkit Secrets Stage", e -> {
                try {
                    Object coords = Mod.cls("roomdatabase.RoomEntry$SecretCoords").getConstructor().newInstance();
                    String[] groups = {"chest", "item", "wither", "bat", "redstoneKey"};
                    for (int i = 0; i < groups.length; i++) {
                        coords.getClass().getField(groups[i]).set(coords, new ArrayList<>(List.of(pos(9 + 3 * i, FLOOR_Y + 2, 9))));
                    }
                    e.getClass().getField("secretCoords").set(e, coords);
                    e.getClass().getField("type").set(e, "NORMAL");
                } catch (ReflectiveOperationException x) {
                    throw new AssertionError(x);
                }
            });
            BlockPos lever = center().atY(FLOOR_Y + 1).offset(5, 0, 5);
            set(c, lever, "minecraft:lever[face=floor,facing=north]");
            seen(c, lever, false);
            c.ctx().runOnClient(mc -> Mod.staticCall(WP, "invalidateCache"));
            c.waitUntil("a waypoint of each type", mc -> {
                Mod.staticCall(WP, "invalidateCache");
                List<String> have = new ArrayList<>();
                for (Object w : new ArrayList<>((List<?>) Mod.field(WP, "CACHED"))) {
                    have.add((String) Mod.call(w, "label"));
                }
                return have.containsAll(List.of(labels));
            }, 100);
            Map<String, float[]> snap = snapshot(c);
            for (int i = 0; i < labels.length; i++) {
                c.check(colored(snap, labels[i], colors[i]), labels[i] + " waypoint is not in its own color " + Integer.toHexString(colors[i])
                        + ": " + java.util.Arrays.toString(snap.get(labels[i])));
            }
            int drawn = c.onClient(mc -> (Integer) Mod.staticCall(WP, "drawnForTest"));
            c.check(drawn >= labels.length, "the renderer would draw " + drawn + " waypoint(s), expected " + labels.length + " or more");
            // A changed color reaches the next snapshot.
            for (int i = 0; i < props.length; i++) {
                int k = i;
                c.ctx().runOnClient(mc -> Mod.set(WP_CFG, "set" + props[k], colors[(k + 1) % colors.length]));
            }
            c.ctx().runOnClient(mc -> Mod.staticCall(WP, "invalidateCache"));
            c.waitUntil("the new colors in the snapshot", mc -> {
                Mod.staticCall(WP, "invalidateCache");
                for (Object w : new ArrayList<>((List<?>) Mod.field(WP, "CACHED"))) {
                    if ("Chest".equals(Mod.call(w, "label"))) {
                        return near((Float) Mod.call(w, "r"), (colors[1] >> 16) & 255) && near((Float) Mod.call(w, "g"), (colors[1] >> 8) & 255);
                    }
                }
                return false;
            }, 100);
            Map<String, float[]> after = snapshot(c);
            for (int i = 0; i < labels.length; i++) {
                c.check(colored(after, labels[i], colors[(i + 1) % colors.length]), labels[i] + " waypoint did not follow its color change: "
                        + java.util.Arrays.toString(after.get(labels[i])));
            }
        } finally {
            clean(c, undo);
        }
    }
}
