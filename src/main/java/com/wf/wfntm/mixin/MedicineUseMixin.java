package com.wf.wfntm.mixin;

import com.hbm.items.special.ItemSimpleConsumable;
import com.wf.wfntm.medical.NtmMedical;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** WFMedical compat, see {@link NtmMedical}. */
@Mixin(ItemSimpleConsumable.class)
public class MedicineUseMixin {

    @Inject(method = "compatUse", at = @At("HEAD"))
    private void wfntm$used(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<?> cir) {
        NtmMedical.used(player, (Item) (Object) this);
    }
}
