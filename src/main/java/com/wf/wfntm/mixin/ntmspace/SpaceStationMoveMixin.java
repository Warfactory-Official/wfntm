package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.ntmspace.orbit.OrbitalStation;
import com.ntmspace.world.SolarSystem;
import com.wf.wfntm.empyrean.NtmCoverage;
import com.wf.wfntm.empyrean.SpaceStations;
import com.wf.wfntm.empyrean.Sun;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A journey to the body a station is over already takes it round that body: what it costs and how long it takes. At the sun nothing hides it. */
@Mixin(value = OrbitalStation.class, remap = false)
public abstract class SpaceStationMoveMixin {
    @Shadow
    public SolarSystem.Body orbiting;

    @Shadow
    public SolarSystem.Body target;

    @ModifyExpressionValue(method = "canTravel", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/world/SolarSystem;getDeltaVBetween(Lcom/ntmspace/world/SolarSystem$Body;Lcom/ntmspace/world/SolarSystem$Body;)D"))
    private double wfntm$round(double deltaV, SolarSystem.Body from, SolarSystem.Body to) {
        return NtmCoverage.EMPYREAN && from == to ? SpaceStations.deltaV((OrbitalStation) (Object) this) : deltaV;
    }

    @Inject(method = "getTransferTime", at = @At("HEAD"), cancellable = true)
    private void wfntm$roundTime(Level level, CallbackInfoReturnable<Integer> time) {
        if (NtmCoverage.EMPYREAN && orbiting == target) {
            time.setReturnValue(SpaceStations.moveTicks((OrbitalStation) (Object) this));
        }
    }

    @Inject(method = "getEclipseAmount", at = @At("HEAD"), cancellable = true)
    private void wfntm$sunlit(long time, CallbackInfoReturnable<Double> eclipse) {
        if (NtmCoverage.EMPYREAN && Sun.near((OrbitalStation) (Object) this)) {
            eclipse.setReturnValue(0.0);
        }
    }
}
