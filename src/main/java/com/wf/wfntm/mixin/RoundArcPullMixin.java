package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.wf.wflib.round.api.RoundArc;
import com.wf.wfntm.empyrean.PlanetPull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** {@link RoundPullMixin} for the arcs a bomb sight draws. */
@Mixin(value = RoundArc.class, remap = false)
public abstract class RoundArcPullMixin {
    @ModifyExpressionValue(method = {"predict", "predictPowered"}, at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/round/api/KineticPreset;gravity()F"))
    private static float wfntm$gravity(float gravity) {
        return (float) (gravity * PlanetPull.here().gravity());
    }

    @ModifyExpressionValue(method = "predict", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/round/api/Ricochet;decay(Lcom/wf/wflib/round/api/KineticPreset;DZ)D"))
    private static double wfntm$air(double decay) {
        return PlanetPull.here().decay(decay);
    }

    @ModifyExpressionValue(method = "predictPowered", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/round/api/KineticPreset;decay(D)D"))
    private static double wfntm$airPowered(double decay) {
        return PlanetPull.here().decay(decay);
    }
}
