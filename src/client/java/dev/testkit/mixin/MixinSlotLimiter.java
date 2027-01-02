package dev.testkit.mixin;

import dev.testkit.harness.SlotLimiter;

import io.netty.channel.ChannelFutureListener;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** {@link SlotLimiter}: the same place other mods cancel a packet. */
@Mixin(Connection.class)
public class MixinSlotLimiter {

    @Inject(method = "sendPacket", at = @At("HEAD"), cancellable = true, require = 0)
    private void testkit$limitSlot(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (SlotLimiter.drops(packet)) {
            ci.cancel();
        }
    }
}
