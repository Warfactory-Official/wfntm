package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.wf.wflib.round.api.ImpactContext;
import com.wf.wflib.round.api.ImpactEffects;
import com.wf.wfntm.gun.NtmBlastDamage;
import org.spongepowered.asm.mixin.Mixin;

/** {@link RoundDamageMixin} for the effects of a round that hits a block (explosive bullets). */
@Mixin(value = ImpactEffects.class, remap = false)
public abstract class ImpactDamageMixin {
    @WrapMethod(method = "fire")
    private static void wfntm$fire(ImpactContext ctx, Operation<Void> original) {
        NtmBlastDamage.during(ctx.key(), () -> original.call(ctx));
    }
}
