package com.wf.wfntm.mixin;

import com.hbm.entity.mob.EntityHunterChopper;
import com.wf.wflib.damage.api.BlastDamageSource;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The hunter chopper takes explosives only, and tells a player's rocket from a player's own hand by the blast's
 * projectile entity. WFLib rounds are not entities, so their blasts are named here as projectile-borne.
 */
@Mixin(EntityHunterChopper.class)
public class ChopperBlastMixin {

    @Inject(method = "isEntitySource", at = @At("HEAD"), cancellable = true)
    private static void wfntm$roundBlast(DamageSource source, CallbackInfoReturnable<Boolean> cir) {
        if (source instanceof BlastDamageSource) {
            cir.setReturnValue(false);
        }
    }
}
