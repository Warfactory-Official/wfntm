package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.wf.wflib.round.api.client.ClientRounds;
import com.wf.wfntm.empyrean.PlanetPull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** {@link RoundPullMixin} for the rounds a client draws. */
@Mixin(value = ClientRounds.class, remap = false)
public abstract class ClientRoundPullMixin {
    @ModifyExpressionValue(method = {"step", "reaim"}, at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/round/api/KineticPreset;gravity()F"))
    private static float wfntm$gravity(float gravity) {
        return (float) (gravity * PlanetPull.here().gravity());
    }

    @ModifyExpressionValue(method = {"step", "reaim"}, at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/round/api/Ricochet;decay(Lcom/wf/wflib/round/api/KineticPreset;DZ)D"))
    private static double wfntm$air(double decay) {
        return PlanetPull.here().decay(decay);
    }
}
