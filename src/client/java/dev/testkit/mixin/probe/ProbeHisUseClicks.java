package dev.testkit.mixin.probe;

import dev.testkit.harness.HeldProbe;

import net.minecraft.client.Minecraft;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Feeds {@link HeldProbe}: Auto Clear counts his waiting right clicks itself, past ActionGate. Inert without the mod. */
@Pseudo
@Mixin(targets = "com.killer560.hub.autoclear.AutoClearFeature", remap = false)
public abstract class ProbeHisUseClicks {

    @Inject(method = "hisUseClicksQueued", at = @At("RETURN"), require = 0, remap = false)
    private static void testkit$queued(Minecraft client, CallbackInfoReturnable<Integer> ci) {
        if (ci.getReturnValueI() > 0) HeldProbe.queued(client.options.keyUse);
    }
}
