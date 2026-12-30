package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.monster.Blaze;

import java.lang.reflect.Array;
import java.util.List;
import java.util.Map;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * puzzle-instant-score-1226: Higher / Lower Blaze and Creeper Beams count as cleared and scored the tick the last blaze or pair
 * is done, while the tab list and map still show them open. Every solver and the chat-done switch are OFF.
 * <ul>
 *   <li>1226-hx-puzzledone-blaze: two of three blazes dead counts nothing; the last does at once (score puzzle and room, map
 *       cleared, puzzle state, Puzzle HUD row); the tab list catching up adds nothing; a new run forgets it.</li>
 *   <li>1226-hx-puzzledone-blaze-not: blazes that unload, a blaze killed with him outside the room, and a failed puzzle count
 *       nothing; after Architect's First Draft the room counts again; ten seen dying counts from outside.</li>
 *   <li>1226-hx-puzzledone-beams: a room first met solved and three joined pairs count nothing; the fourth does at once.</li>
 * </ul>
 */
final class HxPuzzleDone1226Cases {

    private static final String SCF = "scorecalc.ScoreCalculatorFeature";
    private static final String CFG = "scorecalc.ScoreCalculatorConfig";
    private static final String MAP = "livemap.LiveMapFeature";
    private static final String DONE_CLASS = "dungeon.PuzzleDone";
    private static final String SCANNER = "livemap.DungeonMapScanner";
    private static final String OPEN = "§r§e✦";
    private static final String DONE = "§r§a✔";
    private static final int ROOMS = 10;
    private static final int[][][] PAIRS = {{{15, 78, 3}, {15, 76, 27}}, {{27, 78, 14}, {2, 75, 16}},
            {{26, 78, 12}, {3, 76, 18}}, {{9, 81, 20}, {26, 70, 7}}};

    private HxPuzzleDone1226Cases() {
    }

    static void register(Session s) {
        s.test("1226-hx-puzzledone-blaze", c -> once(c, "Lower Blaze", () -> blaze(c)));
        s.test("1226-hx-puzzledone-blaze-not", c -> once(c, "Higher Blaze", () -> blazeNot(c)));
        s.test("1226-hx-puzzledone-beams", c -> once(c, "Creeper Beams", () -> beams(c)));
    }

    /** A done room must not stay marked for the next case in this world. */
    static void once(Session c, String room, Runnable body) {
        try {
            inRoom(c, room, body);
        } finally {
            newRun(c);
            c.ctx().waitTicks(2);
        }
    }

    private static void blaze(Session c) {
        int puzzles = puzzles(c);
        summon(c, 3);
        kill(c, 2);
        c.ctx().waitTicks(20);
        nothing(c, puzzles, "with one blaze left");
        kill(c, 1);
        counted(c, puzzles, "higher or lower", "Lower Blaze");
        // a blaze room has a secret: white, not green
        c.check(mapState(c) == state(c, "STATE_CLEARED"), "the done blaze room is not the white check: " + mapState(c));
        tab(c, "template", "dungeon", "rooms", ROOMS + 1, "puzzles", rows(OPEN, OPEN));
        c.ctx().waitTicks(25);
        same(c, puzzles, "Completed Rooms caught up");
        tab(c, "template", "dungeon", "rooms", ROOMS + 1, "puzzles", rows(DONE, OPEN));
        c.ctx().waitTicks(25);
        same(c, puzzles, "the checkmark caught up");
        newRun(c);
        c.ctx().waitTicks(5);
        c.check(!cleared(c), "a new run kept the blaze room cleared");
    }

    private static void blazeNot(Session c) {
        int puzzles = puzzles(c);
        // Unloaded, not killed.
        summon(c, 3);
        kill(c, 2);
        c.server().command("tp @e[type=minecraft:blaze,tag=pz] -185 100 600");
        c.ctx().waitTicks(30);
        nothing(c, puzzles, "with the last blaze unloaded");
        // Failed: the line, then every blaze dies.
        c.server().command("kill @e[type=minecraft:blaze,tag=pz]");
        newRun(c);
        c.hx().chat("PUZZLE FAIL! HxMateA killed a Blaze in the wrong order! Yikes!");
        summon(c, 2);
        kill(c, 2);
        c.ctx().waitTicks(25);
        nothing(c, puzzles, "after PUZZLE FAIL");
        c.hx().chat("You used the Architect's First Draft to reset Higher Or Lower!");
        c.ctx().waitTicks(2);
        summon(c, 2);
        kill(c, 2);
        counted(c, puzzles, "higher or lower", "Higher Blaze");
        // A fail line after all takes it back.
        c.hx().chat("PUZZLE FAIL! HxMateA killed a Blaze in the wrong order! Yikes!");
        c.waitUntil("taken back after PUZZLE FAIL", mc -> done() == puzzles && rooms() == ROOMS, 40);
        c.check(!cleared(c), "a failed blaze room still reads cleared");
        // Outside the room: one blaze is not the whole room, ten are.
        newRun(c);
        summon(c, 1);
        c.server().command("tp @a -150.5 100 -185.5");
        c.ctx().waitTicks(20);
        kill(c, 1);
        c.ctx().waitTicks(25);
        nothing(c, puzzles, "with him outside the room and one blaze seen");
        summon(c, 10);
        kill(c, 10);
        counted(c, puzzles, "higher or lower", "Higher Blaze");
    }

    private static void beams(Session c) {
        int puzzles = puzzles(c);
        for (int[][] p : PAIRS) {
            set(c, p, "prismarine");
        }
        c.ctx().waitTicks(5);
        newRun(c);
        c.ctx().waitTicks(30);
        nothing(c, puzzles, "in a room first met solved");
        for (int[][] p : PAIRS) {
            set(c, p, "sea_lantern");
        }
        c.ctx().waitTicks(20);
        for (int i = 0; i < 3; i++) {
            set(c, PAIRS[i], "prismarine");
            c.ctx().waitTicks(4);
        }
        c.ctx().waitTicks(20);
        nothing(c, puzzles, "with three pairs joined");
        set(c, PAIRS[3], "prismarine");
        counted(c, puzzles, "creeper beams", "Creeper Beams");
        // no secret there: straight to green, also while the map item still says white
        c.check(mapState(c) == state(c, "STATE_GREEN"), "the done beams room is not green: " + mapState(c));
        int white = c.onClient(mc -> {
            int[] states = (int[]) Mod.field(SCANNER, "states");
            try {
                java.lang.reflect.Field calibrated = Mod.cls(SCANNER).getDeclaredField("calibrated");
                calibrated.setAccessible(true);
                boolean was = calibrated.getBoolean(null);
                int before = states[0];
                calibrated.setBoolean(null, true);
                states[0] = (Integer) Mod.field(SCANNER, "STATE_CLEARED");
                int out = (Integer) Mod.staticCall(SCANNER, "stateAt", 0);
                states[0] = before;
                calibrated.setBoolean(null, was);
                return out;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        c.check(white == state(c, "STATE_GREEN"), "a white beams room on the map item is not shown green: " + white);
        tab(c, "template", "dungeon", "rooms", ROOMS + 1, "puzzles", rows(OPEN, DONE));
        c.ctx().waitTicks(25);
        same(c, puzzles, "the tab list caught up");
    }

    // ---- what counts -------------------------------------------------------------------------------------------------

    private static int done() {
        Object in = Mod.staticCall(SCF, "currentInputs");
        return in == null ? -1 : ((Number) Mod.call(in, "puzzlesCompleted")).intValue();
    }

    private static int rooms() {
        Object in = Mod.staticCall(SCF, "currentInputs");
        return in == null ? -1 : ((Number) Mod.call(in, "completedRooms")).intValue();
    }

    private static int puzzles(Session c) {
        return c.onClient(mc -> done());
    }

    private static boolean cleared(Session c) {
        return c.onClient(mc -> (Boolean) Mod.staticCall(MAP, "isRoomCleared", 0));
    }

    static int mapState(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(SCANNER, "stateAt", 0));
    }

    static int state(Session c, String name) {
        return c.onClient(mc -> (Integer) Mod.field(SCANNER, name));
    }

    private static void nothing(Session c, int puzzles, String when) {
        c.check(c.onClient(mc -> done()) == puzzles && c.onClient(mc -> rooms()) == ROOMS && !cleared(c),
                "counted " + when + ": puzzles " + c.onClient(mc -> done()) + " (was " + puzzles + "), rooms " + c.onClient(mc -> rooms()));
    }

    /** At once: within the few ticks the server's packet takes, the tab list still saying open. */
    private static void counted(Session c, int puzzles, String puzzle, String room) {
        c.waitUntil(room + " counted while the tab list shows it open", mc -> done() == puzzles + 1, 8);
        c.check(c.onClient(mc -> rooms()) == ROOMS + 1, "completed rooms " + c.onClient(mc -> rooms()) + ", want " + (ROOMS + 1));
        c.check(cleared(c), "the map does not read the room cleared");
        c.check(c.onClient(mc -> {
            for (Object r : (List<?>) Mod.staticCall("livemap.RoomStatus", "rooms")) {
                if (room.equals(Mod.call(r, "name"))) {
                    return (Boolean) Mod.call(r, "cleared");
                }
            }
            return false;
        }), "Autopilot's room list does not have " + room + " cleared");
        c.check(c.onClient(mc -> (Character) Mod.staticCall(SCF, "puzzleState", room)) == '✔', "puzzleState is not done");
        c.check(c.onClient(mc -> {
            Object row = ((Map<?, ?>) Mod.field("puzzlehud.PuzzleHudFeature", "PUZZLES")).get(puzzle);
            return row != null && (Character) Mod.field(row, "state") == '✔';
        }), "the Puzzle HUD row did not finish");
        c.note(room + ": puzzles " + puzzles + " -> " + (puzzles + 1) + ", rooms " + ROOMS + " -> " + (ROOMS + 1));
    }

    private static void same(Session c, int puzzles, String when) {
        c.check(c.onClient(mc -> done()) == puzzles + 1 && c.onClient(mc -> rooms()) == ROOMS + 1,
                "counted twice when " + when + ": puzzles " + c.onClient(mc -> done()) + ", rooms " + c.onClient(mc -> rooms()));
    }

    // ---- the floor ---------------------------------------------------------------------------------------------------

    private static List<Map<String, String>> rows(String blaze, String beams) {
        return List.of(Map.of("name", "Higher Or Lower", "state", blaze), Map.of("name", "Creeper Beams", "state", beams));
    }

    static void newRun(Session c) {
        c.ctx().runOnClient(mc -> {
            for (String type : new String[]{SCF, DONE_CLASS, "puzzlehud.PuzzleHudFeature"}) {
                try {
                    Object tracker = Mod.field(type, "RUN");
                    java.lang.reflect.Field f = tracker.getClass().getDeclaredField("level");
                    f.setAccessible(true);
                    f.set(tracker, null);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                } catch (AssertionError | RuntimeException e) {
                    if (!DONE_CLASS.equals(type)) {
                        throw e;
                    }
                }
            }
        });
        c.ctx().waitTicks(15);
    }

    static void summon(Session c, int n) {
        for (int i = 0; i < n; i++) {
            c.server().command("summon minecraft:blaze " + (-190 + i) + " 101 -180 {NoAI:1b,NoGravity:1b,Silent:1b,Tags:[\"pz\"]}");
        }
        c.waitUntil(n + " blazes on the client", mc -> mc.level.getEntitiesOfClass(Blaze.class,
                mc.player.getBoundingBox().inflate(80), b -> !b.isDeadOrDying()).size() == n, 200);
        c.ctx().waitTicks(15);
    }

    static void kill(Session c, int n) {
        for (int i = 0; i < n; i++) {
            c.server().command("kill @e[type=minecraft:blaze,tag=pz,limit=1]");
        }
        c.ctx().waitTicks(2);
    }

    private static BlockPos real(int[] rel) {
        return new BlockPos(-200 + rel[0], rel[1], -200 + rel[2]);
    }

    private static void set(Session c, int[][] pair, String block) {
        for (int[] rel : pair) {
            BlockPos p = real(rel);
            c.server().command("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:" + block);
        }
    }

    /** The named room in the map's first cell, corner -200,-200, rotation 0. Client thread. */
    private static void map(String name) {
        try {
            Object e = Mod.cls("roomdatabase.RoomEntry").getConstructor().newInstance();
            e.getClass().getField("name").set(e, name);
            e.getClass().getField("type").set(e, "PUZZLE");
            e.getClass().getField("shape").set(e, "1x1");
            // as the room database has them: these two rooms hold one secret, the other puzzle rooms none
            e.getClass().getField("secrets").setInt(e, name.endsWith("Blaze") || "Tic Tac Toe".equals(name) ? 1 : 0);
            Array.set(Mod.field(MAP, "roomEntryGrid"), 0, e);
        } catch (ReflectiveOperationException x) {
            throw new AssertionError(x);
        }
        Array.set(Mod.field(MAP, "grid"), 0, Mod.enumValue(MAP + "$Tile", "ROOM"));
        ((int[]) Mod.field(MAP, "rotationGrid"))[0] = 0;
        ((int[]) Mod.field(MAP, "clayXGrid"))[0] = -200;
        ((int[]) Mod.field(MAP, "clayZGrid"))[0] = -200;
        Mod.setField(MAP, "rotationVersion", (Integer) Mod.field(MAP, "rotationVersion") + 1);
        Mod.setField(MAP, "groupsDirty", true);
        Mod.setField(MAP, "lastScanAtMs", Long.MAX_VALUE); // the world scan must not rewrite the cell
    }

    private static void inRoom(Session c, String room, Runnable body) {
        Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "ChatPuzzleDone", false)
                .with("puzzlehud.PuzzleHudConfig", "Enabled", true).with("puzzlesolvers.BlazeSolverConfig", "Enabled", false)
                .with("puzzlesolvers.BeamsSolverConfig", "Enabled", false);
        try (set) {
            c.server().command("forceload add -201 -201 -137 -169");
            c.ctx().waitTicks(10);
            c.server().command("fill -200 99 -200 -140 99 -170 minecraft:stone");
            built(c);
            c.server().command("tp @a -185.5 100 -185.5");
            c.waitUntil("on the floor", mc -> mc.player.onGround() && mc.player.getX() < -180, 200);
            sidebar(c, "template", "dungeon", "floor", "F7", "cleared", 28);
            dungeon(c, "rooms", ROOMS, "puzzles", rows(OPEN, OPEN));
            c.onClient(mc -> {
                HxBatCases.newRunNow();
                return null;
            });
            newRun(c);
            c.onClient(mc -> {
                Mod.setField(MAP, "bossLatched", false);
                Mod.setField("secrets.DungeonState", "bossPhaseActive", false);
                map(room);
                return null;
            });
            c.waitUntil("standing in the room with the score read", mc -> (Integer) Mod.staticCall(MAP, "currentRoomIndex") == 0
                    && rooms() == ROOMS && done() == 0, 200);
            c.ctx().waitTicks(30);
            body.run();
        } finally {
            c.onClient(mc -> {
                Array.set(Mod.field(MAP, "grid"), 0, Mod.enumValue(MAP + "$Tile", "UNKNOWN"));
                Array.set(Mod.field(MAP, "roomEntryGrid"), 0, null);
                Mod.setField(MAP, "groupsDirty", true);
                Mod.setField(MAP, "lastScanAtMs", 0L);
                return null;
            });
            c.server().command("kill @e[type=minecraft:blaze,tag=pz]");
            c.server().command("fill -200 69 -200 -170 84 -170 minecraft:air");
            c.server().command("tp @a -419.5 151 -419.5");
            hub(c);
            c.onClient(mc -> {
                Mod.staticCall("secrets.DungeonRun", "resetForTest");
                return null;
            });
            c.server().command("forceload remove -201 -201 -137 -169");
            c.ctx().waitTicks(20);
        }
    }
}
