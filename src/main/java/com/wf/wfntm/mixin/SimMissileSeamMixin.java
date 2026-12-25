package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wflib.missile.api.MissileListenerData;
import com.wf.wflib.missile.api.SimMissile;
import com.wf.wflib.missile.api.SimMissileManager;
import com.wf.wflib.sim.api.SimTier;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** WFLib's off-world missile flight goes over a cube planet's edges. */
@Mixin(value = SimMissileManager.class, remap = false)
public abstract class SimMissileSeamMixin {
    @Inject(method = "resolve", at = @At("HEAD"))
    private void wfntm$cross(ServerLevel level, SimTier<SimMissile> tier, CallbackInfo ci) {
        for (SimMissile missile : tier.view()) {
            wfntm$chase(level, tier, missile);
            NtmSeams.Over over = NtmSeams.off(level, missile.pos);
            if (over == null) {
                continue;
            }
            missile.pos = over.place().apply(missile.pos);
            missile.target = over.place().apply(missile.target);
            if (missile.prevPos != null) {
                missile.prevPos = over.place().apply(missile.prevPos);
            }
            if (missile.attackApproachDir != null) {
                missile.attackApproachDir = over.turn().apply(missile.attackApproachDir);
            }
        }
    }

    /** An interceptor's step was flown straight at raw coordinates; over an edge, the same step the way it is seen. */
    @Unique
    private static void wfntm$chase(ServerLevel level, SimTier<SimMissile> tier, SimMissile missile) {
        if (missile.role != SimMissile.Role.INTERCEPTOR || missile.interceptTarget == null || missile.prevPos == null) {
            return;
        }
        SimMissile target = tier.find(m -> missile.interceptTarget.equals(m.id));
        Vec3 seen = target == null ? null : NtmSeams.seen(level, missile.prevPos, target.pos);
        if (seen == null || seen == target.pos) {
            return;
        }
        Vec3 to = seen.subtract(missile.prevPos);
        double step = Math.min(missile.pos.distanceTo(missile.prevPos), to.length());
        missile.pos = missile.prevPos.add(to.normalize().scale(step));
    }

    @WrapOperation(method = {"firstListenerSpawnPos", "nearAnyListener"}, at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/missile/api/MissileListenerData$ListenerView;center()Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 wfntm$listener(MissileListenerData.ListenerView listener, Operation<Vec3> original,
                                       @Local(argsOnly = true) ServerLevel level,
                                       @Local(argsOnly = true, ordinal = 0) Vec3 missile) {
        return NtmSeams.seen(level, missile, original.call(listener));
    }

    @WrapOperation(method = {"firstListenerSpawnPos", "nearAnyListener"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;position()Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 wfntm$player(ServerPlayer player, Operation<Vec3> original,
                                     @Local(argsOnly = true) ServerLevel level,
                                     @Local(argsOnly = true, ordinal = 0) Vec3 missile) {
        return NtmSeams.seen(level, missile, original.call(player));
    }

    /** Batteries over the edge wake up too. */
    @WrapOperation(method = "resolve", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/missile/api/MissileListenerData;noteThreat(Lnet/minecraft/world/phys/Vec3;J)V"))
    private void wfntm$threat(MissileListenerData listeners, Vec3 at, long now, Operation<Void> original,
                              @Local(argsOnly = true) ServerLevel level) {
        NtmSeams.threat(level, at, p -> original.call(listeners, p, now));
    }
}
