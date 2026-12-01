package com.abyss.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The block palette of a neighbouring layer, used to blend the cliff wall materials across the
 * border between two layers so there is no hard horizontal line at the seam.
 */
public record BlendPalette(BlockState wall, BlockState surface, BlockState under) {
    public static final Codec<BlendPalette> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockState.CODEC.fieldOf("wall_block").forGetter(BlendPalette::wall),
            BlockState.CODEC.fieldOf("surface_block").forGetter(BlendPalette::surface),
            BlockState.CODEC.fieldOf("under_block").forGetter(BlendPalette::under)
    ).apply(i, BlendPalette::new));
}
