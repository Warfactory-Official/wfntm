package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.wf.combinedassault.weapon.part.WeaponUnit;
import com.wf.wfntm.WfNtm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** CA stops turning a mount that is to point within 5 degrees of straight up; Greg's near targets need just that. */
@Mixin(value = WeaponUnit.class, remap = false)
public abstract class ShellTraverseMixin {
    @ModifyExpressionValue(method = "aimRot", at = @At(value = "CONSTANT", args = "floatValue=85.0"))
    private float wfntm$steep(float limit) {
        WeaponUnit self = (WeaponUnit) (Object) this;
        return self.indirectFire().isIndirect() && self.getVehicle().getDisplayId() != null
                && self.getVehicle().getDisplayId().getNamespace().equals(WfNtm.MOD_ID) ? 89.9f : limit;
    }
}
