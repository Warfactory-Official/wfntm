package com.wf.wfntm.mixin.ntmspace;

import com.ntmspace.trait.CelestialTraits;
import com.ntmspace.world.CelestialBodies;
import com.wf.wfntm.empyrean.NtmEnvironment;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * NTM: Space takes a level it does not know for Kerbin, air and all. Empyrean's airless places are bodies of their own:
 * nothing is known of one by default, so it is a vacuum without groundwater, and gas released there stays there.
 */
@Mixin(value = CelestialTraits.class, remap = false)
public abstract class SpaceBodyMixin {
    @Inject(method = "bodyOf", at = @At("HEAD"), cancellable = true)
    private static void wfntm$empyreanBody(Level level, CallbackInfoReturnable<String> cir) {
        if (CelestialBodies.of(level) == null && NtmEnvironment.airless(level)) {
            cir.setReturnValue(level.dimension().location().toString());
        }
    }
}
