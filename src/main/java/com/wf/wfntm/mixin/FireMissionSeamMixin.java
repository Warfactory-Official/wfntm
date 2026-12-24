package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wf.combinedassault.indirect.IndirectFire;
import com.wf.combinedassault.indirect.client.FireMissions;
import com.wf.combinedassault.weapon.part.WeaponUnit;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Fire missions ordered on the map are laid the short way round a cube planet. */
@Mixin(value = FireMissions.class, remap = false)
public abstract class FireMissionSeamMixin {
    @WrapOperation(method = "order", at = @At(value = "INVOKE",
            target = "Lcom/wf/combinedassault/indirect/IndirectFire;solveTo(Lcom/wf/combinedassault/weapon/part/WeaponUnit;Lnet/minecraft/world/phys/Vec3;)Z"))
    private static boolean wfntm$solve(WeaponUnit unit, Vec3 target, Operation<Boolean> original) {
        return original.call(unit, NtmSeams.seen(unit.getVehicle().level(), IndirectFire.muzzleOf(unit), target));
    }
}
