package com.abyss.mixin;

import com.abyss.AbyssMod;
import com.abyss.Config;
import com.abyss.world.AbyssOceanChunkGenerator;
import com.abyss.world.AbyssShape;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Prevents vanilla Overworld features (Amethyst Geodes, Trees, Giant Mushrooms, Dungeons, etc.)
 * from generating inside the Abyss shaft or across the raised crater rim where they could
 * spill blocks across chunk boundaries after {@code AbyssHoleFeature} has already carved a chunk.
 */
@Mixin(Feature.class)
public abstract class FeatureMixin {
    @Inject(
            method = "place(Lnet/minecraft/world/level/levelgen/feature/configurations/FeatureConfiguration;Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void abyss$filterOverworldFeaturesNearHole(
            FeatureConfiguration config,
            WorldGenLevel level,
            ChunkGenerator generator,
            RandomSource random,
            BlockPos origin,
            CallbackInfoReturnable<Boolean> cir
    ) {
        Feature<?> self = (Feature<?>) (Object) this;
        if (self == AbyssMod.ABYSS_HOLE || self == AbyssMod.LEDGE_VEGETATION) {
            return;
        }

        // Globally block vanilla feature-based structures (Dungeons, Amethyst Geodes, Fossils, Desert Wells, Bonus Chest)
        // everywhere when Config.DISABLE_VANILLA_STRUCTURES is enabled.
        if (Config.DISABLE_VANILLA_STRUCTURES && (
                self == Feature.MONSTER_ROOM
                        || self == Feature.GEODE
                        || self == Feature.FOSSIL
                        || self == Feature.DESERT_WELL
                        || self == Feature.BONUS_CHEST)) {
            cir.setReturnValue(false);
            return;
        }

        if (level.getLevel().dimension() != Level.OVERWORLD) {
            return;
        }

        int x = origin.getX();
        int y = origin.getY();
        int z = origin.getZ();
        double distSq = (double) x * x + (double) z * z;
        double rimWidth = Config.outerRimWidth();
        double outerLimit = AbyssShape.maxRadius(-level.getMinBuildHeight()) + rimWidth + 24.0;

        // Protect the thin 3-4 block ocean floor of AbyssOceanChunkGenerator from lakes, springs, and underground blobs.
        if (generator instanceof AbyssOceanChunkGenerator && distSq > outerLimit * outerLimit) {
            if (self == Feature.LAKE
                    || self == Feature.SPRING
                    || self == Feature.ORE
                    || self == Feature.SCATTERED_ORE
                    || self == Feature.DRIPSTONE_CLUSTER
                    || self == Feature.LARGE_DRIPSTONE
                    || self == Feature.POINTED_DRIPSTONE
                    || self == Feature.SCULK_PATCH
                    || self == Feature.MULTIFACE_GROWTH) {
                cir.setReturnValue(false);
            }
            return;
        }

        if (distSq > outerLimit * outerLimit) {
            return;
        }

        // 1. Block Amethyst Geodes, Dungeons, Fossils, Lakes, and large cave formations
        //    anywhere inside the Abyss shaft or its cliff wall shell.
        if (self == Feature.GEODE
                || self == Feature.MONSTER_ROOM
                || self == Feature.FOSSIL
                || self == Feature.LAKE
                || self == Feature.DESERT_WELL
                || self == Feature.DRIPSTONE_CLUSTER
                || self == Feature.LARGE_DRIPSTONE
                || self == Feature.POINTED_DRIPSTONE
                || self == Feature.SCULK_PATCH
                || self == Feature.MULTIFACE_GROWTH) {
            double geodeLimit = AbyssShape.maxRadius(-level.getMinBuildHeight()) + 28.0;
            if (distSq <= geodeLimit * geodeLimit) {
                cir.setReturnValue(false);
                return;
            }
        }

        // 2. Block Overworld trees, giant mushrooms, bamboo, azalea root systems, and vines
        //    inside the Abyss mouth and across the raised crater rim (including a canopy buffer
        //    so neighboring chunks never spill leaves/branches into the rim or hole).
        if (self == Feature.TREE
                || self == Feature.HUGE_BROWN_MUSHROOM
                || self == Feature.HUGE_RED_MUSHROOM
                || self == Feature.BAMBOO
                || self == Feature.ROOT_SYSTEM
                || self == Feature.VINES
                || self == Feature.VEGETATION_PATCH
                || self == Feature.WATERLOGGED_VEGETATION_PATCH
                || self == Feature.FOREST_ROCK) {
            double rimWall = AbyssShape.wallRadius(x, z, -y);
            double treeLimit = rimWall + rimWidth + 10.0;
            if (distSq <= treeLimit * treeLimit) {
                cir.setReturnValue(false);
                return;
            }
        }

        // 3. Block any other vanilla feature whose origin lies inside the open Abyss shaft
        //    or on the raised rim slope.
        int depth = -y;
        if (AbyssShape.isOpen(x, z, depth)) {
            cir.setReturnValue(false);
            return;
        }
        double rimWall = AbyssShape.wallRadius(x, z, depth);
        if (Config.RIM_HEIGHT > 0.0 && distSq < (rimWall + rimWidth) * (rimWall + rimWidth)) {
            if (self == Feature.FLOWER
                    || self == Feature.NO_BONEMEAL_FLOWER
                    || self == Feature.RANDOM_PATCH
                    || self == Feature.SIMPLE_BLOCK
                    || self == Feature.BLOCK_PILE
                    || self == Feature.SPRING) {
                cir.setReturnValue(false);
            }
        }
    }
}
