package dev.testkit.mixin;

import dev.testkit.harness.BenchCamera;
import dev.testkit.harness.FrameClock;
import dev.testkit.harness.KeybindHook;
import dev.testkit.harness.Speed;

import net.minecraft.client.Minecraft;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Times {@code Minecraft.tick()} for {@link FrameClock}. {@code public void tick()} on both 26.1.2 and 26.2 (javap,
 * 2026-10-05). Read-only; inert unless a bench is recording.
 * Also drives {@link Speed} and {@link BenchCamera}, the perf benches' fixed camera path (inert unless started).
 */
@Mixin(Minecraft.class)
public abstract class MixinFrameClockMinecraft {

    @Inject(method = "tick", at = @At("HEAD"))
    private void testkit$tickHead(CallbackInfo ci) {
        Speed.tick();
        FrameClock.tickHead();
        BenchCamera.tickHead((Minecraft) (Object) this);
    }

    /** Where vanilla sends his clicks (after {@code gameMode.tick}'s channel flush, before his movement packet); see {@link KeybindHook}. */
    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void testkit$keybindsHead(CallbackInfo ci) {
        KeybindHook.run((Minecraft) (Object) this);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void testkit$tickReturn(CallbackInfo ci) {
        FrameClock.tickReturn();
    }
}
