package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * puzzleclose-1202 / mazechest-1202: Auto Boulder and Auto Teleport Maze click their reward chest themselves; with Auto
 * Close Chest OFF the window that click opens must be closed by the puzzle (the harness is told not to close it for the
 * player), or the puzzle waits on "a screen is open" for good. With it ON the window never shows. Cases
 * {@code 93-solve-boulderclose-off-1202}, {@code ...-on-1202}, {@code 93-solve-mazeclose-off-1202}, {@code ...-on-1202}.
 */
public final class SimPuzzleClose1202Tests {

    private static final String CLOSE_CONFIG = "com.killer560.hub.autoclosechest.AutoCloseChestConfig";
    /** Ticks a window of the puzzle's own click may stay up (its close runs the tick after it arrives). */
    private static final int OPEN_MAX_TICKS = 40;

    private SimPuzzleClose1202Tests() {
    }

    private static SolveExtra closes(boolean closeOn) {
        return new SolveExtra() {
            int run;
            int maxRun;
            int windowTicks;
            boolean open;

            @Override
            boolean keepsWindows() {
                return !closeOn;
            }

            @Override
            boolean countsWindowPackets() {
                return closeOn;
            }

            @Override
            void configure(Object auto, Object cheat) {
                ModUnderTest.set(ModUnderTest.config(CLOSE_CONFIG), "setEnabled", closeOn);
                ModUnderTest.set(ModUnderTest.config(CLOSE_CONFIG), "setAuto", closeOn);
            }

            @Override
            void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                open = container;
                run = container ? run + 1 : 0;
                maxRun = Math.max(maxRun, run);
                windowTicks += container ? 1 : 0;
            }

            @Override
            boolean satisfied() {
                return !open && (closeOn || windowTicks > 0); // OFF: wait until the puzzle's own window has shown and gone
            }

            @Override
            String verdict(ClientGameTestContext ctx, int solvedAt) {
                if (!closeOn && windowTicks == 0) {
                    return "no chest window ever showed - the case proved nothing";
                }
                if (open) {
                    return "a chest window is still open after the puzzle ended";
                }
                return maxRun > OPEN_MAX_TICKS ? "a chest window stayed up " + maxRun + " ticks (over " + OPEN_MAX_TICKS + ")" : null;
            }

            @Override
            String summary() {
                return "window up " + windowTicks + " tick(s), longest " + maxRun;
            }
        };
    }

    private static SimPuzzleSolveTests.Spec boulder(String slug) {
        return new SimPuzzleSolveTests.Spec(slug, "Boulder", "setAutoBoulderEnabled", "isAutoBoulderEnabled",
                "BoulderSolverConfig", "SimBoulderPuzzle", SimPuzzleSolveTests.AOTV_SLOT, true, 90,
                SimPuzzleSolveTests.Approach.NONE, "BoulderSolverFeature.getNextClick", "BoulderSolverFeature.getRemainingClicks");
    }

    private static SimPuzzleSolveTests.Spec maze(String slug) {
        return new SimPuzzleSolveTests.Spec(slug, "Teleport Maze", "setAutoTeleportMazeEnabled",
                "isAutoTeleportMazeEnabled", "TeleportMazeSolverConfig", "SimTeleportMazePuzzle",
                SimPuzzleSolveTests.AOTV_SLOT, false, 60, SimPuzzleSolveTests.Approach.WALK_ONTO_START_PAD,
                "TeleportMazeSolverFeature.getVisited", "TeleportMazeSolverFeature.getTeleportSeq");
    }

    public static final class BoulderOff extends SimPuzzleSolveTests.Base {
        public BoulderOff() {
            super(boulder("boulderclose-off-1202"));
        }

        @Override
        SolveExtra extra() {
            return closes(false);
        }
    }

    public static final class BoulderOn extends SimPuzzleSolveTests.Base {
        public BoulderOn() {
            super(boulder("boulderclose-on-1202"));
        }

        @Override
        SolveExtra extra() {
            return closes(true);
        }
    }

    public static final class MazeOff extends SimPuzzleSolveTests.Base {
        public MazeOff() {
            super(maze("mazeclose-off-1202"));
        }

        @Override
        SolveExtra extra() {
            return closes(false);
        }
    }

    public static final class MazeOn extends SimPuzzleSolveTests.Base {
        public MazeOn() {
            super(maze("mazeclose-on-1202"));
        }

        @Override
        SolveExtra extra() {
            return closes(true);
        }
    }
}
