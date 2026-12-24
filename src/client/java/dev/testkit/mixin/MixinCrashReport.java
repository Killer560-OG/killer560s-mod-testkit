package dev.testkit.mixin;

import net.minecraft.CrashReport;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The test server's cut of the same name, for the client: a crash report nobody asked for, 2 s of every boot. */
@Mixin(CrashReport.class)
public class MixinCrashReport {

    @Inject(method = "preload", at = @At("HEAD"), cancellable = true)
    private static void testkit$noWarmUp(CallbackInfo ci) {
        ci.cancel();
    }
}
