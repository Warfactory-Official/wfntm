package com.wf.wfntm.mixin;

import com.hbm.world.feature.ColtanDepositFeature;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.wf.wfntm.world.NtmOres;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/** The world's one coltan deposit lies in the equatorial rainforest, and follows the surface. */
@Mixin(ColtanDepositFeature.class)
public abstract class ColtanDepositMixin {
    @ModifyExpressionValue(method = "place", at = @At(value = "INVOKE", ordinal = 0, remap = false, target = "Ljava/util/Random;nextGaussian()D"))
    private double wfntm$x(double drawn, FeaturePlaceContext<ColtanDepositFeature.Config> context) {
        int[] site = NtmOres.coltan(context.level().getLevel());
        return site == null ? drawn : site[0] / context.config().spread();
    }

    @ModifyExpressionValue(method = "place", at = @At(value = "INVOKE", ordinal = 1, remap = false, target = "Ljava/util/Random;nextGaussian()D"))
    private double wfntm$z(double drawn, FeaturePlaceContext<ColtanDepositFeature.Config> context) {
        int[] site = NtmOres.coltan(context.level().getLevel());
        return site == null ? drawn : site[1] / context.config().spread();
    }

    @ModifyArgs(method = "place", at = @At(value = "INVOKE", target = "Lcom/hbm/world/feature/OreVeinPlacer;placeVein(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/util/RandomSource;IIIILjava/util/function/Function;)V"))
    private void wfntm$follow(Args args) {
        args.set(3, args.<Integer>get(3) + NtmOres.lift(args.get(0), args.get(2), args.get(4)));
    }
}
