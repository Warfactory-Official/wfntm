package com.wf.wfntm.mixin;

import com.wf.combinedassault.render.gem.AircraftAssembly.Shop;
import com.wf.wfntm.plant.client.HoistWay;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** In the Aircraft Assembly Hall hoists lift their loads out of a crate; CombinedAssault's are there from nowhere, up at the rails. */
@Mixin(targets = "com.wf.combinedassault.render.gem.AircraftMotion", remap = false)
public abstract class AircraftHoistMixin {
    @Shadow
    @Final
    private Shop shop;

    @Inject(method = "carried", at = @At("RETURN"), cancellable = true)
    private void wfntm$outOfTheCrate(@Coerce Object part, float c, CallbackInfoReturnable<Vector3f> cir) {
        AircraftPartAccessor load = (AircraftPartAccessor) part;
        if (load.wfntm$hoisted() && HoistWay.ours(shop)) {
            cir.setReturnValue(HoistWay.carried(shop, cir.getReturnValue(), load.wfntm$grip(), c));
        }
    }

    @Inject(method = "hook", at = @At("RETURN"), cancellable = true)
    private void wfntm$downToTheCrate(int round, int bridge, float t, CallbackInfoReturnable<Vector3f> cir) {
        if (HoistWay.ours(shop)) {
            cir.setReturnValue(HoistWay.fetching(shop, cir.getReturnValue(), t));
        }
    }
}
