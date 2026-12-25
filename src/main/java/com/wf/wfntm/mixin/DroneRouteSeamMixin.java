package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wflib.drone.api.DroneRoute;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A PDA drone's route is planned toward where its goal is seen; see {@link DroneSchedulerSeamMixin}. */
@Mixin(value = DroneRoute.class, remap = false)
public abstract class DroneRouteSeamMixin {
    @ModifyExpressionValue(method = "sampleNav", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/drone/nav/DroneNavigation;goal(Lcom/wf/wflib/drone/api/DroneState;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 wfntm$goal(Vec3 goal, @Local(argsOnly = true) ServerLevel level, @Local(argsOnly = true) Vec3 pos) {
        return goal == null ? null : NtmSeams.seen(level, pos, goal);
    }
}
