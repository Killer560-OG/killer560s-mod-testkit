package dev.testkit.server.mixin;

import dev.testkit.server.compat.McServer;
import dev.testkit.server.hx.HxBridge;
import dev.testkit.server.hx.dungeon.HxOneLook;

import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** {@link HxOneLook}: the uses Hypixel main would not run are dropped here, unanswered. */
@Mixin(ServerGamePacketListenerImpl.class)
public class MixinServerOneLook {

    @Inject(method = "handleUseItem", at = @At("HEAD"), cancellable = true)
    private void testkit$oneLook(ServerboundUseItemPacket packet, CallbackInfo ci) {
        if (HxBridge.onServerThread() && HxOneLook.drops(McServer.useYaw(packet), McServer.usePitch(packet))) {
            ci.cancel();
        }
    }

    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void testkit$oneLookMove(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (HxBridge.onServerThread()) {
            HxOneLook.next();
        }
    }

    @Inject(method = "handleClientTickEnd", at = @At("HEAD"))
    private void testkit$oneLookTickEnd(ServerboundClientTickEndPacket packet, CallbackInfo ci) {
        if (HxBridge.onServerThread()) {
            HxOneLook.next();
        }
    }
}
