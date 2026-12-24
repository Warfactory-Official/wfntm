package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wflib.laser.api.LaserDamage;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** A laser over a cube planet's edge burns the side facing it, and is drawn on both faces. */
@Mixin(value = LaserDamage.class, remap = false)
public abstract class LaserDamageSeamMixin {
    @ModifyVariable(method = "burn", at = @At("HEAD"), argsOnly = true)
    private static Vec3 wfntm$from(Vec3 from, @Local(argsOnly = true) ServerLevel level,
                                   @Local(argsOnly = true, ordinal = 0) Entity target) {
        return NtmSeams.seen(level, target.getBoundingBox().getCenter(), from);
    }

    @WrapOperation(method = "burn", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/laser/api/LaserDamage;draw(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V"))
    private static void wfntm$draw(ServerLevel level, Vec3 from, Vec3 to, Operation<Void> original) {
        original.call(level, from, to);
        NtmSeams.Over home = NtmSeams.home(level, to.x, to.z, from.x, from.z);
        if (home != null) {
            original.call(level, home.place().apply(from), home.place().apply(to));
        }
    }
}
