package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wflib.drone.api.ControllableDrone;
import com.wf.wflib.drone.api.DroneAiScheduler;
import com.wf.wflib.drone.api.DroneCarrier;
import com.wf.wflib.drone.api.DronePath;
import com.wf.wflib.drone.api.DronePlan;
import com.wf.wflib.drone.api.DroneSnapshot;
import com.wf.wflib.drone.api.SquadAnchor;
import com.wf.wflib.drone.api.SquadView;
import com.wf.wfntm.empyrean.NtmSeams;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * PDA drones, NTM's among them, fly their orders over a cube planet's edges. A drone keeps the real places it was
 * given; each plan is made in its own unfolded frame, and one made before it went over an edge is dropped after.
 * shortcut: not WFLib's drones while simulated off-world, until something of NTM's is.
 */
@Mixin(value = DroneAiScheduler.class, remap = false)
public abstract class DroneSchedulerSeamMixin {
    @Unique
    private final Map<UUID, Vec3> wfntm$last = new HashMap<>();
    @Unique
    private final Map<UUID, Long> wfntm$crossed = new HashMap<>();

    @Inject(method = "run", at = @At("HEAD"))
    private void wfntm$crossings(ServerLevel level, List<DroneCarrier> carriers, CallbackInfo ci) {
        Map<UUID, Vec3> now = new HashMap<>();
        for (DroneCarrier carrier : carriers) {
            if (carrier instanceof ControllableDrone drone) {
                Vec3 at = drone.asEntity().position();
                Vec3 was = wfntm$last.get(carrier.droneId());
                now.put(carrier.droneId(), at);
                if (was != null && NtmSeams.carried(level, was.x, was.z, at.x, at.z, 0, 0) != null) {
                    wfntm$crossed.put(carrier.droneId(), level.getGameTime());
                    carrier.adoptPath(null);
                }
            }
        }
        wfntm$last.clear();
        wfntm$last.putAll(now);
        wfntm$crossed.keySet().retainAll(now.keySet());
    }

    @Unique
    private boolean wfntm$stale(UUID drone, long madeAt) {
        Long crossed = wfntm$crossed.get(drone);
        return crossed != null && madeAt < crossed;
    }

    @ModifyExpressionValue(method = "applyPlans", at = @At(value = "INVOKE",
            target = "Ljava/util/Map;remove(Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object wfntm$plan(Object plan) {
        return plan instanceof DronePlan p && wfntm$stale(p.droneId(), p.sourceGameTime()) ? null : plan;
    }

    @WrapOperation(method = "collectRoutes", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/drone/api/DroneCarrier;adoptPath(Lcom/wf/wflib/drone/api/DronePath;)V"))
    private void wfntm$path(DroneCarrier carrier, DronePath path, Operation<Void> original) {
        if (!wfntm$stale(carrier.droneId(), path.createdAt())) {
            original.call(carrier, path);
        }
    }

    @WrapOperation(method = "buildSquads", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/drone/api/DroneCarrier;snapshot(Lnet/minecraft/server/level/ServerLevel;J)Lcom/wf/wflib/drone/api/DroneSnapshot;"))
    private DroneSnapshot wfntm$unfold(DroneCarrier carrier, ServerLevel level, long now,
                                       Operation<DroneSnapshot> original) {
        DroneSnapshot s = original.call(carrier, level, now);
        if (s.simulated()) {
            return s;
        }
        if (s.state().airborne()) {
            NtmSeams.load(level, s.pos().x, s.pos().z, s.velocity().x, s.velocity().z);
        }
        Vec3 destination = s.destination() == null ? null : NtmSeams.seen(level, s.pos(), s.destination());
        Vec3 leg = s.leg() == null ? null : NtmSeams.seen(level, s.pos(), s.leg());
        Vec3 exfil = NtmSeams.seen(level, s.pos(), s.exfil());
        if (destination == s.destination() && leg == s.leg() && exfil == s.exfil()) {
            return s;
        }
        return new DroneSnapshot(s.id(), false, s.pos(), s.velocity(), s.yaw(), s.attitude(), s.airframe(), s.nav(),
                s.state(), s.stateTicks(), destination, leg, s.program(), exfil, s.hasCargo(), s.hasPayload(),
                s.mines(), s.collecting(), s.zoneClear(), s.contacts(), s.charge(), s.capacity(), s.power(),
                s.cruiseSpeed(), s.cruiseAltitude(), s.climbRate(), s.releaseSpeed(), s.groundY(),
                s.destinationGroundY(), s.squadId(), s.leader(), s.squadSize(), s.assignment(), s.rotors(),
                s.gameTime(), s.seed());
    }

    /** A drone on another face than its squad's leader flies there on its own. */
    @WrapOperation(method = "buildSquads", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/drone/api/DroneCarrier;squadId()J"))
    private long wfntm$squad(DroneCarrier carrier, Operation<Long> original,
                             @Local(argsOnly = true) ServerLevel level,
                             @Local(argsOnly = true) List<DroneCarrier> carriers) {
        long squad = original.call(carrier);
        if (squad != 0 && !carrier.leader() && carrier instanceof ControllableDrone drone) {
            Vec3 at = drone.asEntity().position();
            for (DroneCarrier c : carriers) {
                if (c.squadId() == squad && c.leader() && c instanceof ControllableDrone leader
                        && NtmSeams.seen(level, leader.asEntity().position(), at) != at) {
                    return 0;
                }
            }
        }
        return squad;
    }

    /** The formation's frame of before its leader went over an edge is no use on the next face. */
    @WrapOperation(method = "buildSquads", at = @At(value = "NEW",
            target = "(JLnet/minecraft/resources/ResourceLocation;DLnet/minecraft/resources/ResourceLocation;Lcom/wf/wflib/drone/api/SquadAnchor;Lcom/wf/wflib/drone/api/DroneSnapshot;Ljava/util/List;)Lcom/wf/wflib/drone/api/SquadView;"))
    private SquadView wfntm$anchor(long squad, ResourceLocation formation, double spacing, ResourceLocation model,
                                   SquadAnchor anchor, DroneSnapshot leader, List<DroneSnapshot> members,
                                   Operation<SquadView> original, @Local(argsOnly = true) ServerLevel level) {
        boolean kept = anchor != null && NtmSeams.seen(level, leader.pos(), anchor.pos()) == anchor.pos();
        return original.call(squad, formation, spacing, model, kept ? anchor : null, leader, members);
    }
}
