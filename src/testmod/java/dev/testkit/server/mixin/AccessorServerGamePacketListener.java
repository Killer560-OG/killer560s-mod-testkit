package dev.testkit.server.mixin;

import net.minecraft.server.network.ServerGamePacketListenerImpl;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The newest use the server has handled and not acked yet, for an ack sent before its teleport ({@code dungeon.answers}). */
@Mixin(ServerGamePacketListenerImpl.class)
public interface AccessorServerGamePacketListener {

    @Accessor("ackBlockChangesUpTo")
    int testkit$ackUpTo();
}
