package dev.testkit.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.platform.FramerateLimitTracker;

import dev.testkit.harness.IdleLimit;
import dev.testkit.harness.Speed;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Someone is always at a test client's keyboard, and its window is never minimized; see {@link IdleLimit}. Also {@link Speed#frames}. */
@Mixin(FramerateLimitTracker.class)
public abstract class MixinFramerateLimitTracker {

    @Shadow
    public abstract void onInputReceived();

    @Inject(method = "getThrottleReason", at = @At("HEAD"))
    private void testkit$inputJustNow(CallbackInfoReturnable<FramerateLimitTracker.FramerateThrottleReason> cir) {
        if (!IdleLimit.on) {
            onInputReceived();
        }
    }

    @ModifyReturnValue(method = "getFramerateLimit", at = @At("RETURN"))
    private int testkit$frames(int limit) {
        return Speed.frames(limit);
    }

    @ModifyExpressionValue(method = "getThrottleReason", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/Window;isIconified()Z"))
    private boolean testkit$notMinimized(boolean minimized) {
        return minimized && IdleLimit.on;
    }
}
