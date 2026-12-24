package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wflib.missile.api.InterceptBattery;
import com.wf.wflib.missile.api.InterceptTarget;
import com.wf.wflib.missile.api.InterceptTargets;
import com.wf.wflib.recon.api.Track;
import com.wf.wflib.recon.api.TrackPicture;
import com.wf.wflib.recon.api.TrackResolver;
import com.wf.wfntm.empyrean.NtmSeams;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Interceptor batteries, CombinedAssault's missile and laser air defences among them, pick, lead and lay on targets
 * over a cube planet's edges. The battery reads its picture in its own unfolded frame.
 */
@Mixin(value = InterceptBattery.class, remap = false)
public abstract class InterceptBatterySeamMixin {
    @Shadow
    @Final
    private InterceptBattery.Mount mount;

    @ModifyExpressionValue(method = {"acquire", "acquireEarly", "earlyEngaged"}, at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/recon/api/ReconNetwork;picture()Lcom/wf/wflib/recon/api/TrackPicture;"))
    private TrackPicture wfntm$picture(TrackPicture picture, @Local(argsOnly = true) ServerLevel level) {
        Vec3 from = mount.muzzle();
        List<Track> seen = new ArrayList<>(picture.tracks().size());
        boolean over = false;
        for (Track t : picture.tracks()) {
            Vec3 real = new Vec3(t.x(), t.y(), t.z());
            Vec3 at = NtmSeams.seen(level, from, real);
            over |= at != real;
            seen.add(at == real ? t : wfntm$moved(t, at,
                    NtmSeams.seenMotion(level, from, real, new Vec3(t.vx(), t.vy(), t.vz()))));
        }
        return over ? new TrackPicture(seen, picture.alerts(), picture.gameTime()) : picture;
    }

    @Unique
    private static Track wfntm$moved(Track t, Vec3 at, Vec3 v) {
        return new Track(t.id(), at.x, at.y, at.z, v.x, v.y, v.z, t.errorRadius(), t.quality(), t.guess(),
                t.confidence(), t.countEstimate(), t.iff(), t.bandMask(), t.hops(), t.lastSeenTick());
    }

    /** Back where it really is, as it is now: it may have come over the edge since it was last seen. */
    @Unique
    private Track wfntm$home(ServerLevel level, Track t) {
        Vec3 from = mount.muzzle();
        long now = level.getGameTime();
        NtmSeams.Over home = NtmSeams.home(level, from.x, from.z, t.predictedX(now), t.predictedZ(now));
        return home == null ? t : wfntm$moved(t, home.place().apply(new Vec3(t.x(), t.y(), t.z())),
                home.turn().apply(new Vec3(t.vx(), t.vy(), t.vz())));
    }

    @WrapOperation(method = "acquire", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/recon/api/TrackResolver;resolve(Lnet/minecraft/server/level/ServerLevel;Ljava/lang/Class;Lcom/wf/wflib/recon/api/Track;DLjava/util/function/Predicate;)Lnet/minecraft/world/entity/Entity;"))
    private Entity wfntm$resolve(ServerLevel level, Class<Entity> type, Track track, double error,
                                 Predicate<Entity> test, Operation<Entity> original) {
        return original.call(level, type, wfntm$home(level, track), error, test);
    }

    @ModifyVariable(method = "resolveEarlyTarget", at = @At("HEAD"), argsOnly = true)
    private Track wfntm$resolveEarly(Track track, @Local(argsOnly = true) ServerLevel level) {
        return wfntm$home(level, track);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;position()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 wfntm$position(Entity e, Operation<Vec3> original) {
        return NtmSeams.seen(e.level(), mount.muzzle(), original.call(e));
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getDeltaMovement()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 wfntm$motion(Entity e, Operation<Vec3> original) {
        return NtmSeams.seenMotion(e.level(), mount.muzzle(), e.position(), original.call(e));
    }

    /** The gunner's lock. */
    @ModifyExpressionValue(method = "lockCandidate", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private static List<Entity> wfntm$beyond(List<Entity> near, @Local(argsOnly = true) Level level,
                                             @Local(argsOnly = true, ordinal = 0) Vec3 eye,
                                             @Local(argsOnly = true, ordinal = 0) double range,
                                             @Local(argsOnly = true) Predicate<Entity> filter) {
        if (!(level instanceof ServerLevel server)) {
            return near;
        }
        List<Entity> all = new ArrayList<>(near);
        all.addAll(NtmSeams.beyond(server, eye, range, e -> {
            InterceptTarget t = InterceptTargets.of(e);
            return t != null && t.interceptEngageable() && filter.test(e);
        }));
        return all;
    }

    @WrapOperation(method = "lockCandidate", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/AABB;getCenter()Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 wfntm$centre(AABB box, Operation<Vec3> original, @Local(argsOnly = true) Level level,
                                     @Local(argsOnly = true, ordinal = 0) Vec3 eye) {
        return NtmSeams.seen(level, eye, original.call(box));
    }
}
