package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.ntmspace.entity.mob.ai.EntityAIBehemothGun;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** The behemoth's guns reach over a cube planet's edges. */
@Mixin(value = EntityAIBehemothGun.class, remap = false)
public abstract class SpaceBehemothGunSeamMixin {
    @Shadow
    @Final
    protected PathfinderMob owner;

    @WrapOperation(method = {"canUse", "fireGatlingBarrage", "fireArtilleryShell"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getX()D"))
    private double wfntm$seenX(LivingEntity target, Operation<Double> own) {
        return NtmSeams.seen(owner, target).x;
    }

    @WrapOperation(method = {"canUse", "fireGatlingBarrage", "fireArtilleryShell"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getZ()D"))
    private double wfntm$seenZ(LivingEntity target, Operation<Double> own) {
        return NtmSeams.seen(owner, target).z;
    }
}
