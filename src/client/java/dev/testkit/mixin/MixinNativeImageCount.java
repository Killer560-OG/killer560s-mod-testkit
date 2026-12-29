package dev.testkit.mixin;

import com.mojang.blaze3d.platform.NativeImage;

import dev.testkit.harness.OpenImages;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Counts open images for 1228-ui-screenshot-memory. The two constructors named are the ones that hold pixels. */
@Mixin(NativeImage.class)
public class MixinNativeImageCount {

    @Shadow private long pixels;

    @Inject(method = {"<init>(Lcom/mojang/blaze3d/platform/NativeImage$Format;IIZ)V",
            "<init>(Lcom/mojang/blaze3d/platform/NativeImage$Format;IIZJ)V"}, at = @At("RETURN"))
    private void testkit$open(CallbackInfo ci) {
        OpenImages.COUNT.incrementAndGet();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void testkit$closed(CallbackInfo ci) {
        if (pixels != 0) OpenImages.COUNT.decrementAndGet();
    }
}
