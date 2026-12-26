package dev.testkit.server.grimprobe;

import dev.testkit.server.hx.dungeon.HxOneLook;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@code dungeon.grimPass}: GrimAC still counts every flag but cancels no packet and sets nobody back, as Hypixel main has
 * no GrimAC. Its Timer cancels a chain's looks and tick ends past 120 ms, so the server behind it never hears them and
 * {@link HxOneLook} drops uses the client sent right.
 */
@Mixin(targets = "ac.grim.grimac.checks.Check", remap = false)
public class MixinGrimPass {

    @Inject(method = {"shouldModifyPackets", "shouldSetback", "executeViolationSetback"}, at = @At("HEAD"), cancellable = true,
            require = 0, remap = false)
    private void testkit$pass(CallbackInfoReturnable<Boolean> cir) {
        if (HxOneLook.grimPass) {
            cir.setReturnValue(false);
        }
    }
}
