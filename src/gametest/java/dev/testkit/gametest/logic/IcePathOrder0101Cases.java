package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.List;

/**
 * 0101-logic-icepath-order: from row 3 col 4 of Hypixel's board nine pushes reach the exit and ten reach it in less time
 * (long slides). With Auto Ice Path on the solver takes the ten; with it off, and from the silverfish's start, the fewest.
 */
final class IcePathOrder0101Cases {
    private static final String F = "puzzlesolvers.IcePathSolverFeature";
    private static final String CFG = "autopuzzles.AutoPuzzlesConfig";
    private static final int[][] WALLS = {{0, 5}, {1, 1}, {2, 4}, {2, 12}, {3, 0}, {3, 16}, {9, 15}, {10, 1}, {10, 10}, {10, 15},
            {11, 2}, {11, 11}, {15, 6}, {15, 10}, {16, 2}, {16, 13}};

    private IcePathOrder0101Cases() {
    }

    private static int pushes(int row, int col) {
        Mod.setField(F, "silverfishCell", new int[]{row, col});
        Mod.staticCall(F, "solve", new int[]{0, 0, 0});
        return ((List<?>) Mod.staticCall(F, "getPath")).size() - 1;
    }

    static void order(LogicCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.skip("order", "Auto Puzzles are cheat-only");
            return;
        }
        boolean[][] board = (boolean[][]) Mod.field(F, "board");
        Mod.staticCall(F, "reset");
        for (int[] w : WALLS) {
            board[w[0]][w[1]] = true;
        }
        try (AutoCloseable master = Mod.with(CFG, "AutoPuzzlesMasterEnabled", true)) {
            try (AutoCloseable auto = Mod.with(CFG, "AutoIcePathEnabled", false)) {
                c.eq("auto off: the fewest pushes", 9, pushes(3, 4));
            }
            try (AutoCloseable auto = Mod.with(CFG, "AutoIcePathEnabled", true)) {
                c.eq("auto on: one push more, less time", 10, pushes(3, 4));
                c.eq("auto on: the start's own solution stays", 10, pushes(15, 15));
            }
        } finally {
            Mod.staticCall(F, "reset");
        }
    }
}
