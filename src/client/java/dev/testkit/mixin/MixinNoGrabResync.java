package dev.testkit.mixin;

import dev.testkit.harness.OsInputGuard;

import net.minecraft.client.MouseHandler;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The game re-reads his real cursor (SDL global state) into the mouse position. A test client's own cursor warps are cancelled
 * ({@link OsInputGuard}), so that read would hand a test wherever he has the mouse instead of where the game put it.
 */
@Mixin(MouseHandler.class)
public abstract class MixinNoGrabResync {

    @Inject(method = "resyncMousePosition", at = @At("HEAD"), cancellable = true, require = 0)
    private void testkit$noResync(CallbackInfo ci) {
        if (OsInputGuard.active()) {
            OsInputGuard.blocked("MouseHandler.resyncMousePosition");
            ci.cancel();
        }
    }
}
