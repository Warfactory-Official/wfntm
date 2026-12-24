package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wflib.missile.api.MissileConfig;
import com.wf.wflib.missile.api.MissileEntity;
import com.wf.wflib.missile.api.MissileInterceptor;
import com.wf.wfntm.empyrean.NtmSeams;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** WFLib interceptors, NTM's anti-ballistic missile among them, home over a cube planet's edges. */
@Mixin(value = MissileInterceptor.class, remap = false)
public abstract class InterceptorSeamMixin {
    @Shadow
    @Final
    private MissileEntity missile;

    @ModifyExpressionValue(method = "resolveTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private List<MissileEntity> wfntm$missiles(List<MissileEntity> near, @Local(argsOnly = true) ServerLevel level) {
        List<MissileEntity> all = new ArrayList<>(near);
        for (Entity e : NtmSeams.beyond(level, missile.position(), MissileConfig.interceptorAcquireRange(),
                e -> e instanceof MissileEntity m && m.isAlive())) {
            all.add((MissileEntity) e);
        }
        return all;
    }

    @ModifyExpressionValue(method = "resolveTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private List<Entity> wfntm$others(List<Entity> near, @Local(argsOnly = true) ServerLevel level) {
        List<Entity> all = new ArrayList<>(near);
        all.addAll(NtmSeams.beyond(level, missile.position(), MissileConfig.interceptorAcquireRange(),
                e -> e.isAlive() && !(e instanceof MissileEntity)));
        return all;
    }

    @WrapOperation(method = "resolveTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;position()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 wfntm$position(Entity e, Operation<Vec3> original) {
        return NtmSeams.seen(e.level(), missile.position(), original.call(e));
    }

    @WrapOperation(method = {"leadPoint", "tryIntercept"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/AABB;getCenter()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 wfntm$centre(AABB box, Operation<Vec3> original) {
        return NtmSeams.seen(missile.level(), missile.position(), original.call(box));
    }

    @WrapOperation(method = {"leadPoint", "tryIntercept"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getDeltaMovement()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 wfntm$motion(Entity e, Operation<Vec3> original) {
        return NtmSeams.seenMotion(e.level(), missile.position(), e.position(), original.call(e));
    }
}
