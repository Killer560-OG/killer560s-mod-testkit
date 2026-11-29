package dev.testkit.harness;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * GrimAC 2.3.74's BadPacketsJ, replayed on the client's own outbound packets so a scenario sees the fault on every run
 * instead of only when the anticheat's log is read (grim-autopilot-flag-1016).
 *
 * <p>BadPacketsJ (javap of {@code ac.grim.grimac.checks.impl.badpackets.BadPacketsJ}, 1.21+ client on a 1.21+ server, no
 * tick skipping): a {@code use_item} carries its own rotation, and the server holds every use until the tick's packet.
 * A second use in the same tick with a DIFFERENT rotation from the one before it flags once per use still held; and at the
 * tick packet, the last use's rotation must be the one the player now has (the movement packet's, or the last one told
 * when it carries none). A vanilla client always sends the use at the look its movement packet then reports.
 *
 * <p>Two replays run side by side. {@link #violations()} reads the packets at {@code Connection.send} (chained onto
 * {@link PacketTrace#tap}, keeps whatever tap was there). {@link #wireViolations()} reads them where they are written to
 * the channel ({@code MixinConnection}'s {@code doSendPacket} hook): the order the server gets. They differ only while
 * something withholds packets after {@code Connection.send} was called (Blink Charge), and then the wire one is the
 * truth (mw-autocharge-noblink-1129). Start, run, stop, read.
 */
public final class UseRotationWatch {

    private static final Replay SENT = new Replay();
    private static final Replay WIRE = new Replay();
    private static volatile boolean recording;
    private static java.util.function.Consumer<Packet<?>> chained;

    private UseRotationWatch() {
    }

    /** Client thread. */
    public static void start() {
        SENT.reset();
        WIRE.reset();
        if (!recording) {
            java.util.function.Consumer<Packet<?>> before = PacketTrace.tap;
            chained = before;
            PacketTrace.tap = p -> {
                if (recording) {
                    SENT.onPacket(p);
                }
                java.util.function.Consumer<Packet<?>> c = chained;
                if (c != null) {
                    c.accept(p);
                }
            };
        }
        recording = true;
    }

    /** Client thread. Puts back the tap that was there at {@link #start}. */
    public static void stop() {
        if (recording) {
            recording = false;
            PacketTrace.tap = chained;
            chained = null;
        }
    }

    /** From {@code MixinConnection} as a packet is written to the channel. Any thread, in wire order. */
    public static void onWritten(Packet<?> packet) {
        if (recording) {
            WIRE.onPacket(packet);
        }
    }

    /** What would have flagged, one line each ("tick N: ..."), by the order of {@code Connection.send} calls. */
    public static List<String> violations() {
        return SENT.violations();
    }

    /** The same replay by the order the packets were written to the channel; {@link #wireUses()} says it saw any. */
    public static List<String> wireViolations() {
        return WIRE.violations();
    }

    /** Uses seen since {@link #start} - so a clean result can be told from one that saw nothing. */
    public static int uses() {
        return SENT.uses();
    }

    public static int wireUses() {
        return WIRE.uses();
    }

    private static final class Replay {
        private final List<String> violations = new ArrayList<>();
        private final List<float[]> held = new ArrayList<>();
        private boolean known;
        private float yaw;
        private float pitch;
        private int ticks;
        private int uses;
        /** An accept_teleportation went last: the next movement packet is the teleport's answer, which Grim does not take
         *  as a tick packet (GrimProcessor.isTickPacket: lastPacketWasTeleport) - it moves the rotation and checks nothing. */
        private boolean teleportAnswer;
        /** A tick packet (movement) went since the last client_tick_end; without one the tick end is the tick packet. */
        private boolean movedThisTick;

        synchronized void reset() {
            violations.clear();
            held.clear();
            known = false;
            teleportAnswer = false;
            movedThisTick = false;
            ticks = 0;
            uses = 0;
        }

        synchronized List<String> violations() {
            return List.copyOf(violations);
        }

        synchronized int uses() {
            return uses;
        }

        synchronized void onPacket(Packet<?> packet) {
            if (packet instanceof ServerboundUseItemPacket u) {
                uses++;
                float y = dev.testkit.compat.McPackets.useItemYRot(u);
                float p = dev.testkit.compat.McPackets.useItemXRot(u);
                if (!held.isEmpty()) {
                    float[] last = held.get(held.size() - 1);
                    if (last[0] != y || last[1] != p) {
                        violations.add(String.format(Locale.ROOT, "tick %d: use %d at %.2f/%.2f follows use %.2f/%.2f in "
                                + "the same tick (%d held)", ticks, uses, y, p, last[0], last[1], held.size()));
                        held.clear();
                    }
                }
                held.add(new float[]{y, p});
            } else if (packet instanceof ServerboundMovePlayerPacket m) {
                if (m.hasRotation()) {
                    yaw = m.getYRot(yaw);
                    pitch = m.getXRot(pitch);
                    known = true;
                }
                if (teleportAnswer) {
                    teleportAnswer = false;
                } else {
                    movedThisTick = true;
                    tickPacket("move");
                }
            } else if (packet instanceof ServerboundAcceptTeleportationPacket) {
                teleportAnswer = true;
            } else if (packet instanceof ServerboundClientTickEndPacket) {
                if (!movedThisTick) {
                    tickPacket("tick-end");
                }
                movedThisTick = false;
                ticks++;
            }
        }

        private void tickPacket(String what) {
            if (held.isEmpty()) {
                return;
            }
            float[] last = held.get(held.size() - 1);
            if (known && (last[0] != yaw || last[1] != pitch)) {
                violations.add(String.format(Locale.ROOT, "tick %d: use at %.2f/%.2f, then the %s packet reports %.2f/%.2f "
                        + "(%d use(s) held)", ticks, last[0], last[1], what, yaw, pitch, held.size()));
            }
            held.clear();
        }
    }
}
