package com.abyss.world.feature;

import com.abyss.world.AbyssShape;
import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CaveVines;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.ArrayList;
import java.util.List;

/**
 * Decorates every ledge of a layer, not just the highest block of a column like vanilla
 * heightmap-based features do. Skips empty chunks and empty 16x16x16 sections immediately.
 */
public class LedgeVegetationFeature extends Feature<LedgeVegetationConfig> {
    public LedgeVegetationFeature(Codec<LedgeVegetationConfig> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<LedgeVegetationConfig> context) {
        ChunkPos cp = new ChunkPos(context.origin());
        // Skip chunks outside the widest possible Abyss wall radius.
        if (AbyssShape.isChunkOutsideRadius(cp.x, cp.z, AbyssShape.maxOverallShellRadius())) {
            return false;
        }

        LedgeVegetationConfig config = context.config();
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        ChunkAccess chunk = level.getChunk(cp.x, cp.z);

        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        List<BlockPos> treeSpots = new ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos other = new BlockPos.MutableBlockPos();
        boolean placed = false;

        LevelChunkSection[] sections = chunk.getSections();
        for (int secIdx = sections.length - 1; secIdx >= 0; secIdx--) {
            LevelChunkSection section = sections[secIdx];
            if (section == null || section.hasOnlyAir()) {
                continue;
            }
            int secMinY = minY + (secIdx << 4);
            int secMaxY = Math.min(secMinY + 15, maxY - 2);
            int secBottomY = Math.max(secMinY, minY + 1);

            for (int lx = 0; lx < 16; lx++) {
                int x = cp.getMinBlockX() + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = cp.getMinBlockZ() + lz;
                    for (int y = secMaxY; y >= secBottomY; y--) {
                        BlockState state = section.getBlockState(lx, y & 15, lz);
                        if (isAirOrLight(state)) {
                            continue;
                        }
                        pos.set(x, y, z);
                        // Top surface of a ledge: grass + plants + trees (including seam-blended surfaces).
                        boolean isLedgeSurface = state.is(config.surface().getBlock())
                                || state.is(Blocks.GRASS_BLOCK)
                                || state.is(Blocks.MOSS_BLOCK)
                                || state.is(Blocks.COARSE_DIRT)
                                || state.is(Blocks.SNOW_BLOCK)
                                || state.is(Blocks.CALCITE)
                                || state.is(Blocks.SCULK);
                        if (isLedgeSurface && isAirOrLight(chunk.getBlockState(other.set(x, y + 1, z)))) {
                            float roll = random.nextFloat();
                            // Inside Layer 2's vaulted Upside-Down Forest chamber (y = 135..545), do not sprout
                            // upright vanilla trees on top of inverted canopy bowls or ceiling root arches.
                            boolean inInvertedForestVault = (y >= 135 && y <= 545)
                                    && (x * x + z * z) < (AbyssShape.baseRadius(AbyssShape.LAYER_2_TOP_DEPTH + (maxY - y)) * 0.85)
                                    * (AbyssShape.baseRadius(AbyssShape.LAYER_2_TOP_DEPTH + (maxY - y)) * 0.85);
                            if (!inInvertedForestVault && !config.trees().isEmpty() && roll < config.treeChance()) {
                                treeSpots.add(new BlockPos(x, y + 1, z));
                            } else if (!config.cover().isEmpty() && roll < config.treeChance() + config.coverChance()) {
                                BlockState plant = config.cover().get(random.nextInt(config.cover().size()));
                                if (plant.canSurvive(level, other) || state.is(config.surface().getBlock())) {
                                    level.setBlock(other, plant, 2);
                                    placed = true;
                                }
                            }
                        }
                        // Underside of a ledge: hanging plants & cave vine chains.
                        if (!config.hanging().isEmpty()
                                && isAirOrLight(chunk.getBlockState(other.set(x, y - 1, z)))
                                && random.nextFloat() < config.hangingChance()) {
                            BlockState hang = config.hanging().get(random.nextInt(config.hanging().size()));
                            if (hang.is(Blocks.CAVE_VINES)) {
                                boolean allowBerries = hang.hasProperty(CaveVines.BERRIES) && hang.getValue(CaveVines.BERRIES);
                                placed |= placeGlowingVineChain(level, chunk, other, x, y - 1, z, minY, random, allowBerries);
                            } else if (hang.canSurvive(level, other)) {
                                level.setBlock(other, hang, 2);
                                placed = true;
                            }
                        }
                    }
                }
            }
        }

        // Trees last, so plants don't block them and they can overwrite cover.
        for (BlockPos spot : treeSpots) {
            BlockPos below = spot.below();
            BlockState origGround = level.getBlockState(below);
            boolean swappedGround = false;
            if (!origGround.is(BlockTags.DIRT)) {
                level.setBlock(below, Blocks.DIRT.defaultBlockState(), 2);
                swappedGround = true;
            }
            Holder<PlacedFeature> tree = config.trees().get(random.nextInt(config.trees().size()));
            boolean ok;
            try {
                ok = tree.value().place(level, context.chunkGenerator(), random, spot);
            } catch (IllegalStateException ignored) {
                // Fallback if a PlacedFeature contains a BiomeFilter modifier when called inside a sub-feature
                ok = tree.value().feature().value().place(level, context.chunkGenerator(), random, spot);
            }
            if (!ok && swappedGround) {
                level.setBlock(below, origGround, 2);
            }
            placed |= ok;
        }
        return placed;
    }

    private static boolean isAirOrLight(BlockState state) {
        return state.isAir() || state.is(Blocks.LIGHT);
    }

    private static boolean placeGlowingVineChain(WorldGenLevel level, ChunkAccess chunk,
                                                 BlockPos.MutableBlockPos pos, int x, int startY, int z,
                                                 int minY, RandomSource random, boolean allowBerries) {
        int length = 1 + random.nextInt(5);
        int actualLen = 0;
        for (int i = 0; i < length; i++) {
            int cy = startY - i;
            if (cy <= minY + 1 || !isAirOrLight(chunk.getBlockState(pos.set(x, cy, z)))) {
                break;
            }
            actualLen++;
        }
        if (actualLen == 0) {
            return false;
        }
        pos.set(x, startY, z);
        if (!Blocks.CAVE_VINES.defaultBlockState().canSurvive(level, pos)) {
            return false;
        }
        for (int i = 0; i < actualLen; i++) {
            int cy = startY - i;
            pos.set(x, cy, z);
            boolean tip = (i == actualLen - 1);
            // In Layers 3+ (allowBerries = false), only 1 in 14 vine tips glow; in Layers 1-2, 1 in 3 glow.
            boolean berries = tip && (allowBerries ? random.nextInt(3) == 0 : random.nextInt(14) == 0);
            BlockState vine = (tip ? Blocks.CAVE_VINES.defaultBlockState() : Blocks.CAVE_VINES_PLANT.defaultBlockState())
                    .setValue(CaveVines.BERRIES, berries);
            level.setBlock(pos, vine, 2);
        }
        return true;
    }
}
