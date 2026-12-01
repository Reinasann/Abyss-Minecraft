package com.abyss.world.feature;

import com.abyss.Config;
import com.abyss.world.AbyssShape;
import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Carves the mouth of the Abyss into the Overworld at (0, 0) all the way through the bedrock,
 * and builds an elevated crater rim around the mouth that slopes smoothly down into the surrounding
 * Overworld terrain. Also dams exposed oceans/aquifers along the rim except at scenic waterfall channels.
 */
public class AbyssHoleFeature extends Feature<NoneFeatureConfiguration> {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState DEEPSLATE = Blocks.DEEPSLATE.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();

    public AbyssHoleFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        if (level.getLevel().dimension() != Level.OVERWORLD) {
            return false;
        }

        ChunkPos cp = new ChunkPos(context.origin());
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        double rimWidth = Config.outerRimWidth();

        // Quick reject: nearest point of this chunk is outside the widest possible hole + raised rim slope.
        if (AbyssShape.isChunkOutsideRadius(cp.x, cp.z, AbyssShape.maxRadius(-minY) + rimWidth + 8.0)) {
            return false;
        }

        boolean changed = false;
        boolean placeWallLights = Config.WALL_LIGHT_ENABLED;
        int lightSpacing = Math.max(3, Config.WALL_LIGHT_SPACING);
        BlockState wallLight = Blocks.LIGHT.defaultBlockState()
                .setValue(LightBlock.LEVEL, Math.max(1, Math.min(15, Config.WALL_LIGHT_LEVEL)));
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos lightPos = new BlockPos.MutableBlockPos();

        for (int x = cp.getMinBlockX(); x <= cp.getMaxBlockX(); x++) {
            for (int z = cp.getMinBlockZ(); z <= cp.getMaxBlockZ(); z++) {
                boolean allowWaterfall = AbyssShape.isRimWaterfallChannel(x, z);
                double dist = Math.sqrt((double) x * x + (double) z * z);
                boolean cliffLightCol = placeWallLights && Math.floorMod(x + z * 3, lightSpacing) == 0;
                boolean ledgeLightCol = placeWallLights
                        && Math.floorMod(x, lightSpacing) == 0
                        && Math.floorMod(z, lightSpacing) == 0;
                boolean seamLightCol = AbyssShape.isSeamLight(x, z, AbyssShape.LAYER_1_TOP_DEPTH);

                int sea = level.getLevel().getSeaLevel();
                int highestNonAirY = minY;
                int waterTopY = Integer.MIN_VALUE;
                int groundY = minY;
                for (int sy = maxY - 1; sy >= minY; sy--) {
                    pos.set(x, sy, z);
                    BlockState s = level.getBlockState(pos);
                    if (s.isAir() || s.is(Blocks.LIGHT)) {
                        continue;
                    }
                    if (highestNonAirY == minY) {
                        highestNonAirY = sy;
                    }
                    if (waterTopY == Integer.MIN_VALUE && !s.getFluidState().isEmpty()) {
                        waterTopY = sy;
                    }
                    if (isNaturalGroundBlock(s)) {
                        groundY = sy;
                        break;
                    }
                }
                int baseSurfaceY = Math.max(groundY, waterTopY);
                double rimWall = AbyssShape.wallRadius(x, z, -baseSurfaceY);
                if (dist >= rimWall + rimWidth + 10.0 && dist >= AbyssShape.maxRadius(-minY) + 10.0) {
                    continue;
                }

                // Raised rim height. With the mountain ring: flat lip at the cliff edge, a jagged ring of
                // mountains, then a long slope down to the (Deep) Ocean floor. Without it: a smooth slope.
                int rimTopY = groundY;
                if (Config.RIM_HEIGHT > 0.0 && dist < rimWall + rimWidth) {
                    double lipY = Math.max(baseSurfaceY, sea) + AbyssShape.rimElevation(x, z);
                    double surf;
                    if (Config.MOUNTAIN_RING_ENABLED) {
                        surf = AbyssShape.mountainRingSurface(x, z, Math.max(0.0, dist - rimWall), lipY, groundY);
                    } else {
                        double t = Mth.clamp((dist - rimWall) / rimWidth, 0.0, 1.0);
                        double slope = 1.0 - (t * t * (3.0 - 2.0 * t));
                        surf = Mth.lerp(slope, groundY, lipY);
                    }
                    rimTopY = Math.min(maxY - 4, (int) Math.round(surf));
                }
                boolean columnRaised = rimTopY > groundY;
                // Above the lip the hole shape is extruded straight up, so the varying wall noise
                // never carves into the surrounding mountains.
                int crestY = sea + (int) Math.ceil(Config.RIM_HEIGHT * 1.35);

                int scanTopY = Math.min(maxY - 1, Math.max(highestNonAirY, Math.max(rimTopY + 24, baseSurfaceY + 24)));
                boolean topSurface = true;
                int paintLeft = 0;

                for (int y = scanTopY; y >= minY; y--) {
                    int depth = Math.max(-y, -crestY);
                    double wall = AbyssShape.wallRadius(x, z, depth) - AbyssShape.ledgeReach(x, z, depth);
                    pos.set(x, y, z);

                    // 1. Inside the open shaft (or above the raised rim crest inside the hole): carve to air.
                    if (AbyssShape.isOpen(x, z, depth)) {
                        boolean atBottomSeam = (y == minY + 1);
                        boolean placeCliffLight = y <= rimTopY
                                && ((atBottomSeam && seamLightCol)
                                || (cliffLightCol && Math.floorMod(depth, lightSpacing) == 0
                                && dist >= wall - 2.0 && dist <= wall - 0.5));
                        if (placeCliffLight) {
                            level.setBlock(pos, wallLight, 2);
                            changed = true;
                        } else {
                            BlockState existing = level.getBlockState(pos);
                            if (!existing.isAir() && !existing.is(Blocks.LIGHT)) {
                                level.setBlock(pos, AIR, 2);
                                changed = true;
                            }
                        }
                        topSurface = true;
                        paintLeft = 0;
                        continue;
                    }

                    // 2. Above the raised rim surface outside the hole: clear any trees/leaves/flowers
                    //    across the entire rim and mouth buffer so no vegetation is left floating or half-cut.
                    //    If the outer toe of the island slope dips below sea level in an ocean, keep ocean water above it.
                    if (y > rimTopY) {
                        BlockState existing = level.getBlockState(pos);
                        boolean underwaterToe = (waterTopY > groundY && y <= waterTopY && dist >= rimWall + 4.0);
                        if (underwaterToe) {
                            if (existing.getFluidState().isEmpty() && !existing.isAir()) {
                                level.setBlock(pos, Blocks.WATER.defaultBlockState(), 2);
                                changed = true;
                            }
                        } else if (!existing.isAir() && (columnRaised || dist < rimWall + 4.0 || isTreeOrPlantBlock(existing))) {
                            level.setBlock(pos, AIR, 2);
                            changed = true;
                        }
                        topSurface = true;
                        paintLeft = 0;
                        continue;
                    }

                    // 3. At or below rimTopY and outside the open hole: build the raised rim & cliff ledges.
                    //    Whenever a column is raised (columnRaised), fill solidly all the way down to groundY
                    //    so the raised rim never floats over water, low shores, flowers, or tree trunks.
                    BlockState existing = level.getBlockState(pos);
                    boolean inRaisedMound = (columnRaised && y >= groundY && dist < rimWall + rimWidth);
                    boolean inInnerCliffBand = (dist < AbyssShape.wallRadius(x, z, depth) + 6.0);
                    boolean preserveWater = allowWaterfall && !columnRaised && y <= baseSurfaceY && !existing.getFluidState().isEmpty();

                    if (inRaisedMound || (inInnerCliffBand && !preserveWater)) {
                        BlockState fill;
                        double uFromRim = dist - rimWall;
                        boolean highMountainRock = Config.MOUNTAIN_RING_ENABLED
                                && uFromRim > Config.MOUTH_LIP_WIDTH + 6.0
                                && y >= sea + 62 + AbyssShape.columnJitter(x, z, 8);
                        boolean snowCap = highMountainRock && y >= sea + 96 + AbyssShape.columnJitter(x, z, 6);
                        if (topSurface) {
                            if (snowCap) {
                                fill = Blocks.SNOW_BLOCK.defaultBlockState();
                                paintLeft = 2;
                            } else if (highMountainRock) {
                                fill = STONE;
                                paintLeft = 0;
                            } else {
                                fill = (y >= sea - 1) ? GRASS : DIRT;
                                paintLeft = 3;
                            }
                            if (ledgeLightCol && y >= sea - 1 && y + 2 <= scanTopY) {
                                lightPos.set(x, y + 2, z);
                                if (level.getBlockState(lightPos).isAir()) {
                                    level.setBlock(lightPos, wallLight, 2);
                                }
                            }
                        } else if (paintLeft > 0) {
                            fill = snowCap ? STONE : DIRT;
                            paintLeft--;
                        } else {
                            fill = wallRockAt(x, y, z, depth);
                        }
                        if (!existing.equals(fill)) {
                            level.setBlock(pos, fill, 2);
                            changed = true;
                        }
                        topSurface = false;
                        continue;
                    }

                    // Replace vanilla bedrock near the bottom border so no bedrock stripe is visible.
                    if (y < minY + 6 && dist < wall + 8.0 && existing.is(Blocks.BEDROCK)) {
                        level.setBlock(pos, wallRockAt(x, y, z, depth), 2);
                        changed = true;
                    }

                    // Dam oceans/underground aquifers along the cliff wall except in waterfall channels.
                    if (!allowWaterfall && dist >= wall && dist < wall + 2.5 && !existing.getFluidState().isEmpty()) {
                        level.setBlock(pos, wallRockAt(x, y, z, depth), 2);
                        changed = true;
                    }

                    topSurface = false;
                }
            }
        }
        return changed;
    }

    /**
     * Rock material for the Overworld cliff wall at {@code (x, y, z)}. Across {@code y = 0} ({@code depth = 0})
     * Stone blends smoothly into Deepslate, and across {@code y = -64} ({@code LAYER_1_TOP_DEPTH}) Deepslate
     * blends smoothly into Layer 1's Stone, using the exact same 3D noise veins as {@code AbyssLayerChunkGenerator}.
     */
    private static BlockState wallRockAt(int x, int y, int z, int depth) {
        if (!AbyssShape.useLowerMaterial(x, z, depth, 0)) {
            return STONE;
        }
        if (AbyssShape.useLowerMaterial(x, z, depth, AbyssShape.LAYER_1_TOP_DEPTH)) {
            return STONE;
        }
        return DEEPSLATE;
    }

    private static boolean isTreeOrPlantBlock(BlockState s) {
        return s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.is(BlockTags.REPLACEABLE)
                || s.is(BlockTags.FLOWERS) || s.is(BlockTags.SAPLINGS) || s.is(BlockTags.CROPS)
                || s.is(BlockTags.CAVE_VINES) || s.is(Blocks.BEE_NEST) || s.is(Blocks.COCOA)
                || s.is(Blocks.VINE) || s.is(Blocks.MANGROVE_ROOTS) || s.is(Blocks.MUDDY_MANGROVE_ROOTS)
                || s.is(Blocks.BAMBOO) || s.is(Blocks.SUGAR_CANE) || s.is(Blocks.CACTUS)
                || s.is(Blocks.PUMPKIN) || s.is(Blocks.MELON) || s.is(Blocks.MOSS_CARPET)
                || s.is(Blocks.MOSS_BLOCK) || s.is(Blocks.SNOW) || s.is(Blocks.BROWN_MUSHROOM_BLOCK)
                || s.is(Blocks.RED_MUSHROOM_BLOCK) || s.is(Blocks.MUSHROOM_STEM);
    }

    private static boolean isNaturalGroundBlock(BlockState s) {
        if (s.isAir() || !s.getFluidState().isEmpty() || s.is(Blocks.LIGHT)) {
            return false;
        }
        if (isTreeOrPlantBlock(s)
                || s.is(Blocks.AMETHYST_BLOCK) || s.is(Blocks.BUDDING_AMETHYST)
                || s.is(Blocks.AMETHYST_CLUSTER) || s.is(Blocks.LARGE_AMETHYST_BUD)
                || s.is(Blocks.MEDIUM_AMETHYST_BUD) || s.is(Blocks.SMALL_AMETHYST_BUD)
                || s.is(Blocks.CALCITE) || s.is(Blocks.SMOOTH_BASALT)) {
            return false;
        }
        return s.is(BlockTags.OVERWORLD_CARVER_REPLACEABLES)
                || s.is(BlockTags.DIRT)
                || s.is(BlockTags.SAND)
                || s.is(BlockTags.TERRACOTTA)
                || s.is(BlockTags.BASE_STONE_OVERWORLD)
                || s.is(Blocks.SANDSTONE)
                || s.is(Blocks.RED_SANDSTONE)
                || s.is(Blocks.GRAVEL)
                || s.is(Blocks.CLAY)
                || s.is(Blocks.SNOW_BLOCK)
                || s.is(Blocks.POWDER_SNOW)
                || s.is(Blocks.PACKED_ICE)
                || s.is(Blocks.BLUE_ICE)
                || s.is(Blocks.DRIPSTONE_BLOCK)
                || s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }
}
