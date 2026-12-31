package dev.testkit.mixin;

import dev.testkit.harness.SimSeed;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** {@link SimSeed#pair}'s hold on the Boulder arrangement. */
@Pseudo
@Mixin(targets = "com.killer560.hub.roomsim.puzzles.SimBoulderPuzzle", remap = false)
public abstract class MixinSimBoulderSeed {
    @Shadow
    @Final
    private static java.util.List<String> PATTERNS;

    @ModifyVariable(method = "generate", at = @At("HEAD"), argsOnly = true, require = 0)
    private static String testkit$held(String key) {
        java.util.Random held = SimSeed.pairOr(null);
        return held == null ? key : PATTERNS.get(held.nextInt(PATTERNS.size()));
    }
}
