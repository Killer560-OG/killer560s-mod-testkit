package dev.testkit.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;

import net.fabricmc.fabric.impl.client.gametest.context.ClientGameTestContextImpl;
import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Screenshots in a run with Sodium. Fabric's {@code takeScreenshot} draws the level once more outside a frame, where
 * Sodium throws "Global terrain uniforms have not been updated". Those draws are skipped then, so the picture is the last
 * frame the game drew. {@code render} takes no arguments since 26.3.
 */
@Mixin(value = ClientGameTestContextImpl.class, remap = false)
public class MixinGametestScreenshot {

    @Unique
    private static final boolean testkit$DRAW = !FabricLoader.getInstance().isModLoaded("sodium");

    @WrapWithCondition(method = "*", remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/client/renderer/GameRenderer;update(Lnet/minecraft/client/DeltaTracker;)V"))
    private static boolean testkit$update(GameRenderer renderer, DeltaTracker delta) {
        return testkit$DRAW;
    }

    @WrapWithCondition(method = "*", remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/client/renderer/GameRenderer;extract(Lnet/minecraft/client/DeltaTracker;Z)V"))
    private static boolean testkit$extract(GameRenderer renderer, DeltaTracker delta, boolean level) {
        return testkit$DRAW;
    }

    @WrapWithCondition(method = "*", remap = false, require = 0, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/client/renderer/GameRenderer;render()V"))
    private static boolean testkit$render(GameRenderer renderer) {
        return testkit$DRAW;
    }

    @WrapWithCondition(method = "*", remap = false, require = 0, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V"))
    private static boolean testkit$renderOld(GameRenderer renderer, DeltaTracker delta, boolean level) {
        return testkit$DRAW;
    }
}
