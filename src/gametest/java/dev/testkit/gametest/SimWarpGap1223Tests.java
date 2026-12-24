package dev.testkit.gametest;

import dev.testkit.harness.HypixelUseAfterClick;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Mod water-refusedwarps-1223 (killer560's 12-23 11:52 AM run: Hypixel ignored five of Auto Water Board's own warps, each used
 * two ticks after a lever click made with the same AOTV). The server here ignores every warp used fewer than {@link #GAP} client
 * tick ends after a block click with its item ({@link HypixelUseAfterClick#sameItemGap}) while the auto plays the whole puzzle:
 * <ul>
 *   <li>{@code 93-solve-waterboard-warpgap1223}: Water Board, the warps that follow a lever click;</li>
 *   <li>{@code 93-solve-waterboard-togglesneak1223}: the same with Toggle Sneak on and him sneaking when the auto starts. The key is
 *   a toggle then: a warp that waits must not press it twice, and a landing has to press it to let go;</li>
 *   <li>{@code 93-solve-tictactoe-warpgap1223}: Tic Tac Toe with its secret chest, the warp that follows the first button.</li>
 * </ul>
 * None may be ignored or sent twice, and none may wait longer than the gap. A mod that warps sooner has them ignored.
 */
public final class SimWarpGap1223Tests {
    static final int GAP = 3;

    private SimWarpGap1223Tests() {
    }

    private static SimPuzzleSolveTests.Spec water(String slug) {
        return new SimPuzzleSolveTests.Spec(slug, "Water Board", "setAutoWaterEnabled",
                "isAutoWaterEnabled", "WaterSolverConfig", "SimWaterPuzzle", 0, false, 60,
                SimPuzzleSolveTests.Approach.NONE, "WaterSolverFeature.nextClick", "WaterSolverFeature.getCountedClicks");
    }

    public static final class Water extends SimPuzzleSolveTests.Base {
        public Water() {
            super(water("waterboard-warpgap1223"));
        }

        @Override
        SolveExtra extra() {
            return new Gap(2, "Water: ");
        }
    }

    public static final class WaterToggleSneak extends SimPuzzleSolveTests.Base {
        public WaterToggleSneak() {
            super(water("waterboard-togglesneak1223"));
        }

        @Override
        SolveExtra extra() {
            return new Gap(2, "Water: ") {
                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    super.beforeAutoOn(ctx);
                    ctx.runOnClient(mc -> {
                        mc.options.toggleCrouch().set(true);
                        mc.options.keyShift.setDown(true);
                    });
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    String bad = super.verdict(ctx, solvedAt);
                    ctx.runOnClient(mc -> {
                        mc.options.toggleCrouch().set(false);
                        mc.options.keyShift.setDown(false);
                    });
                    return bad;
                }
            };
        }
    }

    public static final class TicTacToe extends SimPuzzleSolveTests.Base {
        public TicTacToe() {
            super(new SimPuzzleSolveTests.Spec("tictactoe-warpgap1223", "Tic Tac Toe", "setAutoTicTacToeEnabled",
                    "isAutoTicTacToeEnabled", "TicTacToeSolverConfig", "SimTicTacToePuzzle", 0, false, 90,
                    SimPuzzleSolveTests.Approach.NONE, "TicTacToeSolverFeature.getBestMove"));
        }

        @Override
        SolveExtra extra() {
            return new Gap(1, "TicTacToe: ") {
                @Override
                void configure(Object auto, Object cheat) {
                    ModUnderTest.set(auto, "setTicTacToeAuraChestEnabled", true);
                }
            };
        }
    }

    private static class Gap extends SolveExtra {
        private final int atLeast;
        private final String tag;

        /** {@code atLeast}: fewer warps than this right after a click test nothing. */
        Gap(int atLeast, String tag) {
            this.atLeast = atLeast;
            this.tag = tag;
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            HypixelUseAfterClick.reset();
            HypixelUseAfterClick.sameItemGap = GAP;
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            List<Integer> gaps = HypixelUseAfterClick.gaps();
            int ignored = HypixelUseAfterClick.gapDropped;
            HypixelUseAfterClick.reset();
            long resent = LogTap.since(mark).stream().filter(l -> l.contains(tag) && l.contains("sending the use again")).count();
            String line = "warps after a click with the same item, ticks between: " + gaps + ", ignored " + ignored + ", sent again "
                    + resent + ", solved at " + solvedAt;
            SimPuzzleRoundTests.say(name, line);
            List<String> bad = new ArrayList<>();
            if (gaps.size() < atLeast) {
                bad.add("nothing tested: only " + gaps.size() + " warp(s) followed a click");
            }
            if (ignored > 0 || resent > 0) {
                bad.add(ignored + " warp(s) used too soon after a click and ignored, as on Hypixel (" + resent + " sent again)");
            }
            if (gaps.stream().anyMatch(g -> g > GAP)) {
                bad.add("a warp waited longer than the gap");
            }
            if (solvedAt < 0) {
                bad.add("the sim never called the puzzle complete");
            }
            return bad.isEmpty() ? null : String.join("; ", bad) + " (" + line + ")";
        }
    }
}
