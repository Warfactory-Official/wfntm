package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.ntmspace.entity.mob.EntityWarBehemoth;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The behemoth turns to a target over a cube planet's edge. */
@Mixin(value = EntityWarBehemoth.class, remap = false)
public abstract class SpaceBehemothSeamMixin {
    @WrapOperation(method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getX()D"))
    private double wfntm$seenX(LivingEntity target, Operation<Double> own) {
        return NtmSeams.seen((Entity) (Object) this, target).x;
    }

    @WrapOperation(method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getZ()D"))
    private double wfntm$seenZ(LivingEntity target, Operation<Double> own) {
        return NtmSeams.seen((Entity) (Object) this, target).z;
    }
}
