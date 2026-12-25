package com.wf.wfntm.mixin.ntmspace;

import com.hbm.items.armor.ArmorDNT;
import com.hbm.items.armor.ArmorFSB;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.ntmspace.breathing.Breathing;
import com.wf.mineassault.pack.PackArmorItem;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** NTM: Space knows NTM's suits by their classes, which the pack pieces that stand in for them do not have. */
@Mixin(value = Breathing.class, remap = false)
public abstract class SpaceBreathingMixin {
    /** A full DNT suit breathes anywhere. */
    @ModifyReturnValue(method = "checkSpecialBreathing", at = @At("RETURN"))
    private static boolean wfntm$dntBreathes(boolean breathes, @Local(argsOnly = true) Player player) {
        return breathes || ArmorFSB.worn(player, false) instanceof ArmorDNT;
    }

    /** Corrosive air wears a suit away; anything else it destroys at once. The third use of the class, a cast among them. */
    @ModifyExpressionValue(method = "checkForCorrosion",
            at = @At(value = "CONSTANT", args = "classValue=com/hbm/items/armor/ArmorFSB", ordinal = 2))
    private static boolean wfntm$packPiecesWear(boolean isSuit, @Local(ordinal = 1) ItemStack stack) {
        return isSuit || stack.getItem() instanceof PackArmorItem;
    }
}
