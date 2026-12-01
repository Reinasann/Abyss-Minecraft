package com.abyss.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.ducks.IEParticleManager;
import qouteall.imm_ptl.core.mixin.client.particle.IEParticle;

/**
 * Allows waterfall mist particles on the other side of a vertical portal to tick in real time
 * with their own {@link ClientLevel} bound, instead of being frozen by Immersive Portals'
 * default {@code onTickParticle} check.
 */
@Mixin(value = ParticleEngine.class, priority = 500)
public class ParticleEngineMixin {
    @Unique
    private ClientLevel abyss$savedLevel;

    @Inject(method = "tick", at = @At("HEAD"))
    private void abyss$saveLevelBeforeTick(CallbackInfo ci) {
        this.abyss$savedLevel = Minecraft.getInstance().level;
    }

    @Inject(method = "tickParticle", at = @At("HEAD"))
    private void abyss$bindParticleWorld(Particle particle, CallbackInfo ci) {
        ClientLevel particleWorld = ((IEParticle) particle).portal_getWorld();
        if (particleWorld != null) {
            Minecraft.getInstance().level = particleWorld;
            ((IEParticleManager) this).ip_setWorld(particleWorld);
        }
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void abyss$restoreLevelAfterTick(CallbackInfo ci) {
        if (this.abyss$savedLevel != null) {
            Minecraft.getInstance().level = this.abyss$savedLevel;
            ((IEParticleManager) this).ip_setWorld(this.abyss$savedLevel);
            this.abyss$savedLevel = null;
        }
    }
}
