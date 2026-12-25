package com.wf.wfntm.mixin;

import com.hbm.world.feature.AustraliumFeature;
import com.wf.wfntm.world.NtmOres;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/** Australium follows the surface. */
@Mixin(AustraliumFeature.class)
public abstract class AustraliumHeightMixin {
    @ModifyArgs(method = "place", at = @At(value = "INVOKE", target = "Lcom/hbm/world/feature/OreVeinPlacer;placeVein(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/util/RandomSource;IIIILjava/util/function/Function;)V"))
    private void wfntm$follow(Args args) {
        args.set(3, args.<Integer>get(3) + NtmOres.lift(args.get(0), args.get(2), args.get(4)));
    }
}
