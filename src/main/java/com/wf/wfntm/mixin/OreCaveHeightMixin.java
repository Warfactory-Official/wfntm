package com.wf.wfntm.mixin;

import com.hbm.world.feature.OreCaveFeature;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wfntm.world.NtmOres;
import net.minecraft.world.level.WorldGenLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Sulfur and asbestos caves follow the surface. */
@Mixin(OreCaveFeature.class)
public abstract class OreCaveHeightMixin {
    @ModifyExpressionValue(method = "generate", at = @At(value = "INVOKE", remap = false,
            target = "Lcom/hbm/world/feature/OreCaveFeature$Cave;yLevel()I"))
    private static int wfntm$follow(int y, @Local(argsOnly = true) WorldGenLevel level, @Local(name = "x") int x, @Local(name = "z") int z) {
        return y + NtmOres.lift(level, x, z);
    }
}
