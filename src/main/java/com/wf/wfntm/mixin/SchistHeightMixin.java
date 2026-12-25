package com.wf.wfntm.mixin;

import com.hbm.world.feature.SchistStratumFeature;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wfntm.world.NtmOres;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The gneiss band follows the surface, as the ores inside it do. */
@Mixin(SchistStratumFeature.class)
public abstract class SchistHeightMixin {
    @ModifyExpressionValue(method = "place", at = @At(value = "INVOKE", remap = false,
            target = "Lcom/hbm/world/feature/SchistStratumFeature$Config;yLevel()I"))
    private int wfntm$follow(int y, FeaturePlaceContext<?> context, @Local(name = "x") int x, @Local(name = "z") int z) {
        return y + NtmOres.lift(context.level(), x, z);
    }
}
