package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.ntmspace.client.CelestialWeather;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Empyrean is a weather mod to NTM: Space, which then leaves the overworld's rain alone. */
@Mixin(value = CelestialWeather.class, remap = false)
public abstract class SpaceRainMixin {
    @ModifyExpressionValue(method = "init", at = @At(value = "INVOKE",
            target = "Ldev/golem/core/client/Precipitation;weatherModLoaded()Z"))
    private static boolean wfntm$empyreanRain(boolean loaded) {
        return true;
    }
}
