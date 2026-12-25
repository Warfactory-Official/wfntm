package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.ntmspace.entity.mob.EntityBFAngel;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** The angel sees and strikes over a cube planet's edges. */
@Mixin(value = EntityBFAngel.class, remap = false)
public abstract class SpaceAngelSeamMixin {
    @WrapOperation(method = {"customServerAiStep", "setCourse", "tickWeapons", "tickStrikes"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getX()D"))
    private double wfntm$seenX(LivingEntity target, Operation<Double> own) {
        return NtmSeams.seen((Entity) (Object) this, target).x;
    }

    @WrapOperation(method = {"customServerAiStep", "setCourse", "tickWeapons", "tickStrikes"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getZ()D"))
    private double wfntm$seenZ(LivingEntity target, Operation<Double> own) {
        return NtmSeams.seen((Entity) (Object) this, target).z;
    }

    @WrapOperation(method = "rocketAttack",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getX()D"))
    private double wfntm$seenRocketX(Entity target, Operation<Double> own) {
        return NtmSeams.seen((Entity) (Object) this, target).x;
    }

    @WrapOperation(method = "rocketAttack",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getZ()D"))
    private double wfntm$seenRocketZ(Entity target, Operation<Double> own) {
        return NtmSeams.seen((Entity) (Object) this, target).z;
    }

    @WrapOperation(method = "scan", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<Entity> wfntm$scan(Level level, Entity self, AABB box, Operation<List<Entity>> scan) {
        return NtmSeams.withBeyond((ServerLevel) level, self.position(), box, scan.call(level, self, box), entity -> true);
    }
}
