package com.abyss.world.feature;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.List;

/**
 * @param surface      block the vegetation grows on (e.g. grass_block / moss_block)
 * @param trees        placed features (use the vanilla "*_checked" ones) picked at random
 * @param treeChance   chance per surface block to try a tree
 * @param cover        small plants placed on top of the surface
 * @param coverChance  chance per surface block to place a cover plant
 * @param hanging      blocks hung under ledge ceilings (roots, spore blossoms...)
 * @param hangingChance chance per ceiling block
 */
public record LedgeVegetationConfig(
        BlockState surface,
        List<Holder<PlacedFeature>> trees,
        float treeChance,
        List<BlockState> cover,
        float coverChance,
        List<BlockState> hanging,
        float hangingChance
) implements FeatureConfiguration {
    public static final Codec<LedgeVegetationConfig> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockState.CODEC.fieldOf("surface").forGetter(LedgeVegetationConfig::surface),
            PlacedFeature.CODEC.listOf().optionalFieldOf("trees", List.of()).forGetter(LedgeVegetationConfig::trees),
            Codec.floatRange(0f, 1f).optionalFieldOf("tree_chance", 0f).forGetter(LedgeVegetationConfig::treeChance),
            BlockState.CODEC.listOf().optionalFieldOf("cover", List.of()).forGetter(LedgeVegetationConfig::cover),
            Codec.floatRange(0f, 1f).optionalFieldOf("cover_chance", 0f).forGetter(LedgeVegetationConfig::coverChance),
            BlockState.CODEC.listOf().optionalFieldOf("hanging", List.of()).forGetter(LedgeVegetationConfig::hanging),
            Codec.floatRange(0f, 1f).optionalFieldOf("hanging_chance", 0f).forGetter(LedgeVegetationConfig::hangingChance)
    ).apply(i, LedgeVegetationConfig::new));
}
