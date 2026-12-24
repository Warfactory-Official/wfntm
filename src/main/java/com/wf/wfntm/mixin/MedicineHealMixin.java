package com.wf.wfntm.mixin;

import com.wf.wfntm.medical.NtmMedical;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** WFMedical compat, see {@link NtmMedical}. */
@Mixin(targets = "com.hbm.handler.ConsumableTreatment$Heal")
public class MedicineHealMixin {

    @Redirect(method = "apply", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;heal(F)V"))
    private void wfntm$heal(LivingEntity target, float amount) {
        NtmMedical.heal(target, amount);
    }
}
