package com.wf.wfntm.mixin;

import com.wf.wfntm.world.NtmOres;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.placement.HeightRangePlacement;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.stream.Stream;

/** Ores follow the surface in a Warfactory world. */
@Mixin(HeightRangePlacement.class)
public abstract class OreHeightMixin {
    @Inject(method = "getPositions", at = @At("RETURN"), cancellable = true)
    private void wfntm$follow(PlacementContext context, RandomSource random, BlockPos pos, CallbackInfoReturnable<Stream<BlockPos>> cir) {
        FeatureConfiguration config = context.topFeature().map(f -> f.feature().value().config()).orElse(null);
        if (config != null) {
            cir.setReturnValue(cir.getReturnValue()
                    .map(p -> p.atY(NtmOres.height(context.getLevel(), config, p.getX(), p.getY(), p.getZ()))));
        }
    }
}
