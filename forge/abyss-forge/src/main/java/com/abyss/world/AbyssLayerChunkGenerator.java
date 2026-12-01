package com.abyss.world;

import com.abyss.Config;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.blending.Blender;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Chunk generator for one layer of the Abyss.
 * <p>
 * To prevent memory bloat across 1024-tall dimensions, only the cylindrical shell around the Abyss
 * ({@code wallRadius + WALL_SHELL_THICKNESS}) is populated with rock and encased in a 2-block
 * bedrock containment wall; chunks further outside the shell remain empty and allocate zero sections.
 */
public class AbyssLayerChunkGenerator extends ChunkGenerator {
    public static final Codec<AbyssLayerChunkGenerator> CODEC = RecordCodecBuilder.create(i -> i.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource),
            Codec.INT.fieldOf("depth_offset").forGetter(g -> g.depthOffset),
            BlockState.CODEC.fieldOf("wall_block").forGetter(g -> g.wallBlock),
            BlockState.CODEC.fieldOf("surface_block").forGetter(g -> g.surfaceBlock),
            BlockState.CODEC.fieldOf("under_block").forGetter(g -> g.underBlock),
            Codec.BOOL.optionalFieldOf("has_floor", false).forGetter(g -> g.hasFloor),
            BlendPalette.CODEC.optionalFieldOf("upper_blend").forGetter(g -> g.upperBlend),
            BlendPalette.CODEC.optionalFieldOf("lower_blend").forGetter(g -> g.lowerBlend)
    ).apply(i, i.stable(AbyssLayerChunkGenerator::new)));

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState BEDROCK = Blocks.BEDROCK.defaultBlockState();

    private final int depthOffset;
    private final BlockState wallBlock;
    private final BlockState surfaceBlock;
    private final BlockState underBlock;
    private final boolean hasFloor;
    /** Palette of the layer above / below; wall materials fade into it near the layer border. */
    private final Optional<BlendPalette> upperBlend;
    private final Optional<BlendPalette> lowerBlend;
    private final BlendPalette ownPalette;

    public AbyssLayerChunkGenerator(BiomeSource biomeSource, int depthOffset, BlockState wallBlock,
                                    BlockState surfaceBlock, BlockState underBlock, boolean hasFloor,
                                    Optional<BlendPalette> upperBlend, Optional<BlendPalette> lowerBlend) {
        super(biomeSource);
        this.depthOffset = depthOffset;
        this.wallBlock = wallBlock;
        this.surfaceBlock = surfaceBlock;
        this.underBlock = underBlock;
        this.hasFloor = hasFloor;
        this.upperBlend = upperBlend;
        this.lowerBlend = lowerBlend;
        this.ownPalette = new BlendPalette(wallBlock, surfaceBlock, underBlock);
    }

    @Override
    protected Codec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /** Global abyss depth of a local Y in this layer. */
    private int depthAt(int y, int topY) {
        return depthOffset + (topY - y);
    }

    /** Max outer shell radius anywhere in this layer. */
    private double maxLayerShellRadius() {
        return AbyssShape.maxShellRadiusInSpan(depthOffset, depthOffset + AbyssShape.LAYER_HEIGHT);
    }

    /**
     * Wall palette at a block, blending into the neighbour layer's palette near the borders.
     * Both layers evaluate the exact same global function, so the dithered transition continues
     * seamlessly through the Immersive Portals boundary.
     */
    private BlendPalette paletteAt(int x, int z, int depth) {
        if (upperBlend.isPresent() && depth < depthOffset + Config.SEAM_BLEND_HALF_HEIGHT) {
            if (!AbyssShape.useLowerMaterial(x, z, depth, depthOffset)) {
                return upperBlend.get();
            }
        }
        int bottom = depthOffset + AbyssShape.LAYER_HEIGHT;
        if (lowerBlend.isPresent() && depth > bottom - Config.SEAM_BLEND_HALF_HEIGHT) {
            if (AbyssShape.useLowerMaterial(x, z, depth, bottom)) {
                return lowerBlend.get();
            }
        }
        return ownPalette;
    }

    /** Which palette a generated wall block belongs to, or null if it is not a wall block. */
    private BlendPalette paletteOf(BlockState state, int depth) {
        if (state.is(wallBlock.getBlock())) {
            return ownPalette;
        }
        boolean upperHalf = depth < depthOffset + AbyssShape.LAYER_HEIGHT / 2;
        if (upperHalf && upperBlend.isPresent() && state.is(upperBlend.get().wall().getBlock())) {
            return upperBlend.get();
        }
        if (!upperHalf && lowerBlend.isPresent() && state.is(lowerBlend.get().wall().getBlock())) {
            return lowerBlend.get();
        }
        return null;
    }

    /** Decides what a block in this layer is (before surface painting). */
    private BlockState baseState(int x, int y, int z, int minY, int topY, int floorY) {
        int depth = depthAt(y, topY);
        double distSq = (double) x * x + (double) z * z;
        double maxShell = AbyssShape.maxShellRadius(depth);
        if (distSq >= maxShell * maxShell) {
            return AIR;
        }

        double dist = Math.sqrt(distSq);
        double wall = AbyssShape.wallRadius(x, z, depth);
        double outer = wall + Config.WALL_SHELL_THICKNESS;
        if (dist >= outer) {
            return AIR;
        }
        if (dist >= outer - 2.0) {
            return BEDROCK;
        }

        if (hasFloor) {
            if (y == minY) {
                return BEDROCK;
            }
            if (y < floorY) {
                return wallBlock;
            }
        }

        if (dist >= wall - AbyssShape.ledgeReach(x, z, depth)) {
            // Inside the cliff rock: carve side caves, arched platform cave mouths ("ปากถ้ำ"), and vertical shafts,
            // keeping projecting ledges/ceiling vaults intact and preserving a solid margin before bedrock.
            if (dist >= wall - 6.0 && dist < outer - 2.0 - Config.CAVE_OUTER_MARGIN) {
                int shaft = AbyssShape.shaftState(x, z, depth);
                if (shaft == 2) {
                    return paletteAt(x, z, depth).wall(); // spiral ramp / centre pillar
                }
                if (shaft == 1
                        || AbyssShape.isCave(x, z, depth)
                        || AbyssShape.isPlatformCaveMouth(x, z, depth, dist, wall)) {
                    return AIR;
                }
            }
            return paletteAt(x, z, depth).wall();
        }
        // Zone 3 nail-shaped stone pillars ("เสาตะปู / เสาหิน") and broken connecting walkways ("ซากทางยาวเล็กๆ").
        int nailState = AbyssShape.nailPillarAndWalkwayState(x, z, depth, dist, wall);
        if (nailState == 1) {
            return paletteAt(x, z, depth).wall();
        }
        if (nailState == 2) {
            return (AbyssShape.columnJitter(x, z, 3) == 0
                    ? Blocks.MOSSY_STONE_BRICKS
                    : Blocks.STONE_BRICKS).defaultBlockState();
        }
        return AIR;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor executor, Blender blender, RandomState randomState,
                                                        StructureManager structureManager, ChunkAccess chunk) {
        ChunkPos cp = chunk.getPos();
        if (AbyssShape.isChunkOutsideRadius(cp.x, cp.z, maxLayerShellRadius())) {
            return CompletableFuture.completedFuture(chunk);
        }
        return CompletableFuture.supplyAsync(() -> {
            fill(chunk);
            return chunk;
        }, executor);
    }

    private void fill(ChunkAccess chunk) {
        int minY = chunk.getMinBuildHeight();
        int topY = chunk.getMaxBuildHeight();
        ChunkPos cp = chunk.getPos();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int x = cp.getMinBlockX() + lx;
                int z = cp.getMinBlockZ() + lz;
                double distSq = (double) x * x + (double) z * z;
                double maxShell = maxLayerShellRadius();
                if (distSq >= maxShell * maxShell) {
                    continue;
                }
                int floorY = AbyssShape.floorHeight(x, z, minY);
                // Top-down so heightmaps settle on the first solid block cheaply.
                for (int y = topY - 1; y >= minY; y--) {
                    BlockState state = baseState(x, y, z, minY, topY, floorY);
                    if (state.isAir()) {
                        continue;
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
    public void buildSurface(WorldGenRegion region, StructureManager structureManager, RandomState randomState,
                             ChunkAccess chunk) {
        ChunkPos cp = chunk.getPos();
        if (AbyssShape.isChunkOutsideRadius(cp.x, cp.z, maxLayerShellRadius())) {
            return;
        }
        int minY = chunk.getMinBuildHeight();
        int topY = chunk.getMaxBuildHeight();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos lightPos = new BlockPos.MutableBlockPos();
        boolean placeWallLights = Config.WALL_LIGHT_ENABLED;
        // Gradually dim and space out ambient cliff lights from Layer 3 downwards so deep layers aren't overly bright.
        int deepStep = Math.max(0, (depthOffset - AbyssShape.LAYER_2_TOP_DEPTH) / AbyssShape.LAYER_HEIGHT);
        int lightSpacing = Math.max(3, Config.WALL_LIGHT_SPACING + deepStep * 2);
        int effectiveWallLevel = Math.max(4, Math.min(15, Config.WALL_LIGHT_LEVEL - deepStep));
        BlockState wallLight = Blocks.LIGHT.defaultBlockState()
                .setValue(LightBlock.LEVEL, effectiveWallLevel);
        boolean placeCaveLights = Config.CAVE_LIGHT_ENABLED;
        int caveLightSpacing = Math.max(4, Config.CAVE_LIGHT_SPACING + deepStep * 2);
        BlockState caveLight = Blocks.LIGHT.defaultBlockState()
                .setValue(LightBlock.LEVEL, Math.max(1, Math.min(15, Config.CAVE_LIGHT_LEVEL)));

        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int x = cp.getMinBlockX() + lx;
                int z = cp.getMinBlockZ() + lz;
                double dist = Math.sqrt((double) x * x + (double) z * z);
                boolean ledgeLightCol = placeWallLights
                        && Math.floorMod(x, lightSpacing) == 0
                        && Math.floorMod(z, lightSpacing) == 0;
                boolean cliffLightCol = placeWallLights
                        && Math.floorMod(x + z * 3, lightSpacing) == 0;
                boolean caveLightCol = placeCaveLights
                        && Math.floorMod(x, caveLightSpacing) == 0
                        && Math.floorMod(z, caveLightSpacing) == 0;
                boolean topSeamLightCol = AbyssShape.isSeamLight(x, z, depthOffset);
                boolean bottomSeamLightCol = !hasFloor
                        && AbyssShape.isSeamLight(x, z, depthOffset + AbyssShape.LAYER_HEIGHT);

                // Seed airAbove and paintLeft from the 4 global depths immediately above topY - 1 so
                // ledges stepping across the portal plane get continuous grass/moss & dirt/rooted_dirt.
                boolean airAbove = AbyssShape.isOpen(x, z, depthOffset - 4);
                int paintLeft = 0;
                for (int d = depthOffset - 3; d <= depthOffset; d++) {
                    if (AbyssShape.isOpen(x, z, d)) {
                        airAbove = true;
                        paintLeft = 0;
                    } else {
                        if (airAbove && dist <= AbyssShape.wallRadius(x, z, d - 1) + 1.0) {
                            paintLeft = 3;
                        } else if (paintLeft > 0) {
                            paintLeft--;
                        }
                        airAbove = false;
                    }
                }

                for (int y = topY - 1; y >= minY; y--) {
                    pos.set(x, y, z);
                    BlockState state = chunk.getBlockState(pos);
                    int depth = depthAt(y, topY);
                    if (state.isAir()) {
                        boolean placeLight = (y == topY - 1 && topSeamLightCol)
                                || (y == minY + 1 && bottomSeamLightCol);
                        if (!placeLight && cliffLightCol && Math.floorMod(depth, lightSpacing) == 0) {
                            double cliff = AbyssShape.wallRadius(x, z, depth) - AbyssShape.ledgeReach(x, z, depth);
                            placeLight = dist >= cliff - 2.0 && dist <= cliff - 0.5;
                        }
                        if (placeLight) {
                            chunk.setBlockState(pos, wallLight, false);
                        }
                        airAbove = true;
                        paintLeft = 0;
                        continue;
                    }
                    BlendPalette palette = paletteOf(state, depth);
                    if (palette != null) {
                        if (airAbove) {
                            if (isCaveFloor(x, y, z, topY)) {
                                // Floor of a side cave / shaft: biome-specific material, no grass painting below.
                                chunk.setBlockState(pos, caveFloor(chunk, x, y, z), false);
                                paintLeft = 0;
                                // Very faint, sparse light inside caves so they aren't pitch black,
                                // but remain much darker than the outer Abyss cliff walls.
                                if (caveLightCol && y + 1 < topY) {
                                    lightPos.set(x, y + 1, z);
                                    if (chunk.getBlockState(lightPos).isAir()) {
                                        chunk.setBlockState(lightPos, caveLight, false);
                                    }
                                }
                            } else {
                                // Ledge top: uses the palette of the rock it sits on, so grass/moss blend too.
                                chunk.setBlockState(pos, palette.surface(), false);
                                paintLeft = 3;
                                if (ledgeLightCol) {
                                    int ly = Math.min(topY - 1, y + 2);
                                    if (ly > y) {
                                        lightPos.set(x, ly, z);
                                        if (chunk.getBlockState(lightPos).isAir()) {
                                            chunk.setBlockState(lightPos, wallLight, false);
                                        }
                                    }
                                }
                            }
                        } else if (paintLeft > 0) {
                            chunk.setBlockState(pos, palette.under(), false);
                            paintLeft--;
                        }
                    }
                    airAbove = false;
                }
            }
        }

        // Layer 2: generate the Upside-Down Forest (Inverted Trees, ceiling mega-branches,
        // zig-zag wooden bridges, tension cables, and the Seeker Camp observation platform).
        UpsideDownForestGenerator.generateForChunk(chunk, depthOffset);
    }

    /**
     * True when the air block above (x, y, z) lies behind the main cliff face, i.e. inside a carved
     * side cave or shaft rather than on an open ledge facing the Abyss.
     */
    private boolean isCaveFloor(int x, int y, int z, int topY) {
        int depthAbove = depthAt(y + 1, topY);
        double dist = Math.sqrt((double) x * x + (double) z * z);
        return dist > AbyssShape.wallRadius(x, z, depthAbove) + 1.0;
    }

    /** Biome-specific cave floor block from {@link Config#caveFloorFor(String)}. */
    private static BlockState caveFloor(ChunkAccess chunk, int x, int y, int z) {
        Holder<Biome> biome = chunk.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z));
        String id = biome.unwrapKey().map(k -> k.location().toString()).orElse(null);
        return Config.caveFloorFor(id);
    }

    @Override
    public void applyCarvers(WorldGenRegion region, long seed, RandomState randomState, BiomeManager biomeManager,
                             StructureManager structureManager, ChunkAccess chunk, GenerationStep.Carving step) {
        // No vanilla carvers - the abyss shape is the carver.
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
        ChunkPos chunkPos = region.getCenter();
        if (AbyssShape.isChunkOutsideRadius(chunkPos.x, chunkPos.z, maxLayerShellRadius())) {
            return;
        }
        Holder<Biome> biome = region.getBiome(chunkPos.getWorldPosition().atY(region.getMaxBuildHeight() - 1));
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(RandomSupport.generateUniqueSeed()));
        random.setDecorationSeed(region.getSeed(), chunkPos.getMinBlockX(), chunkPos.getMinBlockZ());
        NaturalSpawner.spawnMobsForChunkGeneration(region, biome, chunkPos, random);
    }

    @Override
    public int getGenDepth() {
        return AbyssShape.LAYER_HEIGHT;
    }

    @Override
    public int getSeaLevel() {
        return 0;
    }

    @Override
    public int getMinY() {
        return 0;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState randomState) {
        int minY = level.getMinBuildHeight();
        int topY = level.getMaxBuildHeight();
        int floorY = AbyssShape.floorHeight(x, z, minY);
        for (int y = topY - 1; y >= minY; y--) {
            BlockState state = baseState(x, y, z, minY, topY, floorY);
            if (type.isOpaque().test(state)) {
                return y + 1;
            }
        }
        return minY;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState randomState) {
        int minY = level.getMinBuildHeight();
        int topY = level.getMaxBuildHeight();
        int floorY = AbyssShape.floorHeight(x, z, minY);
        BlockState[] states = new BlockState[topY - minY];
        for (int y = minY; y < topY; y++) {
            states[y - minY] = baseState(x, y, z, minY, topY, floorY);
        }
        return new NoiseColumn(minY, states);
    }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState randomState, BlockPos pos) {
        info.add("Abyss depth: " + depthAt(pos.getY(), AbyssShape.LAYER_HEIGHT)
                + "  wall r=" + Math.round(AbyssShape.wallRadius(pos.getX(), pos.getZ(),
                depthAt(pos.getY(), AbyssShape.LAYER_HEIGHT))));
    }
}
