package dev.testkit.server.mixin;

import net.minecraft.CrashReport;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla fills in a whole crash report at every start (processes, disks, graphics cards) only to warm it up: 2 s. */
@Mixin(CrashReport.class)
public class MixinCrashReport {

    @Inject(method = "preload", at = @At("HEAD"), cancellable = true)
    private static void testkit$noWarmUp(CallbackInfo ci) {
        ci.cancel();
    }
}
