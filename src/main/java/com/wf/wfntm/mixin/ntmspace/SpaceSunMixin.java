package com.wf.wfntm.mixin.ntmspace;

import com.ntmspace.world.SolarSystem;
import com.wf.wfntm.empyrean.NtmCoverage;
import com.wf.wfntm.empyrean.Sun;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Space knows no trips to the star and gives them for nothing. */
@Mixin(value = SolarSystem.class, remap = false)
public abstract class SpaceSunMixin {
    @Inject(method = "getDeltaVBetween", at = @At("HEAD"), cancellable = true)
    private static void wfntm$toSun(SolarSystem.Body start, SolarSystem.Body end, CallbackInfoReturnable<Double> deltaV) {
        if (NtmCoverage.EMPYREAN && start != end && (start == Sun.BODY || end == Sun.BODY)) {
            deltaV.setReturnValue(Sun.deltaV(start == Sun.BODY ? end : start));
        }
    }
}
