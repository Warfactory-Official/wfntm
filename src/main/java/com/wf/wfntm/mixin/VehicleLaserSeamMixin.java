package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.combinedassault.weapon.AbstractVehicleWeapon;
import com.wf.combinedassault.weapon.VehicleLaser;
import com.wf.wfntm.empyrean.NtmSeams;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Laser beams, the Tauon's and Maxwell's among them, reach over a cube planet's edges. */
@Mixin(value = VehicleLaser.class, remap = false)
public abstract class VehicleLaserSeamMixin {
    @WrapOperation(method = {"shoot", "burn"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult wfntm$block(ServerLevel level, ClipContext beam, Operation<BlockHitResult> original) {
        return NtmSeams.clip(level, beam.getFrom(), beam.getTo(), (from, to) -> original.call(level,
                new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty())));
    }

    @WrapOperation(method = "shoot", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/projectile/ProjectileUtil;getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)Lnet/minecraft/world/phys/EntityHitResult;"))
    private EntityHitResult wfntm$entity(Level level, Entity source, Vec3 from, Vec3 to, AABB box,
                                         Predicate<Entity> test, float inflate, Operation<EntityHitResult> original) {
        EntityHitResult near = original.call(level, source, from, to, box, test, inflate);
        NtmSeams.Over over = near == null ? NtmSeams.over(level, from, to) : null;
        if (over == null) {
            return near;
        }
        Vec3 edge = from.lerp(to, over.t());
        Vec3 start = over.place().apply(edge);
        Vec3 end = over.place().apply(to);
        EntityHitResult far = original.call(level, source, start, end, new AABB(start, end).inflate(1.0), test, inflate);
        // the beam is drawn from the muzzle: its end stays in the muzzle's frame
        return far == null ? null : new EntityHitResult(far.getEntity(),
                edge.add(to.subtract(from).normalize().scale(far.getLocation().distanceTo(start))));
    }

    /** An unmanned air defence laser's aim point. */
    @WrapOperation(method = "burn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/AABB;getCenter()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 wfntm$target(AABB box, Operation<Vec3> original) {
        AbstractVehicle vehicle = ((AbstractVehicleWeapon<?>) (Object) this).getVehicle();
        return NtmSeams.seen(vehicle.level(), vehicle.position(), original.call(box));
    }
}
