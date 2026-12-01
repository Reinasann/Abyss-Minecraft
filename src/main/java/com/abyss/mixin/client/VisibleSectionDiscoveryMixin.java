package com.abyss.mixin.client;

import com.abyss.Config;
import com.abyss.world.AbyssShape;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.render.VisibleSectionDiscovery;

/**
 * Fixes Immersive Portals culling the upper/lower dimension when the player is deep inside an Abyss layer,
 * and dynamically scales the minimum portal section discovery distance with {@link AbyssShape#maxOverallShellRadius()}.
 */
@Mixin(value = VisibleSectionDiscovery.class, remap = false)
public class VisibleSectionDiscoveryMixin {
    @Shadow
    private static SectionPos cameraSectionPos;

    @Shadow
    private static int viewDistance;

    private static int requiredPortalViewChunks() {
        int shapeChunks = Mth.clamp((int) Math.ceil((AbyssShape.maxOverallShellRadius() * 1.25) / 16.0), 12, 32);
        return Mth.clamp(Math.max(Config.PORTAL_CHUNK_LOAD_RADIUS + 2, shapeChunks), 8, 64);
    }

    @Inject(method = "updateViewDistance", at = @At("RETURN"))
    private static void abyss$ensureAbyssWallViewDistance(CallbackInfo ci) {
        int minView = requiredPortalViewChunks();
        int activeRange = minView + 8;
        if (cameraSectionPos != null
                && cameraSectionPos.x() * cameraSectionPos.x() + cameraSectionPos.z() * cameraSectionPos.z() <= activeRange * activeRange) {
            viewDistance = Math.max(viewDistance, minView);
        }
    }

    @Inject(method = "discoverBottomOrTopLayerVisibleChunks", at = @At("HEAD"))
    private static void abyss$anchorVerticalSectionOrigin(int cy, CallbackInfo ci) {
        if (cameraSectionPos != null) {
            cameraSectionPos = SectionPos.of(cameraSectionPos.x(), cy, cameraSectionPos.z());
            viewDistance = Math.max(viewDistance, requiredPortalViewChunks());
        }
    }
}
