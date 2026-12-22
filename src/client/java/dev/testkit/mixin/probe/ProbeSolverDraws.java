package dev.testkit.mixin.probe;

import dev.testkit.harness.SolverDrawProbe;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.world.phys.AABB;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * {@link SolverDrawProbe}: the three places {@code SolverEspRender} hands geometry to the renderer, i.e. past its own
 * Highlight switch (and, for a strip, past the two-point minimum). Read-only; targets the mod by name, inert without it.
 */
@Pseudo
@Mixin(targets = "com.killer560.hub.puzzlesolvers.SolverEspRender", remap = false)
public abstract class ProbeSolverDraws {

    private static final String SOLVER = "Lcom/killer560/hub/puzzlesolvers/SolverEspConfig$Solver;";
    private static final String CTX = "Lnet/fabricmc/fabric/api/client/rendering/v1/level/LevelRenderContext;";
    private static final String CAMERA = "Lcom/killer560/hub/compat/McRender;inCameraSpace";

    @Inject(method = "renderOutlineBox(" + SOLVER + "I" + CTX + "Lnet/minecraft/world/phys/AABB;FFFFF)V",
            at = @At(value = "INVOKE", target = CAMERA), require = 0, remap = false)
    private static void testkit$outline(@Coerce Object solver, int slot, LevelRenderContext context, AABB box, float r,
                                        float g, float b, float a, float thickness, CallbackInfo ci) {
        SolverDrawProbe.box("OUTLINE", solver, slot, box, r, g, b);
    }

    @Inject(method = "renderFilledBox(" + SOLVER + "I" + CTX + "Lnet/minecraft/world/phys/AABB;FFFF)V",
            at = @At(value = "INVOKE", target = CAMERA), require = 0, remap = false)
    private static void testkit$filled(@Coerce Object solver, int slot, LevelRenderContext context, AABB box, float r,
                                       float g, float b, float a, CallbackInfo ci) {
        SolverDrawProbe.box("FILLED", solver, slot, box, r, g, b);
    }

    @Inject(method = "renderLineStrip(" + SOLVER + "I" + CTX + "Ljava/util/List;FFFFF)V",
            at = @At(value = "INVOKE", target = CAMERA), require = 0, remap = false)
    private static void testkit$strip(@Coerce Object solver, int slot, LevelRenderContext context, List<?> points, float r,
                                      float g, float b, float a, float thickness, CallbackInfo ci) {
        SolverDrawProbe.line(solver, slot, points, r, g, b);
    }
}
