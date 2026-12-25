package com.wf.wfntm.mixin.ntmspace;

import com.ntmspace.world.SolarSystem;
import com.wf.wfntm.empyrean.NtmCoverage;
import com.wf.wfntm.empyrean.Sun;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** At the star itself Space divides by its distance from the star, and asks for its year: the innermost planet's do. */
@Mixin(value = SolarSystem.Body.class, remap = false)
public abstract class SpaceSunPlanetMixin {
    @Shadow
    public SolarSystem.Body parent;

    @Inject(method = "getPlanet", at = @At("HEAD"), cancellable = true)
    private void wfntm$innermost(CallbackInfoReturnable<SolarSystem.Body> planet) {
        if (NtmCoverage.EMPYREAN && parent == null) {
            planet.setReturnValue(Sun.INNERMOST);
        }
    }
}
