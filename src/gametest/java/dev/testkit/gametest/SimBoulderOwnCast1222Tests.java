package dev.testkit.gametest;

import dev.testkit.harness.PacketTrace;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

/** boulder-fairy-ownteleport-1222: case {@code 93-solve-boulderowncast-1222}. */
public final class SimBoulderOwnCast1222Tests {

    /**
     * He right clicks his Aspect of the Void while Auto Boulder walks him: the teleport is his own, so Auto Boulder reports no
     * server correction for it, plans its walk again from where it put him, and still solves the room.
     */
    public static final class BoulderOwnCast extends SimPuzzleSolveTests.Base {
        public BoulderOwnCast() {
            super(new SimPuzzleSolveTests.Spec("boulderowncast-1222", "Boulder", "setAutoBoulderEnabled", "isAutoBoulderEnabled",
                    "BoulderSolverConfig", "SimBoulderPuzzle", SimPuzzleSolveTests.AOTV_SLOT, true, 150,
                    SimPuzzleSolveTests.Approach.NONE, "BoulderSolverFeature.getNextClick", "BoulderSolverFeature.getRemainingClicks"));
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                /** Every serverbound packet, in order (singleplayer encodes nothing, so not WireCapture). */
                final List<String> wire = new ArrayList<>();
                java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prevTap;
                boolean tapped;
                int walked;
                int tries;
                int castAt = -100;
                int clickedAt = -1; // wire size at the click, until its tick has been read
                boolean onWire;
                final List<List<String>> ticks = new ArrayList<>(); // the packets of each click's tick

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    ctx.runOnClient(mc -> step(mc, t));
                }

                private void step(Minecraft mc, int t) {
                    if (!tapped) {
                        tapped = true;
                        prevTap = PacketTrace.tap;
                        var chain = prevTap;
                        PacketTrace.tap = pk -> {
                            if (chain != null) {
                                chain.accept(pk);
                            }
                            synchronized (wire) {
                                wire.add(pk instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
                                        ? "move" : pk.getClass().getSimpleName());
                            }
                        };
                    }
                    if (clickedAt >= 0) { // the tick that just ran handled the click
                        synchronized (wire) {
                            List<String> tick = new ArrayList<>(wire.subList(clickedAt, wire.size()));
                            int end = tick.indexOf("ServerboundClientTickEndPacket");
                            tick = tick.subList(0, end < 0 ? tick.size() : end);
                            onWire |= tick.contains("ServerboundUseItemPacket")
                                    && tick.contains("move");
                            ticks.add(tick);
                        }
                        clickedAt = -1;
                    }
                    var p = mc.player;
                    boolean walking = p != null && dev.testkit.compat.McCompat.screen(mc) == null && p.onGround()
                            && Boolean.TRUE.equals(dev.testkit.gametest.mod.Mod.field("autopuzzles.AutoBoulder", "walking"));
                    walked = walking ? walked + 1 : 0;
                    if (walked >= 3 && tries < 6 && t >= castAt + 20 && !saw("Boulder: his own item's teleport")) {
                        tries++;
                        castAt = t;
                        synchronized (wire) {
                            clickedAt = wire.size();
                        }
                        net.minecraft.client.KeyMapping.click(mc.options.keyUse.getDefaultKey());
                    }
                }

                private boolean saw(String text) {
                    return LogTap.since(mark).stream().anyMatch(l -> l.contains(text));
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    if (tapped) {
                        PacketTrace.tap = prevTap;
                        tapped = false;
                    }
                    if (!onWire) {
                        return "his right click never went out in a tick of Auto Boulder's walk (nothing tested): " + summary();
                    }
                    if (saw("[Correction] Auto Boulder")) {
                        return "his own teleport was reported as a server correction";
                    }
                    return saw("Boulder: his own item's teleport") ? null
                            : "Auto Boulder never saw his teleport (nothing tested): " + summary();
                }

                @Override
                String summary() {
                    return "his clicks " + tries + ", the last at tick " + castAt + ", on the wire in a walk tick: " + onWire + " " + ticks;
                }
            };
        }
    }
}
