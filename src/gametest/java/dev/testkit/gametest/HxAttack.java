package dev.testkit.gametest;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;

/** A left click on an entity on the wire: its own packet on 26.3, an interact packet on 26.2. */
public final class HxAttack {

    private HxAttack() {
    }

    public static boolean is(Packet<?> p) {
        return p.getClass().getSimpleName().equals("ServerboundAttackPacket") || p instanceof ServerboundInteractPacket;
    }
}
