package dev.testkit.gametest;

import dev.testkit.harness.HypixelUseAfterClick;
import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.Event;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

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
 * None may be ignored or sent twice, and none may wait longer than the gap, or than the second tick after the clicked chest's
 * window came (the way back from a chest starts at its window). A mod that warps sooner has them ignored.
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

    /** On the client's side of the wire: each warp after a click with its item, and when that click's window (if any) came. */
    private static final class Wire {
        private static volatile Wire on;
        private static boolean hooked;
        private final Consumer<Packet<?>> tap = PacketTrace.tap;
        private final Consumer<Packet<?>> inTap = PacketTrace.inTap;
        /** {ticks from the click to the warp, ticks from the click to the first tick that began with its window in, or -1}. */
        private final List<int[]> warps = new ArrayList<>();
        private Item item;
        private int ends;
        private int openedAt;
        private volatile boolean window;

        Wire() {
            if (!hooked) {
                hooked = true;
                // Before the mod's own handlers: a window that comes in while they run is one only the next tick can act on.
                Identifier first = Identifier.fromNamespaceAndPath("testkit", "before_the_mod");
                ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(first, Event.DEFAULT_PHASE);
                ClientTickEvents.START_CLIENT_TICK.register(first, mc -> {
                    Wire w = on;
                    if (w != null) {
                        w.tickStart();
                    }
                });
            }
            on = this;
            PacketTrace.tap = p -> {
                if (tap != null) {
                    tap.accept(p);
                }
                sent(p);
            };
            PacketTrace.inTap = p -> {
                if (inTap != null) {
                    inTap.accept(p);
                }
                window |= p instanceof ClientboundOpenScreenPacket;
            };
        }

        private synchronized void tickStart() {
            if (window) {
                window = false;
                openedAt = openedAt < 0 ? ends : openedAt;
            }
        }

        private synchronized void sent(Packet<?> p) {
            var player = Minecraft.getInstance().player;
            if (p instanceof ServerboundClientTickEndPacket) {
                ends++;
            } else if (player != null && p instanceof ServerboundUseItemOnPacket) {
                item = player.getMainHandItem().isEmpty() ? null : player.getMainHandItem().getItem();
                ends = 0;
                openedAt = -1;
                window = false;
            } else if (player != null && item != null && p instanceof ServerboundUseItemPacket && player.getMainHandItem().is(item)) {
                item = null;
                if (ends > 0) {
                    warps.add(new int[]{ends, openedAt});
                }
            }
        }

        synchronized List<int[]> warps() {
            return List.copyOf(warps);
        }

        void close() {
            on = null;
            PacketTrace.tap = tap;
            PacketTrace.inTap = inTap;
        }
    }

    private static class Gap extends SolveExtra {
        private final int atLeast;
        private final String tag;
        private Wire wire;

        /** {@code atLeast}: fewer warps than this right after a click test nothing. */
        Gap(int atLeast, String tag) {
            this.atLeast = atLeast;
            this.tag = tag;
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            HypixelUseAfterClick.reset();
            HypixelUseAfterClick.sameItemGap = GAP;
            ctx.runOnClient(mc -> wire = new Wire());
        }

        @Override
        void end() {
            Wire w = wire;
            wire = null;
            if (w != null) {
                w.close();
            }
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            List<Integer> gaps = HypixelUseAfterClick.gaps();
            int ignored = HypixelUseAfterClick.gapDropped;
            HypixelUseAfterClick.reset();
            long resent = LogTap.since(mark).stream().filter(l -> l.contains(tag) && l.contains("sending the use again")).count();
            String line = "warps after a click with the same item, ticks between: " + gaps + ", ignored " + ignored + ", sent again "
                    + resent + ", solved at " + solvedAt + ", a clicked chest's window came after (-1 none): "
                    + wire.warps().stream().map(w -> w[1]).toList();
            SimPuzzleRoundTests.say(name, line);
            List<String> bad = new ArrayList<>();
            if (gaps.size() < atLeast) {
                bad.add("nothing tested: only " + gaps.size() + " warp(s) followed a click");
            }
            if (ignored > 0 || resent > 0) {
                bad.add(ignored + " warp(s) used too soon after a click and ignored, as on Hypixel (" + resent + " sent again)");
            }
            List<int[]> sent = wire.warps();
            if (!sent.stream().map(w -> w[0]).toList().equals(gaps)) {
                bad.add("the client's own count of the ticks between is " + sent.stream().map(w -> w[0]).toList());
            }
            for (int[] w : sent) {
                if (w[0] > Math.max(GAP, w[1] < 0 ? 0 : w[1] + 2)) {
                    bad.add("a warp waited longer than the gap: " + w[0] + " ticks after the click"
                            + (w[1] < 0 ? "" : ", whose window came after " + w[1]));
                }
            }
            if (solvedAt < 0) {
                bad.add("the sim never called the puzzle complete");
            }
            return bad.isEmpty() ? null : String.join("; ", bad) + " (" + line + ")";
        }
    }
}
