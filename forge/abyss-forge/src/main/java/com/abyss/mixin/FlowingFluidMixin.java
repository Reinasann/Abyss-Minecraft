package com.abyss.mixin;

import com.abyss.world.AbyssFluidPhysics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FlowingFluid.class)
public class FlowingFluidMixin {
    @Inject(method = "spreadTo", at = @At("HEAD"), cancellable = true)
    private void abyss$stopWaterfallAtMistPoint(LevelAccessor level, BlockPos pos, BlockState state,
                                                Direction direction, FluidState fluidState, CallbackInfo ci) {
        if (direction == Direction.DOWN && AbyssFluidPhysics.shouldStopDownwardSpread(level, pos)) {
            ci.cancel();
        }
    }
}
