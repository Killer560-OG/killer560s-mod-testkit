package dev.testkit.mixin;

import com.mojang.blaze3d.platform.NativeImage;

import net.fabricmc.fabric.impl.client.gametest.context.ClientGameTestContextImpl;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.function.Function;

/** Fabric's takeScreenshot never closes the picture it saved: 8.3 MB of native memory each at 1080p, 34 GB after one video case. */
@Mixin(value = ClientGameTestContextImpl.class, remap = false)
public class MixinScreenshotClose {

    @ModifyVariable(method = "doTakeScreenshot", remap = false, at = @At("HEAD"), argsOnly = true)
    private Function<NativeImage, ?> testkit$close(Function<NativeImage, ?> save) {
        return img -> {
            try (img) {
                return save.apply(img);
            }
        };
    }
}
