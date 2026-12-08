package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** boulder-stranded-1202: case {@code 93-solve-boulderstrand-1202} (the one case, nothing else of the puzzle-close set). */
public final class SimBoulderStrand1202Tests {

    /**
     * boulder-stranded-1202: he leaves a screen up (his inventory) through the whole exit, so Auto Boulder gives up at 120 s
     * still inside the room, where Auto Clear cannot etherwarp out; he closes it 3 s after the give-up. The auto must then
     * walk out of the room by itself ("Boulder: finished"). Origin: the give-up ends the auto in the pit and nothing ever
     * finishes.
     */
    public static final class BoulderStrand extends SimPuzzleSolveTests.Base {
        public BoulderStrand() {
            super(new SimPuzzleSolveTests.Spec("boulderstrand-1202", "Boulder", "setAutoBoulderEnabled", "isAutoBoulderEnabled",
                    "BoulderSolverConfig", "SimBoulderPuzzle", SimPuzzleSolveTests.AOTV_SLOT, true, 240,
                    SimPuzzleSolveTests.Approach.NONE, "BoulderSolverFeature.getNextClick", "BoulderSolverFeature.getRemainingClicks"));
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                boolean opened;
                boolean gaveUp;
                boolean finished;
                int gaveUpAt = -1;
                boolean closed;

                @Override
                boolean endsWhenSatisfied() {
                    return true;
                }

                @Override
                boolean satisfied() {
                    return finished;
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    java.util.List<String> lines = LogTap.since(mark);
                    for (String l : lines) {
                        if (l.contains("Boulder: stopped for this room")) {
                            gaveUp = true;
                        }
                        if (l.contains("Boulder: finished")) {
                            finished = true;
                        }
                    }
                    boolean exit = lines.stream().anyMatch(l -> l.contains("-> EXIT"));
                    if (exit && !opened) {
                        opened = true;
                        ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
                    }
                    // The chest window the mod closes on its own would otherwise take the player's inventory down with it
                    // (the server opens the chest after the case's first screen): he keeps one up until the give-up.
                    if (opened && !gaveUp && !closed && t % 5 == 0) {
                        ctx.runOnClient(mc -> {
                            if (dev.testkit.compat.McCompat.screen(mc) == null) {
                                dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                            }
                        });
                    }
                    if (gaveUp && gaveUpAt < 0) {
                        gaveUpAt = t;
                    }
                    if (gaveUpAt >= 0 && !closed && t >= gaveUpAt + 60) {
                        closed = true;
                        ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc, null));
                    }
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    if (!opened || !gaveUp) {
                        return "the premise never happened (screen opened " + opened + ", gave up " + gaveUp + ")";
                    }
                    return finished ? null : "gave up inside the room and never walked out (stranded)";
                }

                @Override
                String summary() {
                    return "gave up at tick " + gaveUpAt + ", walked out " + finished;
                }

                @Override
                boolean keepsWindows() {
                    return true;
                }
            };
        }
    }
}
