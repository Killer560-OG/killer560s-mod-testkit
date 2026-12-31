package dev.testkit.mixin;

import dev.testkit.harness.FreshSneakEye;
import dev.testkit.harness.HypixelUseAfterClick;

import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@link HypixelUseAfterClick}. {@code public void handleUseItemOn(ServerboundUseItemOnPacket)} and {@code public void
 * handleUseItem(ServerboundUseItemPacket)} - javap on the 26.1.2 and 26.2 merged jars, the same on both. Each is entered
 * twice, first on the network thread (which reschedules it onto the server thread) and then on the server thread; only
 * the second is looked at.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class MixinServerGamePacketListenerUse {

    @Inject(method = "handleUseItemOn", at = @At("HEAD"))
    private void testkit$recordClick(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        if (HypixelUseAfterClick.on() && self.player != null && self.player.level().getServer().isSameThread()) {
            HypixelUseAfterClick.onUseItemOn(self.player, packet);
        }
        if (FreshSneakEye.enabled && self.player != null && self.player.level().getServer().isSameThread()) {
            FreshSneakEye.before(self.player);
        }
    }

    @Inject(method = "handleUseItemOn", at = @At("RETURN"))
    private void testkit$clickDone(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        if (self.player != null && self.player.level().getServer().isSameThread()) {
            FreshSneakEye.after(self.player);
        }
    }

    /** {@code public void handleClientTickEnd(ServerboundClientTickEndPacket)} (javap 26.1.2 and 26.2): the end of the
     *  client tick a right click's two halves are sent in. */
    @Inject(method = "handleClientTickEnd", at = @At("HEAD"))
    private void testkit$tickEnd(ServerboundClientTickEndPacket packet, CallbackInfo ci) {
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        if (HypixelUseAfterClick.on() && self.player != null && self.player.level().getServer().isSameThread()) {
            HypixelUseAfterClick.onMove();
        }
        if (FreshSneakEye.enabled && self.player != null && self.player.level().getServer().isSameThread()) {
            FreshSneakEye.onTickEnd(self.player);
        }
        if (dev.testkit.harness.WarpDrop.oneLook && self.player != null && self.player.level().getServer().isSameThread()) {
            dev.testkit.harness.WarpDrop.nextLook();
        }
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void testkit$lateUses(CallbackInfo ci) {
        dev.testkit.harness.WarpDrop.tickLate();
    }

    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void testkit$moved(net.minecraft.network.protocol.game.ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        if (dev.testkit.harness.WarpDrop.oneLook && self.player != null && self.player.level().getServer().isSameThread()) {
            dev.testkit.harness.WarpDrop.nextLook();
        }
    }

    @Inject(method = "handleUseItem", at = @At("HEAD"), cancellable = true)
    private void testkit$dropUse(ServerboundUseItemPacket packet, CallbackInfo ci) {
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        if ((dev.testkit.harness.WarpDrop.dropAt >= 0 || dev.testkit.harness.WarpDrop.oneLook
                || dev.testkit.harness.WarpDrop.plainDropAt >= 0) && self.player != null && self.player.level().getServer().isSameThread()
                && dev.testkit.harness.WarpDrop.drop(self.player, dev.testkit.compat.McPackets.useItemYRot(packet),
                        dev.testkit.compat.McPackets.useItemXRot(packet))) {
            if (!dev.testkit.harness.WarpDrop.oneLook && !dev.testkit.harness.WarpDrop.unanswered) { // Hypixel main never acks a use its one-look rule drops
                self.ackBlockChangesUpTo(dev.testkit.compat.McPackets.useItemSequence(packet));
            }
            ci.cancel();
            return;
        }
        if (self.player != null && self.player.level().getServer().isSameThread()
                && dev.testkit.harness.WarpDrop.hold(() -> self.handleUseItem(packet))) {
            ci.cancel();
            return;
        }
        if (HypixelUseAfterClick.on() && self.player != null && self.player.level().getServer().isSameThread()
                && HypixelUseAfterClick.dropUse(self.player, packet)) {
            self.ackBlockChangesUpTo(dev.testkit.compat.McPackets.useItemSequence(packet));
            ci.cancel();
            return;
        }
        if (FreshSneakEye.enabled && self.player != null && self.player.level().getServer().isSameThread()) {
            FreshSneakEye.before(self.player);
        }
    }

    @Inject(method = "handleUseItem", at = @At("RETURN"))
    private void testkit$useDone(ServerboundUseItemPacket packet, CallbackInfo ci) {
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        if (self.player != null && self.player.level().getServer().isSameThread()) {
            FreshSneakEye.after(self.player);
        }
    }
}
