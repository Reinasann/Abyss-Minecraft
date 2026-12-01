package com.abyss;

import com.abyss.client.AbyssClient;
import com.abyss.lod.AbyssLodPackets;
import com.abyss.lod.AbyssLodServer;
import com.abyss.world.AbyssFluidPhysics;
import com.abyss.world.AbyssLayerChunkGenerator;
import com.abyss.world.AbyssOceanChunkGenerator;
import com.abyss.world.AbyssPortals;
import com.abyss.world.AbyssShape;
import com.abyss.world.feature.AbyssHoleFeature;
import com.abyss.world.feature.LedgeVegetationConfig;
import com.abyss.world.feature.LedgeVegetationFeature;
import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(AbyssMod.MOD_ID)
public class AbyssMod {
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

    private static final DeferredRegister<Codec<? extends ChunkGenerator>> CHUNK_GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, MOD_ID);
    private static final DeferredRegister<Feature<?>> FEATURES =
            DeferredRegister.create(Registries.FEATURE, MOD_ID);

    static {
        CHUNK_GENERATORS.register("abyss_layer", () -> AbyssLayerChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("abyss_ocean", () -> AbyssOceanChunkGenerator.CODEC);
        FEATURES.register("abyss_hole", () -> ABYSS_HOLE);
        FEATURES.register("ledge_vegetation", () -> LEDGE_VEGETATION);
    }

    public static ResourceLocation id(String path) {
        return new ResourceLocation(MOD_ID, path);
    }

    public AbyssMod() {
        Config.init();
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        CHUNK_GENERATORS.register(modBus);
        FEATURES.register(modBus);

        AbyssLodPackets.registerChannel();
        AbyssLodServer.register();
        AbyssCommands.register();

        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent event) -> {
            MinecraftServer server = event.getServer();
            AbyssPortals.connectLayers(server);
            moveSpawnOutOfHole(server);
        });

        MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END && event.getServer() != null) {
                AbyssFluidPhysics.tickServer(event.getServer());
            }
        });

        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> AbyssClient::init);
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
