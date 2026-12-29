package dev.testkit.mixin.probe;

import dev.testkit.harness.HeldProbe;

import net.minecraft.client.KeyMapping;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Feeds {@link HeldProbe}: every act the gate refuses, and every press of his a feature found waiting. Inert without the mod. */
@Pseudo
@Mixin(targets = "com.killer560.hub.util.ActionGate", remap = false)
public abstract class ProbeActionGate {

    @Inject(method = "deny", at = @At("HEAD"), require = 0, remap = false)
    private static void testkit$deny(@Coerce Object actor, String reason, CallbackInfoReturnable<Boolean> ci) {
        HeldProbe.denied(actor, reason);
    }

    @Inject(method = "hisClickQueued", at = @At("RETURN"), require = 0, remap = false)
    private static void testkit$queued(KeyMapping key, CallbackInfoReturnable<Boolean> ci) {
        if (ci.getReturnValueZ()) HeldProbe.queued(key);
    }
}
