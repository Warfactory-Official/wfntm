package com.wf.wfntm.mixin;

import com.hbm.items.weapon.ItemAmmoContainer;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.wf.wfntm.gun.NtmGuns;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** NTM's ammo container hands out rounds for the guns carried: ours count as the NTM guns they replace. */
@Mixin(ItemAmmoContainer.class)
public class AmmoContainerMixin {

    @ModifyExpressionValue(method = "compatUse",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;getItem()Lnet/minecraft/world/item/Item;", ordinal = 0))
    private Item wfntm$ntmGun(Item item) {
        return NtmGuns.original(item);
    }
}
