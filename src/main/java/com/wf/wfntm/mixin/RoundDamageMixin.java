package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.wf.wflib.round.api.KineticPreset;
import com.wf.wflib.damage.api.event.ProjectileStrikeEvent;
import com.wf.wflib.round.api.RocketEntity;
import com.wf.wflib.round.api.RoundEnd;
import com.wf.wflib.round.api.Rounds;
import com.wf.wfntm.gun.NtmBlastDamage;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Coerce;

/** A round lands with its gun's damage factor ({@link NtmBlastDamage}); a rocket's direct hit has no other. */
@Mixin(value = Rounds.class, remap = false)
public abstract class RoundDamageMixin {
    @WrapMethod(method = "detonate")
    private static void wfntm$detonate(ServerLevel level, @Coerce Object batch, int i, Vec3 at, Entity shooter,
                                       RoundEnd reason, Operation<Void> original) {
        NtmBlastDamage.during(((RoundBatchAccessor) batch).wfntm$key()[i],
                () -> original.call(level, batch, i, at, shooter, reason));
    }

    @WrapMethod(method = "strike")
    private static ProjectileStrikeEvent wfntm$strike(ServerLevel level, KineticPreset preset, Entity projectile, Object key,
                                                      @Coerce Object hit, Vec3 from, Vec3 segmentEnd, Vec3 velocity,
                                                      Entity shooter, UUID faction, float damageScale, boolean canRicochet,
                                                      boolean tumbling, Operation<ProjectileStrikeEvent> original) {
        float scale = projectile instanceof RocketEntity ? damageScale * NtmBlastDamage.of(projectile) : damageScale;
        ProjectileStrikeEvent[] out = new ProjectileStrikeEvent[1];
        NtmBlastDamage.during(projectile instanceof RocketEntity ? projectile : key, () -> out[0] = original.call(level, preset,
                projectile, key, hit, from, segmentEnd, velocity, shooter, faction, scale, canRicochet, tumbling));
        return out[0];
    }
}
