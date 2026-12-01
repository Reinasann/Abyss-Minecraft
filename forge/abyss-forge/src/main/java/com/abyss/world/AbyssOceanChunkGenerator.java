package com.abyss.world;

import com.abyss.Config;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Ultra-deep Overworld ocean generator surrounding the Abyss island.
 * <p>
 * Places only 3-4 blocks of seabed ({@code y = -64} bedrock + 2-3 blocks of deepslate/gravel)
 * above the void and fills {@code y = -60..62} ({@code seaLevel = 63}) with deep ocean water,
 * with zero vanilla caves/ravines and zero vanilla Minecraft structures.
 */
public class AbyssOceanChunkGenerator extends ChunkGenerator {
    public static final Codec<AbyssOceanChunkGenerator> CODEC = RecordCodecBuilder.create(i -> i.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource)
    ).apply(i, i.stable(AbyssOceanChunkGenerator::new)));

    public static final int MIN_Y = -64;
    public static final int GEN_DEPTH = 384;
    public static final int SEA_LEVEL = 63;

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState BEDROCK = Blocks.BEDROCK.defaultBlockState();
    private static final BlockState DEEPSLATE = Blocks.DEEPSLATE.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();

    private static final ImprovedNoise SEABED_NOISE = new ImprovedNoise(new XoroshiroRandomSource(0xAB155EC0L));

    public AbyssOceanChunkGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    @Override
    protected Codec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /**
     * Returns the Y coordinate of the top solid ocean-floor block at {@code (x, z)}.
     * With default {@code Config.OCEAN_FLOOR_THICKNESS = 4}, thickness alternates gently
     * between 3 and 4 blocks ({@code floorTopY = -62} or {@code -61} above {@code minY = -64}).
     */
    public static int oceanFloorTopY(int x, int z, int minY) {
        int maxThickness = Mth.clamp(Config.OCEAN_FLOOR_THICKNESS, 3, 16);
        int thickness;
        if (maxThickness <= 3) {
            thickness = 3;
        } else {
            double n = SEABED_NOISE.noise(x / 28.0, 0.0, z / 28.0);
            thickness = (n < -0.05) ? (maxThickness - 1) : maxThickness;
        }
        return minY + thickness - 1;
    }

    private static BlockState seabedTopBlock(int x, int z) {
        double n = SEABED_NOISE.noise(x / 18.0, 12.5, z / 18.0);
        if (n > 0.36) {
            return SAND;
        }
        if (n < -0.28) {
            return DEEPSLATE;
        }
        return GRAVEL;
    }

    @Override
    public void createStructures(RegistryAccess registryAccess,
                                 ChunkGeneratorStructureState structureState,
                                 StructureManager structureManager,
                                 ChunkAccess chunk,
                                 StructureTemplateManager templateManager) {
        // No vanilla Minecraft structures in the Abyss Overworld ocean.
    }

    @Override
    public void createReferences(WorldGenLevel level, StructureManager structureManager, ChunkAccess chunk) {
        // No vanilla Minecraft structure references.
    }

    @Override
    public Pair<BlockPos, Holder<Structure>> findNearestMapStructure(ServerLevel level,
                                                                     HolderSet<Structure> structures,
                                                                     BlockPos pos,
                                                                     int searchRadius,
                                                                     boolean skipKnownStructures) {
        return null;
    }

    @Override
    public void applyCarvers(WorldGenRegion region, long seed, RandomState randomState, BiomeManager biomeManager,
                             StructureManager structureManager, ChunkAccess chunk, GenerationStep.Carving step) {
        // Never carve caves or ravines into the 3-4 block ocean floor above the void.
    }

    @Override
    public void buildSurface(WorldGenRegion region, StructureManager structureManager, RandomState randomState,
                             ChunkAccess chunk) {
        // Seabed surface is placed directly in fillFromNoise; AbyssHoleFeature builds the central island & rim.
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor executor, Blender blender, RandomState randomState,
                                                        StructureManager structureManager, ChunkAccess chunk) {
        return CompletableFuture.supplyAsync(() -> {
            fillOceanColumn(chunk);
            return chunk;
        }, executor);
    }

    private void fillOceanColumn(ChunkAccess chunk) {
        int minY = chunk.getMinBuildHeight();
        int waterTopY = SEA_LEVEL - 1; // y = 62 -> water surface at y = 63
        ChunkPos cp = chunk.getPos();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int x = cp.getMinBlockX() + lx;
                int z = cp.getMinBlockZ() + lz;
                int floorTopY = oceanFloorTopY(x, z, minY);
                BlockState topCap = seabedTopBlock(x, z);

                for (int y = waterTopY; y >= minY; y--) {
                    BlockState state;
                    if (y > floorTopY) {
                        state = WATER;
                    } else if (y == minY) {
                        state = BEDROCK;
                    } else if (y == floorTopY) {
                        state = topCap;
                    } else {
                        state = DEEPSLATE;
                    }
                    LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
                    section.setBlockState(lx, y & 15, lz, state, false);
                    oceanFloor.update(lx, y, lz, state);
                    worldSurface.update(lx, y, lz, state);
                }
            }
        }
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
        ChunkPos chunkPos = region.getCenter();
        double islandLimit = AbyssShape.maxRadius(64) + Config.outerRimWidth() + 32.0;
        if (AbyssShape.isChunkOutsideRadius(chunkPos.x, chunkPos.z, islandLimit)) {
            return;
        }
        Holder<Biome> biome = region.getBiome(chunkPos.getWorldPosition().atY(SEA_LEVEL));
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(RandomSupport.generateUniqueSeed()));
        random.setDecorationSeed(region.getSeed(), chunkPos.getMinBlockX(), chunkPos.getMinBlockZ());
        NaturalSpawner.spawnMobsForChunkGeneration(region, biome, chunkPos, random);
    }

    @Override
    public int getGenDepth() {
        return GEN_DEPTH;
    }

    @Override
    public int getSeaLevel() {
        return SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return MIN_Y;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState randomState) {
        int minY = level.getMinBuildHeight();
        int floorTopY = oceanFloorTopY(x, z, minY);
        if (type == Heightmap.Types.OCEAN_FLOOR || type == Heightmap.Types.OCEAN_FLOOR_WG) {
            return floorTopY + 1;
        }
        return SEA_LEVEL;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState randomState) {
        int minY = level.getMinBuildHeight();
        int topY = level.getMaxBuildHeight();
        int floorTopY = oceanFloorTopY(x, z, minY);
        BlockState topCap = seabedTopBlock(x, z);
        BlockState[] states = new BlockState[topY - minY];
        for (int y = minY; y < topY; y++) {
            BlockState state;
            if (y >= SEA_LEVEL) {
                state = AIR;
            } else if (y > floorTopY) {
                state = WATER;
            } else if (y == minY) {
                state = BEDROCK;
            } else if (y == floorTopY) {
                state = topCap;
            } else {
                state = DEEPSLATE;
            }
            states[y - minY] = state;
        }
        return new NoiseColumn(minY, states);
    }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState randomState, BlockPos pos) {
        info.add("Abyss Ocean Overworld | seabedY=" + oceanFloorTopY(pos.getX(), pos.getZ(), MIN_Y));
    }
}
