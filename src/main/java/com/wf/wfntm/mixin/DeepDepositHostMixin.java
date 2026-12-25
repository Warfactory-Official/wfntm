package com.wf.wfntm.mixin;

import com.hbm.world.feature.DepthDepositPlacer;
import com.wf.wflib.world.api.Deeprock;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The floor of a Warfactory world is deeprock, not deepslate: NTM's depth deposits form in it too. */
@Mixin(DepthDepositPlacer.class)
public abstract class DeepDepositHostMixin {
    @Inject(method = "isHost", at = @At("RETURN"), cancellable = true)
    private static void wfntm$deeprock(BlockState current, BlockState genTarget, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() && genTarget.is(Blocks.STONE)
                && BuiltInRegistries.BLOCK.getKey(current.getBlock()).equals(Deeprock.BLOCK.getId())) {
            cir.setReturnValue(true);
        }
    }
}
