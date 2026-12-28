package dev.testkit.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;

import dev.testkit.compat.McWindowOs;
import dev.testkit.harness.OsInputGuard;

import org.lwjgl.sdl.SDLVideo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 26.3: the test window is created NOT_FOCUSABLE with SDL's activate-on-show/raise hints off, and never takes a mouse
 * grab - see {@link OsInputGuard}. javap 26.3: {@code private long createWindow(GpuBackend, int, int, String)} passes
 * the window flags (0x2020, no HIDDEN, so SDL shows it activated) as the 4th argument of
 * {@code GpuBackend.createWindow(String, int, int, long)}; {@code private void updateWindowMouseGrab()} calls
 * {@code SDL_SetWindowMouseGrab(JZ)Z}.
 */
@Mixin(Window.class)
public abstract class MixinNoGrabWindow {

    @Inject(method = "createWindow", at = @At("HEAD"))
    private void testkit$noActivateHints(CallbackInfoReturnable<Long> cir) {
        if (OsInputGuard.active()) {
            McWindowOs.beforeCreate();
        }
    }

    @ModifyArg(method = "createWindow", at = @At(value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/device/GpuBackend;createWindow(Ljava/lang/String;IIJ)J"), index = 3)
    private long testkit$notFocusable(long flags) {
        return OsInputGuard.active() ? flags | SDLVideo.SDL_WINDOW_NOT_FOCUSABLE : flags;
    }

    @ModifyArg(method = "createWindow", at = @At(value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/device/GpuBackend;createWindow(Ljava/lang/String;IIJ)J"), index = 3)
    private long testkit$hiddenUntilPlaced(long flags) {
        return testkit$readTile() != null ? flags | SDLVideo.SDL_WINDOW_HIDDEN | SDLVideo.SDL_WINDOW_BORDERLESS : flags;
    }

    @Inject(method = "<init>*", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;setMode()V"))
    private void testkit$tileBeforeMode(CallbackInfo ci) {
        int[] t = testkit$readTile();
        if (t != null && t.length == 4) {
            x = windowedX = t[0];
            y = windowedY = t[1];
            width = windowedWidth = t[2];
            height = windowedHeight = t[3];
        }
    }

    @Inject(method = "<init>*", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;refreshFramebufferSize()V"))
    private void testkit$showPlaced(CallbackInfo ci) {
        int[] t = testkit$readTile();
        if (t != null && t.length == 4) {
            SDLVideo.SDL_SetWindowBordered(handle, false); // setMode() may have put the frame back
            SDLVideo.SDL_SetWindowSize(handle, t[2], t[3]);
            SDLVideo.SDL_SetWindowPosition(handle, t[0], t[1]);
            SDLVideo.SDL_ShowWindow(handle);
            SDLVideo.SDL_SyncWindow(handle);
        }
    }

    @WrapOperation(method = "updateWindowMouseGrab", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/sdl/SDLVideo;SDL_SetWindowMouseGrab(JZ)Z", remap = false))
    private boolean testkit$noMouseGrab(long handle, boolean grab, Operation<Boolean> op) {
        if (grab && OsInputGuard.active()) {
            OsInputGuard.blocked("SDL_SetWindowMouseGrab");
            return op.call(handle, false);
        }
        return op.call(handle, grab);
    }

    // Placement: hidden until Minecraft has applied its own position, so the first visible frame is already on the
    // test monitor. The constructor centers on the primary monitor in setMode(), which reads these fields.
    @Shadow private int x;
    @Shadow private int y;
    @Shadow private int width;
    @Shadow private int height;
    @Shadow private int windowedX;
    @Shadow private int windowedY;
    @Shadow private int windowedWidth;
    @Shadow private int windowedHeight;
    @Shadow @Final private long handle;

    @Unique
    private static int[] testkit$readTile() {
        String file = System.getProperty("testkit.windowRectFile");
        if (file == null || OsInputGuard.hiddenWindow()) {
            return null;
        }
        try {
            String text = Files.readString(Path.of(file)).trim();
            if (text.equals("hidden")) {
                return new int[0]; // never shown: the test monitor is switched off
            }
            String[] p = text.split(",");
            return new int[] {Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3])};
        } catch (IOException | RuntimeException e) {
            return null; // no placer: the window stays where Minecraft puts it
        }
    }
}
