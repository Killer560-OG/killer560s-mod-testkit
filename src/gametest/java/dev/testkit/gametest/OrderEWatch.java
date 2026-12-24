package dev.testkit.gametest;

import dev.testkit.harness.PacketTrace;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * GrimAC 2.3.74 experimental PacketOrderE on the wire: a {@code set_carried_item} after a use, block click, interact or
 * attack inside one server tick (a movement packet, or {@code client_tick_end} with no movement before it, ends the
 * tick). Chains {@link PacketTrace#tap}; client thread. ab2fix-1216.
 */
public final class OrderEWatch {
    private final Consumer<Packet<?>> prev;
    private final List<String> hits = new ArrayList<>();
    private String conflict;
    private boolean moved;
    private int uses;

    private OrderEWatch() {
        prev = PacketTrace.tap;
    }

    public static OrderEWatch start() {
        OrderEWatch w = new OrderEWatch();
        PacketTrace.tap = w::onSent;
        return w;
    }

    private void onSent(Packet<?> p) {
        if (prev != null) prev.accept(p);
        synchronized (hits) {
            if (p instanceof ServerboundMovePlayerPacket) {
                conflict = null;
                moved = true;
            } else if (p instanceof ServerboundClientTickEndPacket) {
                if (!moved) conflict = null;
                moved = false;
            } else if (p instanceof ServerboundUseItemPacket || p instanceof ServerboundUseItemOnPacket
                    || p instanceof ServerboundInteractPacket || p instanceof ServerboundAttackPacket) {
                conflict = p.type().id().getPath();
                uses++;
            } else if (p instanceof ServerboundSetCarriedItemPacket h && conflict != null) {
                hits.add("set_carried_item " + h.getSlot() + " after " + conflict);
            }
        }
    }

    /** Stops the tap (client thread); the swaps that followed a use / click / attack in one server tick. */
    public List<String> stop() {
        PacketTrace.tap = prev;
        synchronized (hits) {
            return List.copyOf(hits);
        }
    }

    /** Uses, block clicks, interacts and attacks seen. */
    public int uses() {
        synchronized (hits) {
            return uses;
        }
    }
}
