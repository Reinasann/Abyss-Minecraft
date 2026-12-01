package com.abyss;

import com.abyss.lod.AbyssLodServer;
import com.abyss.world.AbyssFluidPhysics;
import com.abyss.world.AbyssLayerChunkGenerator;
import com.abyss.world.AbyssOceanChunkGenerator;
import com.abyss.world.AbyssPortals;
import com.abyss.world.AbyssShape;
import com.abyss.world.feature.AbyssHoleFeature;
import com.abyss.world.feature.LedgeVegetationConfig;
import com.abyss.world.feature.LedgeVegetationFeature;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AbyssMod implements ModInitializer {
    public static final String MOD_ID = "abyss";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static final ResourceKey<Level> LAYER_1 = ResourceKey.create(Registries.DIMENSION, id("layer_1"));
    public static final ResourceKey<Level> LAYER_2 = ResourceKey.create(Registries.DIMENSION, id("layer_2"));
    public static final ResourceKey<Level> LAYER_3 = ResourceKey.create(Registries.DIMENSION, id("layer_3"));
    public static final ResourceKey<Level> LAYER_4 = ResourceKey.create(Registries.DIMENSION, id("layer_4"));
    public static final ResourceKey<Level> LAYER_5 = ResourceKey.create(Registries.DIMENSION, id("layer_5"));
    public static final ResourceKey<Level> LAYER_6 = ResourceKey.create(Registries.DIMENSION, id("layer_6"));
    public static final ResourceKey<Level> LAYER_7 = ResourceKey.create(Registries.DIMENSION, id("layer_7"));

    public static final Feature<NoneFeatureConfiguration> ABYSS_HOLE =
            new AbyssHoleFeature(NoneFeatureConfiguration.CODEC);
    public static final Feature<LedgeVegetationConfig> LEDGE_VEGETATION =
            new LedgeVegetationFeature(LedgeVegetationConfig.CODEC);

    public static ResourceLocation id(String path) {
        return new ResourceLocation(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        Config.init(); // creates/loads config/abyss.properties before any world generation
        Registry.register(BuiltInRegistries.CHUNK_GENERATOR, id("abyss_layer"), AbyssLayerChunkGenerator.CODEC);
        Registry.register(BuiltInRegistries.CHUNK_GENERATOR, id("abyss_ocean"), AbyssOceanChunkGenerator.CODEC);
        Registry.register(BuiltInRegistries.FEATURE, id("abyss_hole"), ABYSS_HOLE);
        Registry.register(BuiltInRegistries.FEATURE, id("ledge_vegetation"), LEDGE_VEGETATION);

        // Carve the mouth of the Abyss into every Overworld biome (it only acts near 0,0).
        BiomeModifications.addFeature(
                BiomeSelectors.foundInOverworld(),
                GenerationStep.Decoration.TOP_LAYER_MODIFICATION,
                ResourceKey.create(Registries.PLACED_FEATURE, id("abyss_hole"))
        );

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            AbyssPortals.connectLayers(server);
            moveSpawnOutOfHole(server);
        });

        ServerTickEvents.END_SERVER_TICK.register(AbyssFluidPhysics::tickServer);
        AbyssLodServer.register();
        AbyssCommands.register();
    }

    /** Never let players spawn inside the hole or out in the ocean; place spawn on the flat walkable inner lip of the Abyss mouth. */
    private static void moveSpawnOutOfHole(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        BlockPos spawn = overworld.getSharedSpawnPos();
        int sea = overworld.getSeaLevel();
        double rimWallAtEast = AbyssShape.wallRadius(Config.BASE_RADIUS, 0, -sea);
        double minSafeRadius = rimWallAtEast + 6.0;
        double maxIslandLandRadius = rimWallAtEast + Config.outerRimWidth() * 0.55;
        double spawnDistSq = (double) spawn.getX() * spawn.getX() + (double) spawn.getZ() * spawn.getZ();

        boolean insideHole = spawnDistSq < minSafeRadius * minSafeRadius;
        boolean outsideIslandInOcean = Config.OVERWORLD_DEEP_OCEAN
                && spawnDistSq > maxIslandLandRadius * maxIslandLandRadius;
        if (!insideHole && !outsideIslandInOcean) {
            return;
        }
        double lipOffset = Config.MOUNTAIN_RING_ENABLED
                ? Math.max(8.0, Config.MOUTH_LIP_WIDTH * 0.55)
                : Math.min(20.0, Math.max(10.0, Config.RIM_WIDTH * 0.22));
        int x = (int) Math.ceil(rimWallAtEast + lipOffset);
        int z = 0;
        overworld.getChunk(x >> 4, z >> 4);
        int y = overworld.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        if (y <= overworld.getMinBuildHeight()) {
            y = sea + (int) Math.round(Config.RIM_HEIGHT);
        }
        overworld.setDefaultSpawnPos(new BlockPos(x, y, z), 90f);
        LOGGER.info("Moved world spawn onto the Abyss mouth walkable lip at {} {} {}", x, y, z);
    }
}
