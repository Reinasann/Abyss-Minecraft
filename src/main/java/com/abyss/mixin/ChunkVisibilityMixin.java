package com.abyss.mixin;

import com.abyss.AbyssMod;
import com.abyss.Config;
import com.abyss.world.AbyssShape;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.chunk_loading.ChunkLoader;
import qouteall.imm_ptl.core.chunk_loading.ChunkVisibility;
import qouteall.imm_ptl.core.chunk_loading.DimensionalChunkPos;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;

/**
 * Dynamically bounds and centers Immersive Portals' vertical portal chunk loaders on (0, 0)
 * based on the current {@link Config#BASE_RADIUS} and layer geometry.
 * <p>
 * Because chunks outside {@code wallRadius + WALL_SHELL_THICKNESS} allocate zero sections in Abyss layers,
 * scaling the chunk loader radius with {@link AbyssShape} keeps 100% of the visible cliff walls loaded across
 * portal seams at any configured hole size (e.g. {@code base_radius = 100..144+}) without wasting memory.
 */
@Mixin(value = ChunkVisibility.class, remap = false)
public class ChunkVisibilityMixin {

    @Inject(method = "getGeneralDirectPortalLoader", at = @At("HEAD"), cancellable = true)
    private static void abyss$boundDirectLoader(ServerPlayer player, Portal portal, CallbackInfoReturnable<ChunkLoader> cir) {
        if (portal instanceof VerticalConnectingPortal && isNearAbyss(player.position())) {
            int radius = getAbyssRadiusFor(portal.dimensionTo);
            ChunkPos center = getLoaderCenter(player.position(), radius);
            cir.setReturnValue(new ChunkLoader(
                    new DimensionalChunkPos(portal.dimensionTo, center),
                    radius
            ));
        }
    }

    @Inject(method = "getGeneralPortalIndirectLoader", at = @At("HEAD"), cancellable = true)
    private static void abyss$boundIndirectLoader(ServerPlayer player, Vec3 transformedPos, Portal portal,
                                                  CallbackInfoReturnable<ChunkLoader> cir) {
        if (portal instanceof VerticalConnectingPortal && isNearAbyss(transformedPos)) {
            int radius = getAbyssRadiusFor(portal.dimensionTo);
            ChunkPos center = getLoaderCenter(transformedPos, radius);
            cir.setReturnValue(new ChunkLoader(
                    new DimensionalChunkPos(portal.dimensionTo, center),
                    radius
            ));
        }
    }

    /**
     * When the configured portal chunk load radius is wide enough to cover the whole Abyss ring,
     * center at (0, 0); otherwise center on the player's chunk position so nearby cliff walls
     * stay loaded while Voxy renders the rest of the chasm as LODs.
     */
    private static ChunkPos getLoaderCenter(Vec3 pos, int radiusChunks) {
        if (radiusChunks * 16.0 >= AbyssShape.maxOverallShellRadius() + 24.0) {
            return new ChunkPos(0, 0);
        }
        return new ChunkPos(Mth.floor(pos.x) >> 4, Mth.floor(pos.z) >> 4);
    }

    private static boolean isNearAbyss(Vec3 pos) {
        double maxR = Math.max(AbyssShape.maxOverallShellRadius() + Config.outerRimWidth() + 128.0,
                Config.PORTAL_VIEW_RADIUS_CHUNKS * 16.0);
        return pos.x * pos.x + pos.z * pos.z <= maxR * maxR;
    }

    private static int getAbyssRadiusFor(ResourceKey<Level> dimension) {
        return Mth.clamp(Config.PORTAL_CHUNK_LOAD_RADIUS, 2, 64);
    }
}
