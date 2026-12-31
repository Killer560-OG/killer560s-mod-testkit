package dev.testkit.harness;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;

/** Stand-in for a mod that cancels clicks on a terminal's upper stand as the connection sends them. Off unless a case says. */
public final class ClickEater {
    public static volatile boolean on;
    public static volatile int eaten;

    private ClickEater() {
    }

    public static boolean eats(Packet<?> packet) {
        if (!on) {
            return false;
        }
        int id = packet instanceof ServerboundInteractPacket i ? i.entityId() : packet instanceof ServerboundAttackPacket a ? a.entityId() : -1;
        var level = Minecraft.getInstance().level;
        var e = id < 0 || level == null ? null : level.getEntity(id);
        if (e == null || !e.getName().getString().contains("Inactive Terminal")) {
            return false;
        }
        eaten++;
        return true;
    }
}
