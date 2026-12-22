package com.wf.wfntm.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A remote pilot's jump key, the drone's climb. */
@Mixin(LivingEntity.class)
public interface LivingJumpAccessor {
    @Accessor("jumping")
    boolean wfntm$jumping();
}
