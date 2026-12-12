package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.ChatScreen;

import java.util.List;
import java.util.Set;

/**
 * puzzlefix2-1210 (mod branch puzzlefix2-1210). {@code 93-solve-beamsrejoin-1210}: Auto Beams is switched off after its first
 * pair and on again, so one pair was joined before its run; it must still end ("done", camera let go, no longer "working").
 * {@code 93-solve-mazechat-1210}: W typed into chat while Teleport Maze is at its chest, chat left open past the chest's own
 * 8 s limit; after it closes the maze still takes the chest and walks out.
 */
public final class SimPuzzleFix1210Tests {

    private static final String SIM = "com.killer560.hub.roomsim.puzzles.SimTeleportMazePuzzle";

    private SimPuzzleFix1210Tests() {
    }

    private static void beams(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                "setAutoBeamsEnabled", on));
    }

    public static final class BeamsRejoin extends SimPuzzleSolveTests.Base {
        public BeamsRejoin() {
            super(new SimPuzzleSolveTests.Spec("beamsrejoin-1210", "Creeper Beams", "setAutoBeamsEnabled",
                    "isAutoBeamsEnabled", "BeamsSolverConfig", "SimCreeperPuzzle", SimPuzzleSolveTests.TERM_SLOT, false, 60,
                    SimPuzzleSolveTests.Approach.NONE, "BeamsSolverFeature.getActivePairs",
                    "sim:SimCreeperPuzzle.connected"));
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                int offAt = -1;
                long onMark = -1;
                boolean ready;

                @Override
                boolean endsWhenSatisfied() {
                    return true;
                }

                @Override
                boolean satisfied() {
                    return ready;
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (offAt < 0) {
                        if (LogTap.since(mark).stream().anyMatch(l -> l.contains("pair 1 of 4 solved"))) {
                            offAt = t;
                            beams(ctx, false);
                        }
                        return;
                    }
                    if (onMark < 0 && t >= offAt + 10) {
                        onMark = LogTap.mark();
                        beams(ctx, true);
                    }
                    ready = onMark >= 0 && solvedAt >= 0 && t >= solvedAt + 60;
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    if (onMark < 0) {
                        return "the auto never joined a first pair - nothing was tested";
                    }
                    if (solvedAt < 0) {
                        return "the room was not solved after the auto was switched back on";
                    }
                    List<String> log = LogTap.since(onMark);
                    if (log.stream().noneMatch(l -> l.contains("Beams: done - four pairs joined"))) {
                        return "the room is solved but Auto Beams never said done (one pair was joined before its run)";
                    }
                    boolean working = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                            "com.killer560.hub.autopuzzles.AutoPuzzleActivity", "isWorking"));
                    return working ? "3 s after the solve a puzzle still reads working (other automation stays blocked)" : null;
                }

                @Override
                String summary() {
                    return "off at tick " + offAt + ", on again=" + (onMark >= 0);
                }
            };
        }
    }

    public static final class MazeChat extends SimPuzzleSolveTests.Base {
        /** Past Teleport Maze's 8 s chest limit. */
        private static final int CHAT_TICKS = 200;

        public MazeChat() {
            super(SimMazeStuck1202Tests.maze("mazechat-1210", SimPuzzleSolveTests.Approach.WALK_ONTO_START_PAD));
        }

        private static int refuse() {
            try {
                return Class.forName(SIM).getField("chestRefuse").getInt(null);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("no SimTeleportMazePuzzle.chestRefuse", e);
            }
        }

        private static void setRefuse(int n) {
            try {
                Class.forName(SIM).getField("chestRefuse").setInt(null, n);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("no SimTeleportMazePuzzle.chestRefuse", e);
            }
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                int open = -1;
                boolean closed;
                boolean done;

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    setRefuse(1); // the first chest click is refused, so he is still at the chest when chat opens
                }

                @Override
                boolean endsWhenSatisfied() {
                    return true;
                }

                @Override
                boolean satisfied() {
                    return done;
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (open < 0) {
                        if (refuse() == 0) {
                            open = t;
                            ctx.runOnClient(mc -> McCompat.setScreen(mc, new ChatScreen("", false)));
                            SimMazeLeft1202Tests.hold(Set.of("key.forward", "key.jump"));
                        }
                        return;
                    }
                    if (!closed && t >= open + CHAT_TICKS) {
                        closed = true;
                        SimMazeLeft1202Tests.hold(null);
                        ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
                    }
                    done = closed && LogTap.since(mark).stream().anyMatch(l -> l.contains("out after the last cell - done")
                            || l.contains("Teleport Maze: done"));
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    SimMazeLeft1202Tests.hold(null);
                    setRefuse(0);
                    if (open < 0) {
                        return "the auto never clicked the chest - nothing was tested";
                    }
                    if (LogTap.since(mark).stream().anyMatch(l -> l.contains("he took over with his own movement key"))) {
                        return "typing in chat read as him taking over";
                    }
                    return done ? null : "after chat closed the maze never finished its chest and walk out";
                }

                @Override
                String summary() {
                    return "chat opened at tick " + open + ", closed=" + closed + ", finished=" + done;
                }
            };
        }
    }
}
