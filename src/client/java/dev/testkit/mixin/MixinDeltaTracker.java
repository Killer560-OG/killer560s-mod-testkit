package dev.testkit.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import dev.testkit.harness.FrameClock;

import net.minecraft.client.DeltaTracker;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Keeps a due client tick due while {@link FrameClock#tickWaits} says that too few frames were drawn since the last one. */
@Mixin(DeltaTracker.Timer.class)
public abstract class MixinDeltaTracker {

    @Shadow
    private float deltaTickResidual;

    @ModifyReturnValue(method = "advanceGameTime", at = @At("RETURN"))
    private int testkit$waitForFrames(int ticks) {
        if (ticks > 0 && FrameClock.tickWaits()) {
            deltaTickResidual = 0.999F;
            return 0;
        }
        return ticks;
    }
}
