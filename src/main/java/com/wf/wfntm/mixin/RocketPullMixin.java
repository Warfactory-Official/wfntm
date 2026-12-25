package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.wf.wflib.round.api.RocketEntity;
import com.wf.wfntm.empyrean.PlanetPull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** {@link RoundPullMixin} for unguided rockets. */
@Mixin(value = RocketEntity.class)
public abstract class RocketPullMixin {
    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", remap = false,
            target = "Lcom/wf/wflib/round/api/KineticPreset;gravity()F"))
    private float wfntm$gravity(float gravity) {
        return (float) (gravity * PlanetPull.of(((RocketEntity) (Object) this).level()).gravity());
    }

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", remap = false,
            target = "Lcom/wf/wflib/round/api/KineticPreset;decay(D)D"))
    private double wfntm$air(double decay) {
        return PlanetPull.of(((RocketEntity) (Object) this).level()).decay(decay);
    }
}
