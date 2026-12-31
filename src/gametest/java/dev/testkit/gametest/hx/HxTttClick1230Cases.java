package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;

import static dev.testkit.gametest.hx.HxKit.*;
import static dev.testkit.gametest.hx.HxPuzzleDone1226Cases.*;

/**
 * ttt-lastclick-1230: Tic Tac Toe is done the tick his deciding click is sent, not when Hypixel's line comes ~3 s later. The
 * board is nine stone buttons with concrete marks behind them; the server here keeps a pressed button, so a click it "takes"
 * is the case removing that button.
 * <ul>
 *   <li>1230-hx-tttclick-hand: one square left after his click is done in the click's own tick (map, score, Puzzle HUD,
 *       Autopilot), white until the secret is taken, then green; Hypixel's line adds nothing.</li>
 *   <li>1230-hx-tttclick-lost: a button the server never takes withdraws it; a fail line does too.</li>
 *   <li>1230-hx-tttclick-losing: a click that lets the computer win, one on its turn and an early one never count; a
 *       winning third in a row does.</li>
 *   <li>1230-hx-tttclick-auto: Auto Tic Tac Toe's own click counts the same.</li>
 * </ul>
 */
final class HxTttClick1230Cases {

    private static final String SCF = "scorecalc.ScoreCalculatorFeature";
    private static final String MAP = "livemap.LiveMapFeature";
    private static final String DONE_CLASS = "dungeon.PuzzleDone";
    private static final String SCANNER = "livemap.DungeonMapScanner";
    private static final String AUTO = "autopuzzles.AutoPuzzlesConfig";
    private static final int[] CLAY = {-200, -200, 0};
    private static final int ROOMS = 10;
    /** His turn, 7 marks: O at 5 or 8 both leave the computer nothing. */
    private static final String SAFE = "XOXXO.OX.";
    /** His turn, 7 marks: O at 6 lets the computer take 8 for a diagonal. */
    private static final String LOSING = "XOOOXX.X.";

    private HxTttClick1230Cases() {
    }

    static void register(Session s) {
        s.test("1230-hx-tttclick-hand", c -> once(c, "Tic Tac Toe", () -> board(c, () -> hand(c))));
        s.test("1230-hx-tttclick-lost", c -> once(c, "Tic Tac Toe", () -> board(c, () -> lost(c))));
        s.test("1230-hx-tttclick-losing", c -> once(c, "Tic Tac Toe", () -> board(c, () -> losing(c))));
        s.test("1230-hx-tttclick-auto", c -> once(c, "Tic Tac Toe", () -> board(c, () -> auto(c))));
    }

    private static void hand(Session c) {
        lay(c, SAFE);
        int puzzles = c.onClient(mc -> done());
        c.check(!cleared(c), "the room reads cleared before his click");
        String atClick = click(c, 5);
        c.check(atClick.equals(want(c, puzzles)), "not done in the click's own tick: " + atClick + ", want " + want(c, puzzles));
        c.waitUntil("Autopilot to read the puzzle finished", mc -> (Boolean) Mod.staticCall("autosecret.Autopilot",
                "puzzleFinished", Mod.staticCall("livemap.RoomStatus", "room", "Tic Tac Toe")), 3);
        take(c, 5);
        c.ctx().waitTicks(60);
        is(c, "STATE_CLEARED", "with the server's button gone and the secret not taken");
        c.check(c.onClient(mc -> done()) == puzzles + 1, "the score lost the puzzle again");
        c.hx().chat("PUZZLE SOLVED! HxMateA tied Tic Tac Toe! Good job!");
        c.ctx().waitTicks(5);
        c.check(c.onClient(mc -> done()) == puzzles + 1 && c.onClient(mc -> rooms()) == ROOMS + 1,
                "counted twice on the solved line: puzzles " + c.onClient(mc -> done()) + ", rooms " + c.onClient(mc -> rooms()));
        bar(c);
        c.ctx().waitTicks(40);
        bar(c);
        c.ctx().waitTicks(2);
        is(c, "STATE_GREEN", "with the action bar at 1/1");
        c.note("done at the click, white, green at 1/1 secrets");
    }

    private static void lost(Session c) {
        lay(c, SAFE);
        int puzzles = c.onClient(mc -> done());
        c.check(click(c, 5).equals(want(c, puzzles)), "not done at the click");
        c.ctx().waitTicks(8);
        c.check(cleared(c), "withdrawn too early");
        c.waitUntil("a click the server never took withdrawn", mc -> !(Boolean) Mod.staticCall(MAP, "isRoomCleared", 0), 60);
        c.ctx().waitTicks(3);
        c.check(c.onClient(mc -> done()) == puzzles && c.onClient(mc -> rooms()) == ROOMS,
                "still scored: puzzles " + c.onClient(mc -> done()) + ", rooms " + c.onClient(mc -> rooms()));
        c.check(hud(c) != '✔', "the Puzzle HUD row stayed finished");
        c.check(c.onClient(mc -> ((List<?>) Mod.staticCall(DONE_CLASS, "doneRooms")).isEmpty()), "still in doneRooms");
        // taken this time, then lost after all
        c.check(click(c, 5).equals(want(c, puzzles)), "not done at the second click");
        take(c, 5);
        c.hx().chat("PUZZLE FAIL! HxMateA lost Tic Tac Toe! Yikes!");
        c.waitUntil("taken back after PUZZLE FAIL", mc -> !(Boolean) Mod.staticCall(MAP, "isRoomCleared", 0), 20);
        c.note("unanswered click withdrawn; fail line takes it back");
    }

    private static void losing(Session c) {
        int puzzles = c.onClient(mc -> done());
        lay(c, LOSING);
        never(c, 6, puzzles, "a click that lets the computer win");
        lay(c, "XOXXO..O.");
        lay(c, "XO.XO....");
        never(c, 5, puzzles, "a click on the computer's turn");
        lay(c, "X.X.O.O.X");
        never(c, 3, puzzles, "an early click that wins nothing");
        lay(c, "XX.OO...X");
        String atClick = click(c, 5);
        c.check(atClick.equals(want(c, puzzles)), "three in a row not done at the click: " + atClick);
        c.note("losing, off-turn and early clicks never done; winning move done");
    }

    private static void auto(Session c) {
        lay(c, "XOXXO.O..");
        int puzzles = c.onClient(mc -> done());
        try (HxKit.Settings on = new HxKit.Settings(c).with(AUTO, "AutoPuzzlesMasterEnabled", true)
                .with(AUTO, "AutoTicTacToeEnabled", true).with(AUTO, "EtherwarpReposition", false)) {
            // Seen with no move first, then the computer's mark makes it his turn.
            c.ctx().waitTicks(30);
            c.check(!cleared(c), "done on the computer's turn");
            long since = c.hx().head();
            mark(c, 7, 'X');
            c.waitUntil("the auto's click counted", mc -> (Boolean) Mod.staticCall(MAP, "isRoomCleared", 0), 100);
            c.ctx().waitTicks(2);
            c.check(!c.hx().events(since, "use_block").isEmpty(), "no click reached the server");
            c.check(c.onClient(mc -> done()) == puzzles + 1, "not scored: " + c.onClient(mc -> done()));
            c.note("auto's click: done with no mark and no line from the server");
        }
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

    /** Map state, score puzzles, score state and HUD row, read on the client thread. */
    private static String now() {
        Object row = ((Map<?, ?>) Mod.field("puzzlehud.PuzzleHudFeature", "PUZZLES")).get("tic tac toe");
        return "map " + Mod.staticCall(SCANNER, "stateAt", 0) + " puzzles " + done() + " score "
                + Mod.staticCall(SCF, "puzzleState", "Tic Tac Toe") + " hud " + (row == null ? "-" : Mod.field(row, "state"));
    }

    private static String want(Session c, int puzzles) {
        return "map " + state(c, "STATE_CLEARED") + " puzzles " + (puzzles + 1) + " score ✔ hud ✔";
    }

    private static char hud(Session c) {
        return c.onClient(mc -> (Character) Mod.field(((Map<?, ?>) Mod.field("puzzlehud.PuzzleHudFeature", "PUZZLES"))
                .get("tic tac toe"), "state"));
    }

    private static boolean cleared(Session c) {
        return c.onClient(mc -> (Boolean) Mod.staticCall(MAP, "isRoomCleared", 0));
    }

    private static void is(Session c, String state, String when) {
        c.check(mapState(c) == state(c, state), "not " + state + " " + when + ": " + mapState(c));
    }

    private static void never(Session c, int square, int puzzles, String what) {
        click(c, square);
        c.ctx().waitTicks(5);
        c.check(!cleared(c) && c.onClient(mc -> done()) == puzzles, what + " counted: " + c.onClient(mc -> now()));
    }

    private static void bar(Session c) {
        c.onClient(mc -> {
            Mod.staticCall(MAP, "onActionBar", "§71/1 Secrets");
            return null;
        });
    }

    // ---- the board ---------------------------------------------------------------------------------------------------

    private static BlockPos real(int x, int y, int z) {
        return (BlockPos) Mod.staticCall("puzzlesolvers.PuzzleCoords", "real", x, y, z, CLAY);
    }

    private static BlockPos cell(Session c, int i, int x) {
        return c.onClient(mc -> real(x, 72 - i / 3, 17 - i % 3));
    }

    private static void set(Session c, BlockPos p, String block) {
        c.server().command("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:" + block);
    }

    /** One square: its mark on the wall, or its button. */
    private static void mark(Session c, int i, char mark) {
        BlockPos button = cell(c, i, 8);
        set(c, cell(c, i, 7), mark == 'X' ? "red_concrete" : mark == 'O' ? "lime_concrete" : "stone");
        set(c, button, "air");
        if (mark == '.') {
            set(c, button, "stone_button[face=wall,facing=east]");
        }
    }

    private static void lay(Session c, String cells) {
        for (int i = 0; i < 9; i++) {
            mark(c, i, cells.charAt(i));
        }
        c.ctx().waitTicks(5);
    }

    /** The server takes the click: the button goes and the mark shows. */
    private static void take(Session c, int i) {
        mark(c, i, 'O');
        c.ctx().waitTicks(3);
    }

    /** His own right click on square {@code i}; returns what reads done before the tick ends. */
    private static String click(Session c, int i) {
        BlockPos p = cell(c, i, 8);
        c.waitUntil("the button there", mc -> mc.level.getBlockState(p).getBlock() instanceof ButtonBlock, 40);
        Vec3 face = new Vec3(p.getX() + 0.1, p.getY() + 0.5, p.getZ() + 0.5);
        TriggerTiming.look(c, face);
        c.ctx().waitTicks(3);
        return c.onClient(mc -> {
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(face, Direction.EAST, p, false));
            return now();
        });
    }

    private static void board(Session c, Runnable body) {
        BlockPos middle = c.onClient(mc -> real(8, 71, 16));
        String floor = (middle.getX() - 2) + " " + 69 + " " + (middle.getZ() - 4) + " " + (middle.getX() + 7) + " " + 69
                + " " + (middle.getZ() + 4);
        try (HxKit.Settings off = new HxKit.Settings(c).with("puzzlesolvers.TicTacToeSolverConfig", "Enabled", false)) {
            c.server().command("fill " + floor + " minecraft:stone");
            c.server().command("tp @a " + (middle.getX() + 3.5) + " 70 " + (middle.getZ() + 0.5) + " 90 0");
            c.waitUntil("in front of the board", mc -> mc.player.onGround() && mc.player.getY() < 71, 200);
            tab(c, "template", "dungeon", "rooms", ROOMS, "puzzles", List.of(Map.of("name", "Tic Tac Toe", "state", "§r§e✦")));
            c.waitUntil("the Puzzle HUD row", mc -> ((Map<?, ?>) Mod.field("puzzlehud.PuzzleHudFeature", "PUZZLES"))
                    .containsKey("tic tac toe"), 100);
            body.run();
        }
    }
}
