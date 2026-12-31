package dev.testkit.mixin;

import dev.testkit.harness.SimSeed;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** {@link SimSeed#pair}'s hold on the pads of the Teleport Maze. */
@Pseudo
@Mixin(targets = "com.killer560.hub.roomsim.puzzles.TeleportMazeLinks", remap = false)
public abstract class MixinSimMazeSeed {
    @ModifyVariable(method = "draw", at = @At("HEAD"), argsOnly = true, require = 0)
    private static java.util.Random testkit$held(java.util.Random rng) {
        return SimSeed.pairOr(rng);
    }
}
