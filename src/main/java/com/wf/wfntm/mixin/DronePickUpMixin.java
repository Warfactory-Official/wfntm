package com.wf.wfntm.mixin;

import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.combinedassault.vehicle.part.AccessActions;
import com.wf.wfntm.drone.NtmDroneVehicle;
import com.wf.wfntm.drone.NtmDrones;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** An NTM drone picked up is NTM's drone item again: docks take no other. */
@Mixin(value = AccessActions.class, remap = false)
public abstract class DronePickUpMixin {
    @Inject(method = "stow", at = @At("HEAD"), cancellable = true)
    private static void wfntm$item(Player player, AbstractVehicle vehicle, CallbackInfo ci) {
        if (vehicle instanceof NtmDroneVehicle drone) {
            ItemStack stack = NtmDrones.item(drone);
            drone.discard();
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
            }
            ci.cancel();
        }
    }
}
