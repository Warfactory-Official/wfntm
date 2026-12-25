package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wflib.cam.api.Datalink;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** An operator's link to a drone holds over a cube planet's edges. */
@Mixin(value = Datalink.class, remap = false)
public abstract class DatalinkSeamMixin {
    @WrapOperation(method = "quality(Lnet/minecraft/server/level/ServerLevel;Lcom/wf/wflib/cam/api/CameraSpec;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)F",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/phys/Vec3;distanceTo(Lnet/minecraft/world/phys/Vec3;)D"))
    private static double wfntm$distance(Vec3 operator, Vec3 body, Operation<Double> original,
                                         @Local(argsOnly = true) ServerLevel level) {
        return original.call(operator, NtmSeams.seen(level, operator, body));
    }
}
