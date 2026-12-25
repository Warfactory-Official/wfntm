package com.wf.wfntm.mixin;

import com.hbm.items.tool.ItemColtanCompass;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wfntm.world.NtmOres;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The coltan compass points where {@link NtmOres#coltan} put the deposit. */
@Mixin(ItemColtanCompass.class)
public abstract class ColtanCompassMixin {
    @ModifyExpressionValue(method = "compatInventoryTick", at = @At(value = "INVOKE", ordinal = 0, remap = false, target = "Ljava/util/Random;nextGaussian()D"))
    private double wfntm$x(double drawn, @Local(argsOnly = true) ServerLevel level) {
        int[] site = NtmOres.coltan(level);
        return site == null ? drawn : site[0] / NtmOres.COLTAN_SPREAD;
    }

    @ModifyExpressionValue(method = "compatInventoryTick", at = @At(value = "INVOKE", ordinal = 1, remap = false, target = "Ljava/util/Random;nextGaussian()D"))
    private double wfntm$z(double drawn, @Local(argsOnly = true) ServerLevel level) {
        int[] site = NtmOres.coltan(level);
        return site == null ? drawn : site[1] / NtmOres.COLTAN_SPREAD;
    }
}
