package com.abyss.mixin.client;

import com.abyss.Config;
import com.abyss.client.AbyssClient;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Path;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Automatically selects <b>Single Biome: Ocean ({@code minecraft:ocean})</b> when opening
 * the Create New World screen (when {@link Config#OVERWORLD_DEEP_OCEAN} is enabled),
 * and makes the Single Biome world type preset default to {@code minecraft:ocean} instead of
 * {@code minecraft:plains}.
 */
@Mixin(WorldCreationUiState.class)
public class WorldCreationUiStateMixin {
    @Inject(method = "<init>", at = @At("TAIL"))
    private void abyss$defaultToSingleBiomeOcean(Path savesFolder,
                                                 WorldCreationContext settings,
                                                 Optional<ResourceKey<WorldPreset>> preset,
                                                 OptionalLong seed,
                                                 CallbackInfo ci) {
        if (Config.OVERWORLD_DEEP_OCEAN) {
            AbyssClient.applyOverworldBiomePreset((WorldCreationUiState) (Object) this, true);
        } else if (Config.DISABLE_VANILLA_STRUCTURES) {
            WorldCreationUiState self = (WorldCreationUiState) (Object) this;
            self.setGenerateStructures(false);
            self.setBonusChest(false);
        }
    }

    @Inject(method = "setWorldType", at = @At("TAIL"))
    private void abyss$setSingleBiomeDefaultToOcean(WorldCreationUiState.WorldTypeEntry entry, CallbackInfo ci) {
        Holder<WorldPreset> preset = entry.preset();
        if (preset != null && preset.is(WorldPresets.SINGLE_BIOME_SURFACE)) {
            AbyssClient.applyOceanGenerator((WorldCreationUiState) (Object) this);
        }
    }
}
