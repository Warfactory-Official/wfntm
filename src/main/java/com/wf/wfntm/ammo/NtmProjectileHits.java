package com.wf.wfntm.ammo;

import com.hbm.api.entity.ProjectileHits;
import com.wf.wflib.geom.api.PreciseHitbox;
import dev.golem.core.world.Protection;
import java.util.UUID;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** NTM sweeps clip shaped entities (vehicle OBBs) by their {@link PreciseHitbox}, not the AABB. */
public final class NtmProjectileHits {

    private NtmProjectileHits() {
    }

    public static void init() {
        ProjectileHits.HIT_TEST.register(NtmProjectileHits::test);
    }

    private static ProjectileHits.Result test(Entity projectile, Entity victim, Vec3 from, Vec3 to) {
        if (!(victim instanceof PreciseHitbox shape)) {
            return ProjectileHits.Result.DEFAULT;
        }
        if (projectile instanceof Protection.Owned owned && ridden(victim, owned.protectionOwner())) {
            return ProjectileHits.Result.MISS;
        }
        Vec3 at = shape.clip(from, to);
        return at == null ? ProjectileHits.Result.MISS : ProjectileHits.Result.hit(at);
    }

    private static boolean ridden(Entity victim, UUID owner) {
        if (owner == null) {
            return false;
        }
        if (victim.getUUID().equals(owner)) {
            return true;
        }
        for (Entity passenger : victim.getPassengers()) {
            if (passenger.getUUID().equals(owner)) {
                return true;
            }
        }
        return false;
    }
}
