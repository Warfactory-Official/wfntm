package com.wf.wfntm.mixin;

import com.hbm.entity.mob.EntityUFOBase;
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

/** NTM's flying machines (the FBI's drones, NTM: Space's siege UFOs) see and chase over a cube planet's edges. */
@Mixin(value = EntityUFOBase.class, remap = false)
public abstract class SmallUfoSeamMixin {
    @WrapOperation(method = "setCourseForTarget",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getX()D"))
    private double wfntm$seenX(Entity target, Operation<Double> own) {
        return NtmSeams.seen((Entity) (Object) this, target).x;
    }

    @WrapOperation(method = "setCourseForTarget",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getZ()D"))
    private double wfntm$seenZ(Entity target, Operation<Double> own) {
        return NtmSeams.seen((Entity) (Object) this, target).z;
    }

    @WrapOperation(method = "scanForTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private <T extends Entity> List<T> wfntm$scan(Level level, Class<T> type, AABB box, Operation<List<T>> scan) {
        return NtmSeams.withBeyond((ServerLevel) level, ((Entity) (Object) this).position(), box, scan.call(level, type, box), type::isInstance);
    }
}
