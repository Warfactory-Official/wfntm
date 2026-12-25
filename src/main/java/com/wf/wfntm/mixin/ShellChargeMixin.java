package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wf.combinedassault.indirect.RoundSpec;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.combinedassault.weapon.AbstractVehicleWeapon;
import com.wf.combinedassault.weapon.ordnance.Munitions;
import com.wf.combinedassault.weapon.part.WeaponUnit;
import com.wf.combinedassault.weapon.pojo.AimContext;
import com.wf.wfntm.ammo.NtmShells;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** A lobbed 16" shell leaves, and is led, on its reduced charge ({@link NtmShells#laid}). */
@Mixin(value = AbstractVehicleWeapon.class, remap = false)
public abstract class ShellChargeMixin {
    @Shadow
    @Final
    protected WeaponUnit weaponUnit;

    @Shadow
    public abstract ItemStack solutionRound();

    @ModifyReturnValue(method = "leadSpec", at = @At("RETURN"))
    private RoundSpec wfntm$lead(RoundSpec stock) {
        return stock == null ? null : NtmShells.laid(weaponUnit.getVehicle().level(), stock, solutionRound(), NtmShells.lobbed(weaponUnit));
    }

    @WrapOperation(method = "shootLoaded", at = @At(value = "INVOKE",
            target = "Lcom/wf/combinedassault/weapon/ordnance/Munitions;fire(Lcom/wf/combinedassault/vehicle/entity/AbstractVehicle;Lcom/wf/combinedassault/weapon/part/WeaponUnit;Lcom/wf/combinedassault/weapon/pojo/AimContext;Lnet/minecraft/world/item/ItemStack;FLnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;FF)Z"))
    private boolean wfntm$charge(AbstractVehicle vehicle, WeaponUnit unit, AimContext aim, ItemStack round,
                                 float inaccuracy, Entity locked, Entity operator, float lead, float velocity,
                                 Operation<Boolean> original) {
        RoundSpec stock = Munitions.spec(round);
        double charge = stock == null ? 1
                : NtmShells.laid(vehicle.level(), stock, round, NtmShells.lobbed(unit)).muzzleSpeed() / stock.muzzleSpeed();
        return original.call(vehicle, unit, aim, round, inaccuracy, locked, operator, lead, (float) (velocity * charge));
    }
}
