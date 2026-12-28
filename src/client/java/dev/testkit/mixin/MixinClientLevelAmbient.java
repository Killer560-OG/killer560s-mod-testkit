package dev.testkit.mixin;

import dev.testkit.harness.AmbientParticles;

import net.minecraft.client.multiplayer.ClientLevel;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** {@link AmbientParticles}. javap on the 26.3 and 26.2 merged jars: the same method on both. */
@Mixin(ClientLevel.class)
public abstract class MixinClientLevelAmbient {

    @Inject(method = "animateTick", at = @At("HEAD"), cancellable = true)
    private void testkit$noAmbient(int x, int y, int z, CallbackInfo ci) {
        if (AmbientParticles.off) {
            ci.cancel();
        }
    }
}
