package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.wf.wflib.explosion.api.BlastPayload;
import com.wf.wflib.explosion.api.EntityProcessorCross;
import com.wf.wfntm.gun.NtmBlastDamage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Blasts set off by a round hurt by its gun's damage factor; their reach stays. */
@Mixin(value = EntityProcessorCross.class, remap = false)
public abstract class BlastDamageMixin {
    @ModifyExpressionValue(method = "process", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/explosion/api/EntityProcessorCross;calculateDamage(DDDF)F"))
    private float wfntm$damage(float damage) {
        return damage * NtmBlastDamage.current();
    }

    /** What vehicles resolve for themselves. */
    @ModifyExpressionValue(method = "process", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/explosion/api/ExplosionAEF;payload()Lcom/wf/wflib/explosion/api/BlastPayload;"))
    private BlastPayload wfntm$payload(BlastPayload payload) {
        float factor = NtmBlastDamage.current();
        return factor == 1 || payload.blast() == null ? payload : payload.withBlast(payload.blast().tntKg() * factor);
    }
}
