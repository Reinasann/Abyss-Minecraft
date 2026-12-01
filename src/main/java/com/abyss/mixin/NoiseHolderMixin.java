package com.abyss.mixin;

import com.abyss.Config;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * In Minecraft 1.18+, selecting {@code Single Biome: Ocean} in vanilla still generates dry land
 * continents above {@code y = 63} wherever the {@code minecraft:continentalness} noise is positive.
 * <p>
 * When {@link Config#OVERWORLD_DEEP_OCEAN} is enabled, this maps continentalness into the
 * genuine ocean band ({@code [-0.52, -0.22]}) so the entire Overworld outside the raised Abyss
 * island rim is a true ocean ({@code y = 34..52} seabed with water up to {@code y = 62}).
 */
@Mixin(DensityFunction.NoiseHolder.class)
public class NoiseHolderMixin {
    @Shadow
    @Final
    private Holder<NormalNoise.NoiseParameters> noiseData;

    @Inject(method = "getValue", at = @At("RETURN"), cancellable = true)
    private void abyss$clampContinentalnessToOcean(double x, double y, double z, CallbackInfoReturnable<Double> cir) {
        if (!Config.OVERWORLD_DEEP_OCEAN || this.noiseData == null) {
            return;
        }
        if (this.noiseData.is(Noises.CONTINENTALNESS) || this.noiseData.is(Noises.CONTINENTALNESS_LARGE)) {
            double v = cir.getReturnValueD();
            // Deep ocean band is roughly [-1.05, -0.455]; keep well inside it.
            cir.setReturnValue(-0.75 + 0.2 * Mth.clamp(v, -1.0, 1.0));
        }
    }
}
