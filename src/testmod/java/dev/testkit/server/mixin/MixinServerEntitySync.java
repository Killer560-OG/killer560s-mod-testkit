package dev.testkit.server.mixin;

import dev.testkit.server.SprintEcho;

import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** {@link SprintEcho}: his flags and attributes stay dirty, and go out together, once the hold ends. */
@Mixin(ServerEntity.class)
public class MixinServerEntitySync {

    @Shadow
    @Final
    private Entity entity;

    @Inject(method = "sendDirtyEntityData", at = @At("HEAD"), cancellable = true)
    private void testkit$holdSync(CallbackInfo ci) {
        if (entity instanceof ServerPlayer p && SprintEcho.holds(p)) {
            ci.cancel();
        }
    }
}
