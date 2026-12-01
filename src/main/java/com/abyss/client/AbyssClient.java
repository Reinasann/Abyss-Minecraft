package com.abyss.client;

import com.abyss.Config;
import com.abyss.world.AbyssOceanChunkGenerator;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import qouteall.imm_ptl.core.IPGlobal;

public class AbyssClient implements ClientModInitializer {
    public static void applyClientPortalConfig() {
        IPGlobal.enableClientPerformanceAdjustment = false;
        IPGlobal.indirectLoadingRadiusCap = Mth.clamp(Config.PORTAL_CHUNK_LOAD_RADIUS, 2, 64);
        IPGlobal.maxPortalLayer = Mth.clamp(Config.PORTAL_MAX_LAYERS, 1, 8);
    }

    @Override
    public void onInitializeClient() {
        // Prevent Immersive Portals from throttling portal view distance down to 2 chunks
        // and apply configurable portal loading / layer limits.
        applyClientPortalConfig();

        ClientTickEvents.END_CLIENT_TICK.register(AbyssWaterfallMistClient::tick);
        AbyssCloudsClient.register();
        AbyssLightClient.register();
        AbyssLodClient.register();

        // Add the "Abyss Settings..." button to both Create New World and the in-game Pause (Esc) screen.
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof CreateWorldScreen || screen instanceof PauseScreen) {
                Button abyssBtn = Button.builder(
                        Component.literal("Abyss Settings..."),
                        b -> client.setScreen(new AbyssConfigScreen(screen))
                ).bounds(6, 6, 98, 20).build();
                Screens.getButtons(screen).add(abyssBtn);
            }
        });
    }

    /**
     * Switches the Create World UI state to Single Biome: Ocean ({@code minecraft:ocean})
     * or restores the normal Overworld preset.
     */
    public static void applyOverworldBiomePreset(WorldCreationUiState uiState, boolean singleBiomeOcean) {
        ResourceKey<WorldPreset> targetPreset = singleBiomeOcean
                ? WorldPresets.SINGLE_BIOME_SURFACE
                : WorldPresets.NORMAL;
        for (WorldCreationUiState.WorldTypeEntry entry : uiState.getNormalPresetList()) {
            Holder<WorldPreset> preset = entry.preset();
            if (preset != null && preset.is(targetPreset)) {
                uiState.setWorldType(entry);
                break;
            }
        }
        if (singleBiomeOcean) {
            applyOceanGenerator(uiState);
        }
        if (Config.DISABLE_VANILLA_STRUCTURES) {
            uiState.setGenerateStructures(false);
            uiState.setBonusChest(false);
        }
    }

    /**
     * Configures the Overworld ChunkGenerator in {@link WorldCreationUiState} to use
     * {@link AbyssOceanChunkGenerator} (3-4 block deep-sea floor above the void, zero structures).
     */
    public static void applyOceanGenerator(WorldCreationUiState uiState) {
        uiState.updateDimensions((registryAccess, worldDimensions) -> {
            Holder<Biome> oceanBiome = registryAccess
                    .registryOrThrow(Registries.BIOME)
                    .getHolderOrThrow(Biomes.DEEP_OCEAN);
            ChunkGenerator generator = new AbyssOceanChunkGenerator(new FixedBiomeSource(oceanBiome));
            return worldDimensions.replaceOverworldGenerator(registryAccess, generator);
        });
    }
}
