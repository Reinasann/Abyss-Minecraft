package com.abyss.mixin.client;

import com.abyss.Config;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;
import qouteall.imm_ptl.core.render.ViewAreaRenderer;

import java.util.function.Consumer;

/**
 * Expands the rendered stencil/view quad of {@link VerticalConnectingPortal} to {@link Config#PORTAL_VIEW_RADIUS_CHUNKS}
 * and disables Immersive Portals' {@code 200.0 / distToPlane} shrink factor.
 * <p>
 * Without this mixin, looking up or down through a 1024-block Abyss layer shrinks the portal view window
 * to a small square (~4-8 chunks wide), clipping both vanilla chunks and Voxy's distant LODs to empty sky.
 */
@Mixin(value = ViewAreaRenderer.class, remap = false)
public class ViewAreaRendererMixin {

    @Inject(method = "generateTriangleForGlobalPortal", at = @At("HEAD"), cancellable = true)
    private static void abyss$expandVerticalPortalViewArea(
            Consumer<Vec3> vertexOutput,
            Portal portal,
            Vec3 portalOriginRelativeToCamera,
            CallbackInfo ci) {
        if (!(portal instanceof VerticalConnectingPortal)) {
            return;
        }

        Vec3 cameraLocal = portalOriginRelativeToCamera.scale(-1.0);
        double cx = cameraLocal.dot(portal.axisW);
        double cy = cameraLocal.dot(portal.axisH);
        double radius = Mth.clamp(Config.PORTAL_VIEW_RADIUS_CHUNKS * 16.0, 256.0, 16384.0);

        Vec3 p0 = portal.getPointInPlaneLocalClamped(radius + cx, -radius + cy).add(portalOriginRelativeToCamera);
        Vec3 p1 = portal.getPointInPlaneLocalClamped(-radius + cx, -radius + cy).add(portalOriginRelativeToCamera);
        Vec3 p2 = portal.getPointInPlaneLocalClamped(radius + cx, radius + cy).add(portalOriginRelativeToCamera);
        Vec3 p3 = portal.getPointInPlaneLocalClamped(-radius + cx, radius + cy).add(portalOriginRelativeToCamera);

        // Matches ViewAreaRenderer.putIntoQuad(vertexOutput, p0, p2, p3, p1) exact winding order:
        vertexOutput.accept(p2);
        vertexOutput.accept(p3);
        vertexOutput.accept(p1);
        vertexOutput.accept(p1);
        vertexOutput.accept(p0);
        vertexOutput.accept(p2);

        ci.cancel();
    }
}
