package com.wf.wfntm.mixin;

import com.hbm.entity.mob.EntityUFO;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** NTM's UFO sees and chases over a cube planet's edges. */
@Mixin(value = EntityUFO.class, remap = false)
public abstract class UfoSeamMixin {
    @WrapOperation(method = {"setCourse", "tickBeam", "laserAttack", "rocketAttack"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getX()D"))
    private double wfntm$seenX(Entity target, Operation<Double> own) {
        return NtmSeams.seen((Entity) (Object) this, target).x;
    }

    @WrapOperation(method = {"setCourse", "tickBeam", "laserAttack", "rocketAttack"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getZ()D"))
    private double wfntm$seenZ(Entity target, Operation<Double> own) {
        return NtmSeams.seen((Entity) (Object) this, target).z;
    }

    @WrapOperation(method = "scanForTargets", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<Entity> wfntm$scan(Level level, Entity self, AABB box, Operation<List<Entity>> scan) {
        return NtmSeams.withBeyond((ServerLevel) level, self.position(), box, scan.call(level, self, box), entity -> true);
    }
}
