package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.ntmspace.orbit.StationDock;
import com.ntmspace.tileentity.station.TileEntityOrbitalStation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A port lets a passenger in after the pilot; the rocket itself knows when it is full. */
@Mixin(value = TileEntityOrbitalStation.class, remap = false)
public abstract class SpacePortMixin {
    @WrapOperation(method = "enterCapsule", at = @At(value = "INVOKE", target = "Lcom/ntmspace/orbit/StationDock;hasRider()Z"))
    private boolean wfntm$seatFree(StationDock craft, Operation<Boolean> hasRider) {
        return false;
    }
}
