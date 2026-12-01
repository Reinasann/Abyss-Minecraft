package com.abyss.mixin;

import com.abyss.Config;
import com.mojang.datafixers.util.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Globally disables all vanilla Minecraft structures (Ocean Monuments, Shipwrecks, Ocean Ruins,
 * Villages, Mineshafts, Strongholds, Ruined Portals, etc.) when {@link Config#DISABLE_VANILLA_STRUCTURES} is true.
 */
@Mixin(ChunkGenerator.class)
public class ChunkGeneratorStructureMixin {

    @Inject(method = "createStructures", at = @At("HEAD"), cancellable = true)
    private void abyss$disableVanillaStructures(
            RegistryAccess registryAccess,
            ChunkGeneratorStructureState structureState,
            StructureManager structureManager,
            ChunkAccess chunk,
            StructureTemplateManager templateManager,
            CallbackInfo ci) {
        if (Config.DISABLE_VANILLA_STRUCTURES) {
            ci.cancel();
        }
    }

    @Inject(method = "createReferences", at = @At("HEAD"), cancellable = true)
    private void abyss$disableStructureReferences(
            WorldGenLevel level,
            StructureManager structureManager,
            ChunkAccess chunk,
            CallbackInfo ci) {
        if (Config.DISABLE_VANILLA_STRUCTURES) {
            ci.cancel();
        }
    }

    @Inject(method = "findNearestMapStructure", at = @At("HEAD"), cancellable = true)
    private void abyss$skipStructureSearch(
            ServerLevel level,
            HolderSet<Structure> structures,
            BlockPos pos,
            int searchRadius,
            boolean skipKnownStructures,
            CallbackInfoReturnable<Pair<BlockPos, Holder<Structure>>> cir) {
        if (Config.DISABLE_VANILLA_STRUCTURES) {
            cir.setReturnValue(null);
        }
    }
}
