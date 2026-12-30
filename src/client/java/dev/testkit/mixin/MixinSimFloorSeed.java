package dev.testkit.mixin;

import dev.testkit.harness.SimSeed;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** {@link SimSeed}'s hold on the sim's floor generator. {@code @Pseudo}: a run without the mod has no such class. */
@Pseudo
@Mixin(targets = "com.killer560.hub.roomsim.SimFloorGen", remap = false)
public abstract class MixinSimFloorSeed {
    @Shadow
    @Final
    @Mutable
    private static java.util.Random RNG;

    @Inject(method = "<clinit>", at = @At("TAIL"), require = 0)
    private static void testkit$trackRng(CallbackInfo ci) {
        if (!SimSeed.OFF) {
            RNG = new SimSeed.Tracked();
        }
    }

    @Inject(method = "planWith", at = @At("HEAD"), require = 0)
    private static void testkit$seed(CallbackInfoReturnable<Object> cir) {
        SimSeed.beforePlan(RNG);
    }

    @Inject(method = "planWith", at = @At("RETURN"), require = 0)
    private static void testkit$planned(CallbackInfoReturnable<Object> cir) {
        SimSeed.planned(cir.getReturnValue());
    }
}
