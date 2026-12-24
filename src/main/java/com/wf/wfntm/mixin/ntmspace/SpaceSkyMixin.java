package com.wf.wfntm.mixin.ntmspace;

import com.ntmspace.world.SpaceSkies;
import com.wf.wfntm.empyrean.NtmEnvironment;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Empyrean draws the sky of its own planets, the overworld among them: NTM: Space draws no sky, satellites, clouds, fog
 * or eclipse there.
 */
@Mixin(value = SpaceSkies.class, remap = false)
public abstract class SpaceSkyMixin {
    @Inject(method = {"body", "airBody"}, at = @At("HEAD"), cancellable = true)
    private static void wfntm$empyreanSky(Level level, CallbackInfoReturnable<Object> cir) {
        if (NtmEnvironment.owns(level)) {
            cir.setReturnValue(null);
        }
    }
}
