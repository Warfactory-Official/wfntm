package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.ntmspace.entity.mob.ai.EntityAIStepTowardsTarget;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** The large mobs walk to a target over a cube planet's edge. */
@Mixin(value = EntityAIStepTowardsTarget.class, remap = false)
public abstract class SpaceStepSeamMixin {
    @Shadow
    @Final
    protected PathfinderMob entity;

    @WrapOperation(method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getX()D"))
    private double wfntm$seenX(LivingEntity target, Operation<Double> own) {
        return NtmSeams.seen(entity, target).x;
    }

    @WrapOperation(method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getZ()D"))
    private double wfntm$seenZ(LivingEntity target, Operation<Double> own) {
        return NtmSeams.seen(entity, target).z;
    }
}
