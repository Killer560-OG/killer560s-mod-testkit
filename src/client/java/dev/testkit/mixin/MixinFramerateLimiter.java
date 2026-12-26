package dev.testkit.mixin;

import dev.testkit.harness.Speed;
import net.minecraft.client.FramerateLimiter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The wait between two frames, which {@link Speed} leaves out in a listed class. */
@Mixin(FramerateLimiter.class)
public abstract class MixinFramerateLimiter {

    @Inject(method = "limitDisplayFPS", at = @At("HEAD"))
    private static void testkit$frame(int limit, CallbackInfo ci) {
        Speed.frame(limit);
    }
}
