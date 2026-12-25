package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.combinedassault.indirect.BallisticSolver;
import com.wf.combinedassault.indirect.FireArc;
import com.wf.combinedassault.indirect.FireSolution;
import com.wf.combinedassault.indirect.GunLaying;
import com.wf.combinedassault.indirect.RoundSpec;
import com.wf.combinedassault.indirect.client.IndirectFireInput;
import com.wf.combinedassault.weapon.ordnance.Munitions;
import com.wf.combinedassault.weapon.part.WeaponUnit;
import com.wf.wfntm.ammo.NtmShells;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A gunner changing a 16" shell's arc changes its charge with it ({@link NtmShells#laid}). */
@Mixin(value = IndirectFireInput.class, remap = false)
public abstract class ShellArcToggleMixin {
    @WrapOperation(method = "onKey", at = @At(value = "INVOKE",
            target = "Lcom/wf/combinedassault/indirect/GunLaying;toggleArc(Lcom/wf/combinedassault/indirect/RoundSpec;Lnet/minecraft/world/phys/Vec3;)Z"))
    private static boolean wfntm$charge(GunLaying laying, RoundSpec had, Vec3 muzzle, Operation<Boolean> original,
                                        @Local WeaponUnit unit) {
        FireArc wanted = laying.arc().other();
        ItemStack round = unit.currentWeapon().solutionRound();
        RoundSpec spec = NtmShells.laid(unit.getVehicle().level(), Munitions.spec(round), round, wanted == FireArc.HIGH);
        if (laying.target() != null || spec.equals(had)) {
            return original.call(laying, spec, muzzle);
        }
        // hand-laid: the same ground on the other charge
        FireSolution s = BallisticSolver.solve(spec, BallisticSolver.groundRange(had, laying.elevation()), 0, wanted);
        if (s == null) {
            return false;
        }
        laying.setArc(wanted);
        laying.setElevation(s.elevationDegrees());
        return true;
    }
}
