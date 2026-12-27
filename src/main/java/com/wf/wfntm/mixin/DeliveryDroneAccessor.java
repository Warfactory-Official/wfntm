package com.wf.wfntm.mixin;

import com.hbm.entity.item.EntityDeliveryDrone;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = EntityDeliveryDrone.class, remap = false)
public interface DeliveryDroneAccessor {
    @Accessor("slots")
    NonNullList<ItemStack> wfntm$slots();

    @Accessor("chunkLoading")
    boolean wfntm$chunkLoading();
}
