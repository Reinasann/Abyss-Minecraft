package com.abyss.mixin;

import com.abyss.AbyssMod;
import com.abyss.world.AbyssShape;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Prevents sky light from resetting to 15 at the top of Layer 1 and Layer 2 for columns (x, z)
 * that were already shadowed by cliff walls or ledges in the dimension above.
 * <p>
 * Without this, the bottom of the upper dimension has {@code SkyLight = 0} under overhangs while
 * the top of the lower dimension immediately below the portal resets to {@code SkyLight = 15},
 * creating a sharp horizontal brightness line at every dimension seam.
 */
@Mixin(ChunkSkyLightSources.class)
public class ChunkSkyLightSourcesMixin {
    private static final ResourceLocation FOREST_BIOME_ID = AbyssMod.id("forest_of_temptation");
    private static final ResourceLocation FAULT_BIOME_ID = AbyssMod.id("great_fault");
    private static final ResourceLocation GOBLET_BIOME_ID = AbyssMod.id("goblet_of_giants");
    private static final ResourceLocation SEA_BIOME_ID = AbyssMod.id("sea_of_corpses");
    private static final ResourceLocation CAPITAL_BIOME_ID = AbyssMod.id("capital_of_the_unreturned");
    private static final ResourceLocation MAELSTROM_BIOME_ID = AbyssMod.id("final_maelstrom");

    @Unique
    private boolean abyss$isLayer;
    @Unique
    private boolean abyss$hasBlockedColumn;
    @Unique
    private int abyss$minBlockX;
    @Unique
    private int abyss$minBlockZ;
    @Unique
    private int abyss$borderDepth = AbyssShape.LAYER_1_TOP_DEPTH;

    @Inject(method = "fillFrom", at = @At("HEAD"))
    private void abyss$captureChunkContext(ChunkAccess chunk, CallbackInfo ci) {
        if (chunk.getMinBuildHeight() != 0 || chunk.getMaxBuildHeight() != AbyssShape.LAYER_HEIGHT) {
            this.abyss$isLayer = false;
            return;
        }
        this.abyss$isLayer = true;
        this.abyss$minBlockX = chunk.getPos().getMinBlockX();
        this.abyss$minBlockZ = chunk.getPos().getMinBlockZ();
        int borderDepth = AbyssShape.LAYER_1_TOP_DEPTH;
        try {
            Holder<Biome> biome = chunk.getNoiseBiome(0, 0, 0);
            if (biome != null) {
                if (biome.is(FOREST_BIOME_ID)) {
                    borderDepth = AbyssShape.LAYER_2_TOP_DEPTH;
                } else if (biome.is(FAULT_BIOME_ID)) {
                    borderDepth = AbyssShape.LAYER_3_TOP_DEPTH;
                } else if (biome.is(GOBLET_BIOME_ID)) {
                    borderDepth = AbyssShape.LAYER_4_TOP_DEPTH;
                } else if (biome.is(SEA_BIOME_ID)) {
                    borderDepth = AbyssShape.LAYER_5_TOP_DEPTH;
                } else if (biome.is(CAPITAL_BIOME_ID)) {
                    borderDepth = AbyssShape.LAYER_6_TOP_DEPTH;
                } else if (biome.is(MAELSTROM_BIOME_ID)) {
                    borderDepth = AbyssShape.LAYER_7_TOP_DEPTH;
                }
            }
        } catch (Throwable ignored) {
        }
        this.abyss$borderDepth = borderDepth;
        boolean anyBlocked = false;
        for (int lz = 0; lz < 16 && !anyBlocked; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                if (AbyssShape.isSkyBlockedAbove(this.abyss$minBlockX + lx, this.abyss$minBlockZ + lz, borderDepth)) {
                    anyBlocked = true;
                    break;
                }
            }
        }
        this.abyss$hasBlockedColumn = anyBlocked;
    }

    @Inject(method = "findLowestSourceY", at = @At("HEAD"), cancellable = true)
    private void abyss$matchUpperLayerSkyShadow(ChunkAccess chunk, int highestSectionIndex, int lx, int lz,
                                                CallbackInfoReturnable<Integer> cir) {
        if (!this.abyss$isLayer) {
            return;
        }
        int x = this.abyss$minBlockX + lx;
        int z = this.abyss$minBlockZ + lz;
        if (AbyssShape.isSkyBlockedAbove(x, z, this.abyss$borderDepth)) {
            cir.setReturnValue(chunk.getMaxBuildHeight());
        }
    }

    @Inject(method = "getLowestSourceY", at = @At("HEAD"), cancellable = true)
    private void abyss$enforceBlockedColumnSourceY(int lx, int lz, CallbackInfoReturnable<Integer> cir) {
        if (this.abyss$isLayer && this.abyss$hasBlockedColumn) {
            int x = this.abyss$minBlockX + lx;
            int z = this.abyss$minBlockZ + lz;
            if (AbyssShape.isSkyBlockedAbove(x, z, this.abyss$borderDepth)) {
                cir.setReturnValue(AbyssShape.LAYER_HEIGHT);
            }
        }
    }

    @Inject(method = "getHighestLowestSourceY", at = @At("RETURN"), cancellable = true)
    private void abyss$enforceHighestBlockedSourceY(CallbackInfoReturnable<Integer> cir) {
        if (this.abyss$isLayer && this.abyss$hasBlockedColumn && cir.getReturnValueI() < AbyssShape.LAYER_HEIGHT) {
            cir.setReturnValue(AbyssShape.LAYER_HEIGHT);
        }
    }
}
