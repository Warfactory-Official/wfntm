package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.wf.mineassault.fire.Zeroing;
import com.wf.wfntm.empyrean.PlanetPull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A gun's sights are zeroed for the planet it is on. */
@Mixin(value = Zeroing.Flight.class, remap = false)
public abstract class ZeroPullMixin {
    @ModifyReturnValue(method = "of", at = @At("RETURN"))
    private static Zeroing.Flight wfntm$planet(Zeroing.Flight earth) {
        PlanetPull pull = PlanetPull.here();
        return pull.equals(PlanetPull.EARTH) ? earth : new Zeroing.Flight(earth.speed(),
                speed -> pull.decay(earth.decay().applyAsDouble(speed)), earth.gravity() * pull.gravity(), earth.accel(), earth.burn());
    }
}
