package com.wf.wfntm.mixin;

import com.hbm.entity.item.EntityDroneBase;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NTM's drones fly to the next waypoint over a cube planet's edges; the target itself stays a real place. */
@Mixin(value = EntityDroneBase.class, remap = false)
public abstract class DroneSeamMixin {
    @Shadow
    public double targetY;

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Ldev/golem/core/world/SubLevels;toWorld(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 wfntm$target(Vec3 target) {
        Entity self = (Entity) (Object) this;
        return NtmSeams.seen(self.level(), self.position(), target);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void wfntm$load(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (targetY != -1 && self.level() instanceof ServerLevel level) {
            NtmSeams.load(level, self.getX(), self.getZ(), self.getDeltaMovement().x, self.getDeltaMovement().z);
        }
    }

    /** A waypoint by an edge can have its hover point past it. */
    @ModifyVariable(method = "restingAt", at = @At("HEAD"), argsOnly = true)
    private static BlockPos wfntm$resting(BlockPos pos, @Local(argsOnly = true) ServerLevel level) {
        double[] at = NtmSeams.real(level, pos.getX() + 0.5, pos.getZ() + 0.5);
        return BlockPos.containing(at[0], pos.getY(), at[1]);
    }
}
