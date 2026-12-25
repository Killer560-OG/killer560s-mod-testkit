package dev.testkit.server.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Vanilla works out where all 128 strongholds lie at every start, a second of work for every core. With structures off
 * nobody needs that, and whoever asks anyway (/locate) still has it worked out then.
 */
@Mixin(ServerLevel.class)
public class MixinServerLevel {

    @WrapWithCondition(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/ChunkGeneratorStructureState;ensureStructuresGenerated()V"))
    private boolean testkit$onlyWithStructures(ChunkGeneratorStructureState state) {
        return ((ServerLevel) (Object) this).getServer().getWorldGenSettings().options().generateStructures();
    }
}
