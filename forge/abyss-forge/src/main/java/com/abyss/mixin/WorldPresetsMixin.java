package com.abyss.mixin;

import com.abyss.Config;
import com.abyss.world.AbyssOceanChunkGenerator;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Ensures dedicated servers and default normal world creation use {@link AbyssOceanChunkGenerator}
 * (ultra-deep ocean leaving 3-4 blocks above the void, with zero vanilla structures)
 * when {@link Config#OVERWORLD_DEEP_OCEAN} is enabled.
 */
@Mixin(WorldPresets.class)
public class WorldPresetsMixin {
    @Inject(method = "createNormalWorldDimensions", at = @At("RETURN"), cancellable = true)
    private static void abyss$useSingleBiomeOceanOnServer(RegistryAccess registryAccess,
                                                          CallbackInfoReturnable<WorldDimensions> cir) {
        if (!Config.OVERWORLD_DEEP_OCEAN) {
            return;
        }
        Holder<Biome> oceanBiome = registryAccess
                .registryOrThrow(Registries.BIOME)
                .getHolderOrThrow(Biomes.DEEP_OCEAN);
        ChunkGenerator generator = new AbyssOceanChunkGenerator(new FixedBiomeSource(oceanBiome));
        cir.setReturnValue(cir.getReturnValue().replaceOverworldGenerator(registryAccess, generator));
    }
}
