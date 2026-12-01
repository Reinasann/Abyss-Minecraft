package com.abyss.client;

import com.abyss.Config;
import com.abyss.world.AbyssOceanChunkGenerator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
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
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.ModLoadingContext;
import qouteall.imm_ptl.core.IPGlobal;

public final class AbyssClient {
    private AbyssClient() {}

    public static void applyClientPortalConfig() {
        IPGlobal.enableClientPerformanceAdjustment = false;
        IPGlobal.indirectLoadingRadiusCap = Mth.clamp(Config.PORTAL_CHUNK_LOAD_RADIUS, 2, 64);
        IPGlobal.maxPortalLayer = Mth.clamp(Config.PORTAL_MAX_LAYERS, 1, 8);
    }

    public static void init() {
        applyClientPortalConfig();

        ModLoadingContext.get().registerExtensionPoint(
                ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new ConfigScreenHandler.ConfigScreenFactory((mc, prev) -> new AbyssConfigScreen(prev))
        );

        MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END) {
                AbyssWaterfallMistClient.tick(Minecraft.getInstance());
            }
        });

        AbyssCloudsClient.register();
        AbyssLightClient.register();
        AbyssLodClient.register();

        MinecraftForge.EVENT_BUS.addListener((ScreenEvent.Init.Post event) -> {
            Screen screen = event.getScreen();
            if (screen instanceof CreateWorldScreen || screen instanceof PauseScreen) {
                Button abyssBtn = Button.builder(
                        Component.literal("Abyss Settings..."),
                        b -> Minecraft.getInstance().setScreen(new AbyssConfigScreen(screen))
                ).bounds(6, 6, 98, 20).build();
                event.addListener(abyssBtn);
            }
        });
    }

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
