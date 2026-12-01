package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Mod puzzle-audit-1130 (killer560 2026-11-30: "take a look at every single puzzle and every single wasted tick").
 * <ul>
 *   <li>{@code 93-solve-waterboard-afterclick}: Hypixel dropped 83-87% of the warps Auto Water used the tick after a
 *   lever click (each resent 6-10 ticks later); two ticks after, every one landed. The sim drops a sneaking AOTV use one
 *   server tick or less after a block click ({@code SimAbilities.setTestDropWarpAfterClick}). The case proves levers
 *   were clicked and warps followed clicks, then asks that the model dropped none and no warp was resent. A mod before
 *   the fix has its warps dropped.</li>
 *   <li>{@code 93-solve-tictactoe-1130-nochest} (1130b): Tic Tac Toe must skip a secret whose block holds no chest.</li>
 * </ul>
 */
public final class SimPuzzleAudit1130Tests {
    private SimPuzzleAudit1130Tests() {
    }

    private static final String SIM_ABILITIES = "com.killer560.hub.roomsim.SimAbilities";

    public static final class WaterAfterClick extends SimPuzzleSolveTests.Base {
        public WaterAfterClick() {
            super(new SimPuzzleSolveTests.Spec("waterboard-afterclick", "Water Board", "setAutoWaterEnabled",
                    "isAutoWaterEnabled", "WaterSolverConfig", "SimWaterPuzzle", 0, false, 60,
                    SimPuzzleSolveTests.Approach.NONE, "WaterSolverFeature.nextClick", "WaterSolverFeature.getCountedClicks"));
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                long seen;
                int clicks;
                int warpsAfterClick;
                int resends;
                boolean armed;

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ABILITIES, "setTestDropWarpAfterClick",
                            new Class<?>[]{boolean.class}, new Object[]{true}));
                    armed = true;
                    seen = LogTap.mark();
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    long now = LogTap.mark();
                    for (String l : LogTap.since(seen)) {
                        if (l.contains("Water: lever click sent between")) {
                            clicks++;
                        } else if (l.contains("Water: lever") && l.contains("warping onto")) {
                            warpsAfterClick++;
                        } else if (l.contains("Water:") && l.contains("sending the use again")) {
                            resends++;
                        }
                    }
                    seen = now;
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    int dropped = armed ? ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_ABILITIES,
                            "warpsDroppedAfterClick")) : -1;
                    ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ABILITIES, "setTestDropWarpAfterClick",
                            new Class<?>[]{boolean.class}, new Object[]{false}));
                    List<String> bad = new ArrayList<>();
                    if (clicks < 2 || warpsAfterClick < 1) {
                        bad.add("nothing tested: " + clicks + " sneaking lever click(s), " + warpsAfterClick
                                + " warp(s) after one");
                    }
                    if (dropped != 0) {
                        bad.add(dropped + " warp(s) used the tick after a lever click (dropped, as on Hypixel)");
                    }
                    if (solvedAt < 0) {
                        bad.add("the sim never called the puzzle complete");
                    }
                    String line = "clicks " + clicks + ", warps after a click " + warpsAfterClick + ", dropped " + dropped
                            + ", resent " + resends + ", solved at " + solvedAt;
                    SimPuzzleSpeedTests.say(name, line);
                    return bad.isEmpty() ? null : String.join("; ", bad) + " (" + line + ")";
                }
            };
        }
    }

    // ------------------------------------------------------------------ puzzle-audit-1130b

    /**
     * {@code 93-solve-tictactoe-1130-nochest}: Tic Tac Toe with its secret grabbed, but the secret's chest turned to stone
     * bricks before the auto starts. On killer560's 11-30 runs the auto clicked such a block three times, 12 ticks apart.
     * It must name the missing chest ("no chest at") and send no chest click, and still finish the board.
     */
    private static final java.util.concurrent.atomic.AtomicInteger REPLACED = new java.util.concurrent.atomic.AtomicInteger(-1);

    public static final class TicTacToeNoChest extends SimPuzzleSolveTests.Base {
        public TicTacToeNoChest() {
            super(new SimPuzzleSolveTests.Spec("tictactoe-1130-nochest", "Tic Tac Toe", "setAutoTicTacToeEnabled",
                    "isAutoTicTacToeEnabled", "TicTacToeSolverConfig", "SimTicTacToePuzzle", 0, false, 90,
                    SimPuzzleSolveTests.Approach.NONE, "TicTacToeSolverFeature.getBestMove"));
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                long seen;
                int replaced = -1;
                int chestClicks;
                boolean named;

                @Override
                void configure(Object auto, Object cheat) {
                    ModUnderTest.set(auto, "setTicTacToeAuraChestEnabled", true);
                    ModUnderTest.set(cheat, "setSecretAuraEnabled", true);
                    ModUnderTest.set(cheat, "setAuraChests", true);
                    ModUnderTest.call(cheat, "setAuraRange", new Class<?>[]{double.class}, new Object[]{4.5});
                }

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    REPLACED.set(-1);
                    ctx.runOnClient(mc -> {
                        var server = mc.getSingleplayerServer();
                        net.minecraft.core.BlockPos c = mc.player.blockPosition();
                        server.execute(() -> {
                            var level = server.overworld();
                            int n = 0;
                            for (net.minecraft.core.BlockPos b : net.minecraft.core.BlockPos.betweenClosed(
                                    c.offset(-32, -12, -32), c.offset(32, 12, 32))) {
                                if (level.getBlockState(b).getBlock() instanceof net.minecraft.world.level.block.ChestBlock) {
                                    level.setBlockAndUpdate(b, net.minecraft.world.level.block.Blocks.STONE_BRICKS
                                            .defaultBlockState());
                                    n++;
                                }
                            }
                            REPLACED.set(n);
                        });
                    });
                    ctx.waitTicks(5);
                    replaced = REPLACED.get();
                    seen = LogTap.mark();
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    long now = LogTap.mark();
                    for (String l : LogTap.since(seen)) {
                        if (l.contains("TicTacToe: clicked the secret chest")) {
                            chestClicks++;
                        } else if (l.contains("TicTacToe: no chest at")) {
                            named = true;
                        }
                    }
                    seen = now;
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    String line = replaced + " chest(s) turned to stone bricks, " + chestClicks + " chest click(s), named "
                            + named + ", solved at " + solvedAt;
                    SimPuzzleSpeedTests.say(name, line);
                    List<String> bad = new ArrayList<>();
                    if (replaced < 1) {
                        bad.add("no chest found to take away - nothing tested");
                    }
                    if (chestClicks > 0) {
                        bad.add(chestClicks + " click(s) on a secret block with no chest");
                    }
                    if (!named) {
                        bad.add("the auto never said the chest is missing");
                    }
                    if (solvedAt < 0) {
                        bad.add("the board was never finished");
                    }
                    return bad.isEmpty() ? null : String.join("; ", bad) + " (" + line + ")";
                }
            };
        }
    }
}
