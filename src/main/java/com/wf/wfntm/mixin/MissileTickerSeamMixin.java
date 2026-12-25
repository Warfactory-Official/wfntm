package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wflib.missile.api.MissileChunkLoader;
import com.wf.wflib.missile.api.MissileEntity;
import com.wf.wflib.missile.api.MissileListenerData;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A WFLib missile preloads the real chunks of an aim point over a cube planet's edge. */
@Mixin(targets = "com.wf.wflib.missile.api.MissileTicker", remap = false)
public abstract class MissileTickerSeamMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/missile/api/MissileChunkLoader;setTargetPreload(Lnet/minecraft/world/phys/Vec3;I)V"))
    private static void wfntm$preload(MissileChunkLoader loader, Vec3 aim, int radius, Operation<Void> original,
                                      @Local(argsOnly = true) MissileEntity missile) {
        if (aim != null) {
            double[] at = NtmSeams.walked(missile.level(), missile.getX(), missile.getZ(), aim.x, aim.z);
            aim = new Vec3(at[0], aim.y, at[1]);
        }
        original.call(loader, aim, radius);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/missile/api/MissileListenerData;noteThreat(Lnet/minecraft/world/phys/Vec3;J)V"))
    private static void wfntm$threat(MissileListenerData listeners, Vec3 at, long now, Operation<Void> original,
                                     @Local(argsOnly = true) MissileEntity missile) {
        NtmSeams.threat((ServerLevel) missile.level(), at, p -> original.call(listeners, p, now));
    }
}
