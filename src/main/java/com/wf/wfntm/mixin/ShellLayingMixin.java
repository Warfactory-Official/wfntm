package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wf.combinedassault.indirect.FireArc;
import com.wf.combinedassault.indirect.IndirectFire;
import com.wf.combinedassault.indirect.RoundSpec;
import com.wf.combinedassault.weapon.ordnance.Munitions;
import com.wf.combinedassault.weapon.part.WeaponUnit;
import com.wf.wfntm.ammo.NtmShells;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Firing solutions of a 16" shell are for the charge it leaves on ({@link NtmShells#laid}). */
@Mixin(value = IndirectFire.class, remap = false)
public abstract class ShellLayingMixin {
    @ModifyReturnValue(method = "specOf", at = @At("RETURN"))
    private static RoundSpec wfntm$laid(RoundSpec stock, WeaponUnit unit) {
        return stock == null ? null
                : NtmShells.laid(unit.getVehicle().level(), stock, unit.currentWeapon().solutionRound(), NtmShells.lobbed(unit));
    }

    /** A new solution goes by the arc asked for, not by where the barrel is. */
    @WrapOperation(method = "solveTo", at = @At(value = "INVOKE",
            target = "Lcom/wf/combinedassault/indirect/IndirectFire;specOf(Lcom/wf/combinedassault/weapon/part/WeaponUnit;)Lcom/wf/combinedassault/indirect/RoundSpec;"))
    private static RoundSpec wfntm$solve(WeaponUnit unit, Operation<RoundSpec> original) {
        RoundSpec spec = original.call(unit);
        return spec == null ? null : NtmShells.laid(unit.getVehicle().level(), Munitions.spec(unit.currentWeapon().solutionRound()),
                unit.currentWeapon().solutionRound(), unit.indirectFire().arc() == FireArc.HIGH);
    }
}
