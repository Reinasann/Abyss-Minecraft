package com.abyss.mixin.client;

import com.abyss.Config;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.render.PortalRenderer;

/**
 * Ensures {@link PortalRenderer#getRenderRange()} stays large enough to render stacked
 * 1024-block-tall Abyss vertical portals even when vanilla render distance is set low (e.g. 8 chunks).
 */
@Mixin(value = PortalRenderer.class, remap = false)
public class PortalRendererMixin {

    @Inject(method = "getRenderRange", at = @At("RETURN"), cancellable = true)
    private static void abyss$extendPortalRenderRange(CallbackInfoReturnable<Double> cir) {
        double configured = Config.PORTAL_RENDER_RANGE_BLOCKS;
        if (cir.getReturnValueD() < configured) {
            cir.setReturnValue(configured);
        }
    }
}
