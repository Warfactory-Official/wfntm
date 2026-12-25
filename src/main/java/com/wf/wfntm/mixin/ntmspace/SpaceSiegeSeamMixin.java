package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.ntmspace.entity.mob.siege.EntitySiegeCraft;
import com.ntmspace.entity.mob.siege.EntitySiegeUFO;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** An invasion's UFOs fire over a cube planet's edges. */
@Mixin(value = {EntitySiegeUFO.class, EntitySiegeCraft.class}, remap = false)
public abstract class SpaceSiegeSeamMixin {
    @WrapOperation(method = "customServerAiStep",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getX()D"))
    private double wfntm$seenX(Entity target, Operation<Double> own) {
        return NtmSeams.seen((Entity) (Object) this, target).x;
    }

    @WrapOperation(method = "customServerAiStep",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getZ()D"))
    private double wfntm$seenZ(Entity target, Operation<Double> own) {
        return NtmSeams.seen((Entity) (Object) this, target).z;
    }
}
