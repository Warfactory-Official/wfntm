package com.wf.wfntm.mixin;

import com.hbm.world.feature.OreLayer3DFeature;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wfntm.world.NtmOres;
import net.minecraft.world.level.WorldGenLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Hematite, bauxite and malachite layers follow the surface. */
@Mixin(OreLayer3DFeature.class)
public abstract class OreLayerHeightMixin {
    @ModifyArg(method = "generate", index = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos$MutableBlockPos;set(III)Lnet/minecraft/core/BlockPos$MutableBlockPos;"))
    private static int wfntm$follow(int y, @Local(argsOnly = true) WorldGenLevel level, @Local(name = "x") int x, @Local(name = "z") int z) {
        return y + NtmOres.lift(level, x, z);
    }
}
