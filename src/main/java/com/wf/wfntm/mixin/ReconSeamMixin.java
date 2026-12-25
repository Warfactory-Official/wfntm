package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wf.wflib.recon.api.Plot;
import com.wf.wflib.recon.api.Propagator;
import com.wf.wflib.recon.api.ReconNetwork;
import com.wf.wflib.recon.api.ReconTerrain;
import com.wf.wflib.recon.api.SensorSnapshot;
import com.wf.wflib.recon.api.TargetSnapshot;
import com.wf.wfntm.empyrean.NtmSeams;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Radars and other WFLib sensors, a CombinedAssault battery's own among them, detect over a cube planet's edges.
 * Each looks in its own unfolded frame; what it plots is filed at the real place.
 * shortcut: a contact gets a new track when it goes over an edge, until WFLib's tracker can be told of a move.
 */
@Mixin(value = ReconNetwork.class, remap = false)
public abstract class ReconSeamMixin {
    /** For the pass off-thread, which only does its planet's fixed geometry on it. */
    @Unique
    private volatile ServerLevel wfntm$level;

    @Inject(method = "tick", at = @At("HEAD"))
    private void wfntm$level(ServerLevel level, CallbackInfo ci) {
        wfntm$level = level;
    }

    @WrapOperation(method = "prepare", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/recon/api/ReconTargets;collect(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<TargetSnapshot> wfntm$collect(ServerLevel level, AABB volume, Operation<List<TargetSnapshot>> original) {
        List<TargetSnapshot> near = original.call(level, volume);
        double half = Math.max(volume.getXsize(), volume.getZsize()) / 2;
        List<Vec3> over = NtmSeams.over(level, volume.getCenter(), half);
        if (over.isEmpty()) {
            return near;
        }
        List<TargetSnapshot> all = new ArrayList<>(near);
        Set<Long> ids = new HashSet<>();
        near.forEach(t -> ids.add(t.sourceId()));
        for (Vec3 at : over) {
            for (TargetSnapshot t : original.call(level, new AABB(at.x - half, volume.minY, at.z - half,
                    at.x + half, volume.maxY, at.z + half))) {
                if (ids.add(t.sourceId())) {
                    all.add(t);
                }
            }
        }
        return all;
    }

    @WrapOperation(method = "run", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/recon/detect/DetectionPass;run(Lcom/wf/wflib/recon/api/SensorSnapshot;Ljava/util/List;Lcom/wf/wflib/recon/api/ReconTerrain;Lcom/wf/wflib/recon/api/Propagator;J)Ljava/util/List;"))
    private List<Plot> wfntm$look(SensorSnapshot sensor, List<TargetSnapshot> targets, ReconTerrain terrain,
                                  Propagator propagator, long now, Operation<List<Plot>> original) {
        ServerLevel level = wfntm$level;
        Vec3 eye = new Vec3(sensor.x(), sensor.eyeY(), sensor.z());
        if (NtmSeams.ground(level, eye.x, eye.z, sensor.spec().baseRange()) == null) {
            return original.call(sensor, targets, terrain, propagator, now);
        }
        List<TargetSnapshot> seen = new ArrayList<>(targets.size());
        for (TargetSnapshot t : targets) {
            Vec3 real = new Vec3(t.x(), t.y(), t.z());
            Vec3 at = NtmSeams.seen(level, eye, real);
            Vec3 v = NtmSeams.seenMotion(level, eye, real, new Vec3(t.vx(), t.vy(), t.vz()));
            seen.add(at == real ? t : new TargetSnapshot(t.sourceId(), t.kind(), at.x, at.y, at.z, v.x, v.y, v.z,
                    t.signature(), t.countermeasure(), t.emcon(), t.iffCode(), t.buried(), t.inWater()));
        }
        List<Plot> plots = new ArrayList<>();
        for (Plot p : original.call(sensor, seen, terrain, propagator, now)) {
            NtmSeams.Over home = NtmSeams.home(level, eye.x, eye.z, p.x(), p.z());
            if (home == null) {
                plots.add(p);
                continue;
            }
            Vec3 at = home.place().apply(new Vec3(p.x(), p.y(), p.z()));
            Vec3 bearing = home.turn().apply(new Vec3(p.bearingX(), 0, p.bearingZ()));
            plots.add(new Plot(p.band(), p.bandMask(), at.x, at.y, at.z, bearing.x, bearing.z, p.crossError(),
                    p.rangeError(), p.strength(), p.hint(), p.merged(), p.friendly(), p.hops(), p.gameTime()));
        }
        return plots;
    }
}
