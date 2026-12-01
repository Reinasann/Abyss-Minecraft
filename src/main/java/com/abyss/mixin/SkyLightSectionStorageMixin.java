package com.abyss.mixin;

import com.abyss.AbyssMod;
import com.abyss.world.AbyssShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.DataLayerStorageMap;
import net.minecraft.world.level.lighting.LayerLightSectionStorage;
import net.minecraft.world.level.lighting.SkyLightSectionStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Ensures sky-light queries across the Overworld and Abyss layers follow a single continuous
 * function of global coordinates {@code (x, z, depth)}.
 * <p>
 * In vanilla Minecraft, {@link SkyLightSectionStorage#getLightValue(long, boolean)} unconditionally
 * returns {@code 15} whenever {@code sectionY >= topSectionY} (such as at {@code y = 1024} directly
 * above the top block row {@code y = 1023} of Layer 1 / Layer 2, or inside air-only top sections of
 * adjacent chunks). Clamping sky-light queries and newly created data layers to
 * {@link AbyssShape#skyLightCap(int, int, int)} eliminates the brightness jump at every portal seam.
 */
@Mixin(SkyLightSectionStorage.class)
public abstract class SkyLightSectionStorageMixin<M extends DataLayerStorageMap<M>>
        extends LayerLightSectionStorage<M> {

    protected SkyLightSectionStorageMixin(LightLayer layer, LightChunkGetter chunkSource, M map) {
        super(layer, chunkSource, map);
    }

    @Unique
    private int abyss$depthOf(int y) {
        BlockGetter getter = this.chunkSource.getLevel();
        if (getter instanceof Level level) {
            return AbyssShape.depthOf(level.dimension(), y, level.getMaxBuildHeight());
        }
        if (getter != null && getter.getMinBuildHeight() == 0
                && getter.getMaxBuildHeight() == AbyssShape.LAYER_HEIGHT) {
            return AbyssShape.LAYER_1_TOP_DEPTH + (AbyssShape.LAYER_HEIGHT - y);
        }
        return Integer.MIN_VALUE;
    }

    @Unique
    private int abyss$layerBorderDepth() {
        BlockGetter getter = this.chunkSource.getLevel();
        if (getter instanceof Level level) {
            return AbyssShape.layerTopDepth(level.dimension());
        }
        if (getter != null && getter.getMinBuildHeight() == 0
                && getter.getMaxBuildHeight() == AbyssShape.LAYER_HEIGHT) {
            return AbyssShape.LAYER_1_TOP_DEPTH;
        }
        return -1;
    }

    @Inject(method = "getLightValue(JZ)I", at = @At("RETURN"), cancellable = true)
    private void abyss$clampSeamSkyLight(long blockPos, boolean updating, CallbackInfoReturnable<Integer> cir) {
        int val = cir.getReturnValueI();
        if (val <= 0) {
            return;
        }
        int y = BlockPos.getY(blockPos);
        int depth = this.abyss$depthOf(y);
        if (depth <= 0) {
            return;
        }
        int x = BlockPos.getX(blockPos);
        int z = BlockPos.getZ(blockPos);
        int cap = AbyssShape.skyLightCap(x, z, depth);
        if (val > cap) {
            cir.setReturnValue(cap);
        }
    }

    @Inject(method = "createDataLayer", at = @At("RETURN"))
    private void abyss$maskBlockedColumnsInNewLayer(long sectionPos, CallbackInfoReturnable<DataLayer> cir) {
        int borderDepth = this.abyss$layerBorderDepth();
        if (borderDepth < 0) {
            return;
        }
        DataLayer layer = cir.getReturnValue();
        if (layer == null || layer.isEmpty()) {
            return;
        }
        int minX = SectionPos.sectionToBlockCoord(SectionPos.x(sectionPos));
        int minZ = SectionPos.sectionToBlockCoord(SectionPos.z(sectionPos));
        if (AbyssShape.isChunkOutsideRadius(SectionPos.x(sectionPos), SectionPos.z(sectionPos),
                AbyssShape.maxShellRadius(borderDepth + AbyssShape.LAYER_HEIGHT))) {
            return;
        }
        for (int lz = 0; lz < 16; lz++) {
            int z = minZ + lz;
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                if (AbyssShape.isSkyBlockedAbove(x, z, borderDepth)) {
                    for (int ly = 0; ly < 16; ly++) {
                        layer.set(lx, ly, lz, 0);
                    }
                }
            }
        }
    }
}
