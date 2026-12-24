package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.ntmspace.orbit.Orbit;
import com.ntmspace.orbit.OrbitEnvironment;
import com.ntmspace.orbit.OrbitalStation;
import com.wf.wfntm.empyrean.PlanetCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Who falls out of Space's orbit comes down on a cube planet's face, not in a gap between two. */
@Mixin(value = OrbitEnvironment.class, remap = false)
public abstract class SpaceOrbitFallMixin {
    @ModifyExpressionValue(method = "orbitFall", at = @At(value = "FIELD",
            target = "Lcom/ntmspace/config/SpaceConfig;maxProbeDistance:I"))
    private static int wfntm$fallOnFace(int range, @Local OrbitalStation station) {
        return PlanetCompat.reach(Orbit.levelOf(station.orbiting), range);
    }
}
