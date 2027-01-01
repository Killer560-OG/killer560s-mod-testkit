package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An auto puzzle's first click after a landing it did not cause (mod {@code AutoPuzzleUtil.freshClick}): Auto Clear's warp, a
 * teammate's leap, the maze's own pads. The auto reads its target again every tick, so it waits the quiet tick after the
 * server's move and the turn tick, never the gate's 6-tick teleport settle.
 * <ul>
 *   <li>{@code 93-solve-tictactoe-1223-landing}: he waits out of reach while the computer moves and a server teleport puts him
 *   in front of the board, once per move. Every square must be clicked within 3 ticks (7 with the settle), and every click
 *   must count on the board: none may be lost to the teleport.</li>
 *   <li>{@code 93-solve-threeweirdos-1223-landing}: the first talk within 3 ticks of the teleport next to the weirdos.</li>
 *   <li>{@code 93-solve-teleportmaze-1223-chest}: the chest click within 4 ticks of the end pad's teleport (6 with the settle):
 *   two of them are the walk into reach.</li>
 * </ul>
 */
public final class SimPuzzleLanding1223Tests {

    private static final String AUTO_CONFIG = "com.killer560.hub.autopuzzles.AutoPuzzlesConfig";
    private static final String SOLVER = "com.killer560.hub.puzzlesolvers.TicTacToeSolverFeature";
    private static final String SIM = "com.killer560.hub.roomsim.puzzles.SimTicTacToePuzzle";
    private static final String LIVE_MAP = "com.killer560.hub.livemap.LiveMapFeature";
    private static final String TICKS = "com.killer560.hub.util.SessionRecorderSink";
    /** The mod's tick in a click line: "(tick 1384, 7 tick(s) into the visit)" or "tick=2414". */
    private static final Pattern TICK = Pattern.compile("tick[= ](\\d+)");

    /** The mod's tick of his last jump over 4 blocks, read at START_CLIENT_TICK, where the autos run and the gate looks. */
    private static volatile long landed = -1;
    private static Vec3 prev;
    private static boolean hooked;

    private SimPuzzleLanding1223Tests() {
    }

    private static void hook(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            landed = -1;
            prev = null;
            if (hooked) {
                return;
            }
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(c -> {
                Vec3 now = c.player == null ? null : c.player.position();
                if (now != null && prev != null && now.distanceToSqr(prev) > 16) {
                    landed = (Long) ModUnderTest.staticCall(TICKS, "tick");
                }
                prev = now;
            });
        });
    }

    /** A server teleport, as a warp's landing is; nothing waits for it here. */
    private static void send(ClientGameTestContext ctx, double[] spot) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            server.execute(() -> server.getPlayerList().getPlayer(id).teleportTo(spot[0], spot[1], spot[2]));
        });
    }

    /** Only the case and the room move him: the auto's own warps and walks have the gate's waiver already. */
    private static void ownMoves(Object auto, boolean on) {
        ModUnderTest.set(auto, "setEtherwarpReposition", on);
        ModUnderTest.set(auto, "setAutoPuzzlePathingEnabled", on);
    }

    /** Reads the click lines off the log: how many ticks after each landing the first one went. */
    private abstract static class Landing extends SolveExtra {
        private final String click;
        private final int limit;
        private final int least;
        private long seen;
        private long judged = -1;
        final List<Long> gaps = new ArrayList<>();
        final List<String> bad = new ArrayList<>();
        int clicks;

        Landing(String click, int limit, int least) {
            this.click = click;
            this.limit = limit;
            this.least = least;
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            hook(ctx);
            seen = LogTap.mark();
        }

        final void read() {
            long now = LogTap.mark();
            for (String l : LogTap.since(seen)) {
                Matcher m = TICK.matcher(l);
                if (l.contains(click) && m.find()) {
                    clicks++;
                    if (landed != judged) {
                        judged = landed;
                        gaps.add(Long.parseLong(m.group(1)) - landed);
                    }
                }
            }
            seen = now;
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            read();
        }

        @Override
        boolean satisfied() {
            return gaps.size() >= least;
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            read();
            SimPuzzleSpeedTests.say(name, summary());
            if (gaps.size() < least) {
                bad.add("only " + gaps.size() + " landing(s) with a click");
            }
            for (long g : gaps) {
                if (g < 1 || g > limit) {
                    bad.add("the click went " + g + " tick(s) after the landing (limit " + limit + ")");
                }
            }
            if (solvedAt < 0) {
                bad.add("the room was never solved");
            }
            return bad.isEmpty() ? null : String.join("; ", bad) + " (" + summary() + ")";
        }

        @Override
        String summary() {
            return "ticks from each landing to its first click: " + gaps + ", " + clicks + " click(s) in all";
        }
    }

    // ---- Tic Tac Toe ---------------------------------------------------------------------------------------------------

    private static BlockPos cell(int i) {
        int[] cr = (int[]) ModUnderTest.staticCall(LIVE_MAP, "currentRoomClayAndRotation");
        return cr == null ? null : (BlockPos) ModUnderTest.staticCall(SOLVER, "cellPos",
                new Class<?>[]{int.class, int[].class}, new Object[]{i, cr});
    }

    /** The way the board faces, off any square that still has its button; null while the board is not on the client. */
    private static Direction facing(Minecraft mc) {
        for (int i = 0; i < 9; i++) {
            BlockPos at = cell(i);
            BlockState s = at == null ? null : mc.level.getBlockState(at);
            if (s != null && s.getBlock() instanceof ButtonBlock) {
                return s.getValue(BlockStateProperties.HORIZONTAL_FACING);
            }
        }
        return null;
    }

    public static final class TicTacToe extends SimPuzzleSolveTests.Base {
        public TicTacToe() {
            super(new SimPuzzleSolveTests.Spec("tictactoe-1223-landing", "Tic Tac Toe", "setAutoTicTacToeEnabled",
                    "isAutoTicTacToeEnabled", "TicTacToeSolverConfig", "SimTicTacToePuzzle", 0, false, 90,
                    SimPuzzleSolveTests.Approach.NONE, "TicTacToeSolverFeature.getBestMove"));
        }

        @Override
        SolveExtra extra() {
            return new Landing("TicTacToe: clicked BlockPos", 3, 3) {
                double[] front;
                double[] away;
                boolean out = true;
                int since;
                int marks;

                @Override
                void configure(Object auto, Object cheat) {
                    ownMoves(auto, false);
                }

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    ctx.waitFor(mc -> facing(mc) != null, 400);
                    double[][] at = ctx.computeOnClient(mc -> {
                        Direction d = facing(mc);
                        BlockPos mid = cell(4);
                        double[] far = null;
                        for (int n = 9; n < 15 && far == null; n++) {
                            far = SimPuzzleSolveTests.floorNear(mc, mid.relative(d, n));
                        }
                        return new double[][]{SimPuzzleSolveTests.floorNear(mc, mid.relative(d, 3)), far};
                    });
                    front = at[0];
                    away = at[1];
                    if (front == null) {
                        throw new AssertionError("no floor three blocks in front of the board");
                    }
                    SimPuzzleSolveTests.teleport(ctx, name, away, "out of the board's reach");
                    super.beforeAutoOn(ctx);
                }

                private void leave(ClientGameTestContext ctx, int t) {
                    send(ctx, away);
                    out = true;
                    since = t;
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (solvedAt >= 0) {
                        return;
                    }
                    if (out) {
                        // Past the settle of the way out, and only once it is his move.
                        if (t - since > 12 && ctx.computeOnClient(mc -> ModUnderTest.staticCall(SOLVER, "getBestMove") != null)) {
                            send(ctx, front);
                            out = false;
                            since = t;
                        }
                        return;
                    }
                    read();
                    int now = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM, "playerMarksForTest"));
                    if (now > marks) {
                        marks = now;
                        leave(ctx, t);
                    } else if (t - since > 60) {
                        bad.add("no move counted within 60 ticks of a landing");
                        leave(ctx, t);
                    }
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    String base = super.verdict(ctx, solvedAt);
                    String lost = clicks == gaps.size() ? null : clicks + " clicks for " + gaps.size() + " moves: one was lost";
                    return base == null ? lost : lost == null ? base : base + "; " + lost;
                }
            };
        }
    }

    // ---- Three Weirdos and the maze's chest ----------------------------------------------------------------------------

    public static final class ThreeWeirdos extends SimPuzzleSolveTests.Base {
        public ThreeWeirdos() {
            super(new SimPuzzleSolveTests.Spec("threeweirdos-1223-landing", "Three Weirdos", "setAutoWeirdosEnabled",
                    "isAutoWeirdosEnabled", "WeirdosSolverConfig", "SimWeirdosPuzzle", SimPuzzleSolveTests.AOTV_SLOT, false, 60,
                    SimPuzzleSolveTests.Approach.NEAR_WEIRDOS, "WeirdosSolverFeature.getCorrectChestPos",
                    "WeirdosSolverFeature.getWrongChestCount"));
        }

        @Override
        SolveExtra extra() {
            return new Landing("Weirdos: talked to", 3, 1) {
                boolean released;

                @Override
                void configure(Object auto, Object cheat) {
                    ownMoves(auto, released);
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    read();
                    if (!released && clicks >= 3) {
                        released = true; // the right chest may be out of reach from here: the auto goes to it itself
                        ctx.runOnClient(mc -> ownMoves(ModUnderTest.config(AUTO_CONFIG), true));
                    }
                }
            };
        }
    }

    public static final class MazeChest extends SimPuzzleSolveTests.Base {
        public MazeChest() {
            super(new SimPuzzleSolveTests.Spec("teleportmaze-1223-chest", "Teleport Maze", "setAutoTeleportMazeEnabled",
                    "isAutoTeleportMazeEnabled", "TeleportMazeSolverConfig", "SimTeleportMazePuzzle",
                    SimPuzzleSolveTests.AOTV_SLOT, false, 60, SimPuzzleSolveTests.Approach.WALK_ONTO_START_PAD,
                    "TeleportMazeSolverFeature.getVisited", "TeleportMazeSolverFeature.getTeleportSeq"));
        }

        @Override
        SolveExtra extra() {
            return new Landing("block click sent: Block{minecraft:chest}", 4, 1) {
            };
        }
    }
}
