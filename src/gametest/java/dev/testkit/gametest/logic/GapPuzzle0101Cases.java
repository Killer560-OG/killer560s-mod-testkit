package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import java.util.function.BooleanSupplier;

/**
 * run18-0101 (alpha clear 18, 01-01 2:10 AM): Higher Blaze, visited while Tic Tac Toe's board waited, was left on the map's
 * check while Auto Blaze still walked to the room's chest. The trip to the board took that walk's landing for its own
 * arrival and he stood in Blaze for 30 s, after which the board was given up (286, never 300).
 */
final class GapPuzzle0101Cases {
    private static final String F = "autosecret.AutoSecretFeature";
    private static final String H = "autopuzzles.PuzzleHooks";

    private GapPuzzle0101Cases() {
    }

    private static Object phase(String name) {
        return Mod.enumValue(F + "$Phase", name);
    }

    private static boolean held(String phase, String target, String gapRoom) {
        Mod.setField(F, "phase", phase(phase));
        Mod.setField(F, "target", target);
        Mod.setField(F, "tttGapRoom", gapRoom);
        return (Boolean) Mod.staticCall(F, "holdForPuzzle");
    }

    static void gapPuzzle(LogicCase c) throws Exception {
        String[] fields = {"pilot", "phase", "target", "tttGapRoom", "gapPuzzle", "puzzleHoldSaid", "status"};
        Object[] before = new Object[fields.length];
        for (int i = 0; i < fields.length; i++) {
            before[i] = Mod.staticField(F, fields[i]);
        }
        Object working = Mod.staticField(H, "working");
        try {
            Mod.setField(H, "working", (BooleanSupplier) () -> true);
            Mod.setField(F, "pilot", true);
            Mod.setField(F, "gapPuzzle", "Tic Tac Toe");
            c.eq("a puzzle visited on a gap is waited for while its auto works", true,
                    held("PUZZLE_WAIT", "Higher Blaze", "Higher Blaze"));
            c.eq("the board's own auto never holds the gap it opened", false, held("PUZZLE_WAIT", "Tic Tac Toe", "Old Trap"));
            c.eq("nor a decision made out on the gap", false, held("DECIDE", "Higher Blaze", "Old Trap"));
            Mod.setField(H, "working", (BooleanSupplier) () -> false);
            c.eq("and nothing holds once the auto is done", false, held("PUZZLE_WAIT", "Higher Blaze", "Higher Blaze"));
        } finally {
            Mod.setField(H, "working", working);
            for (int i = 0; i < fields.length; i++) {
                Mod.setField(F, fields[i], before[i]);
            }
        }
    }
}
