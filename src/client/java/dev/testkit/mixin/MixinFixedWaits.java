package dev.testkit.mixin;

import dev.testkit.harness.FixedWaits;

import net.fabricmc.fabric.impl.client.gametest.context.ClientGameTestContextImpl;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Counts every fixed wait ({@link FixedWaits}); waitFor and waitTick do not go through here. */
@Mixin(value = ClientGameTestContextImpl.class, remap = false)
public class MixinFixedWaits {

    @Inject(method = "waitTicks", remap = false, at = @At("HEAD"))
    private void testkit$count(int ticks, CallbackInfo ci) {
        FixedWaits.count(ticks);
    }
}
