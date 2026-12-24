package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.ntmspace.world.CelestialBodies;
import com.ntmspace.world.SolarRadiation;
import com.ntmspace.world.SolarSystem;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The bare sun still burns on Space's own planets whose sky Empyrean draws ({@link SpaceSkyMixin}). */
@Mixin(value = SolarRadiation.class, remap = false)
public abstract class SpaceRadiationMixin {
    @ModifyExpressionValue(method = "skyRadiation", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/world/SpaceSkies;body(Lnet/minecraft/world/level/Level;)Lcom/ntmspace/world/SolarSystem$Body;"))
    private static SolarSystem.Body wfntm$sunOnSharedPlanets(SolarSystem.Body body, @Local(argsOnly = true) ServerLevel level) {
        CelestialBodies.Body surface = body == null ? CelestialBodies.of(level) : null;
        return surface == null ? body : SolarSystem.body(surface.name());
    }
}
