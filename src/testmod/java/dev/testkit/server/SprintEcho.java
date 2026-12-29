package dev.testkit.server;

import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * {@code testkit sprintecho on|off}: a server a round trip away, for a player who starts to sprint. Its copy of his shared
 * flags from before the start (sprint bit off; sent for a sneak let go a tick earlier) reaches him right after the start, and
 * its copies from after the start ({@link dev.testkit.server.mixin.MixinServerEntitySync}) only {@link #HOLD} ticks later.
 */
public final class SprintEcho {

    private static final int HOLD = 3;
    private static final int FLAGS_ID = 0, SPRINT_BIT = 8;

    static volatile boolean on;
    static volatile int sent;
    private static int holdUntil = -1;

    private SprintEcho() {
    }

    /** On the server thread, before the server applies his START_SPRINTING. */
    public static void starting(ServerPlayer player) {
        if (!on) {
            return;
        }
        byte flags = 0;
        List<SynchedEntityData.DataValue<?>> values = player.getEntityData().getNonDefaultValues();
        if (values != null) {
            for (SynchedEntityData.DataValue<?> v : values) {
                if (v.id() == FLAGS_ID) {
                    flags = (Byte) v.value();
                }
            }
        }
        player.connection.send(new ClientboundSetEntityDataPacket(player.getId(), List.of(
                new SynchedEntityData.DataValue<>(FLAGS_ID, EntityDataSerializers.BYTE, (byte) (flags & ~SPRINT_BIT)))));
        sent++;
        holdUntil = player.level().getServer().getTickCount() + HOLD;
    }

    public static boolean holds(ServerPlayer player) {
        return on && player.level().getServer().getTickCount() < holdUntil;
    }
}
