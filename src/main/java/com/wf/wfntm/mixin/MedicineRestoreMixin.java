package com.wf.wfntm.mixin;

import com.wf.wfntm.medical.NtmMedical;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** WFMedical compat, see {@link NtmMedical}. */
@Mixin(targets = "com.hbm.handler.ConsumableTreatment$RestoreHealth")
public class MedicineRestoreMixin {

    @Redirect(method = "apply", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;setHealth(F)V"))
    private void wfntm$restore(LivingEntity target, float amount) {
        NtmMedical.restore(target, amount);
    }
}
