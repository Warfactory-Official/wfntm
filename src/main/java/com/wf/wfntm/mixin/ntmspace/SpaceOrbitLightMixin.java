package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.ntmspace.client.OrbitSky;
import com.ntmspace.orbit.OrbitalStation;
import com.wf.wfntm.empyrean.NtmCoverage;
import com.wf.wfntm.empyrean.Sun;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A station at the sun is lit: Space would have it eclipsed by whatever planet lies ahead. */
@Mixin(value = OrbitSky.class, remap = false)
public abstract class SpaceOrbitLightMixin {
    @ModifyExpressionValue(method = "updateSky", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/world/SpaceSkies;eclipseFactor(Ljava/util/List;DD)D"))
    private static double wfntm$sunlit(double eclipse) {
        return NtmCoverage.EMPYREAN && Sun.near(OrbitalStation.clientStation) ? 0 : eclipse;
    }
}
