package com.wf.wfntm.gun;

import com.hbm.api.entity.ProjectileHits;
import com.hbm.entity.projectile.EntityBulletBeamBase;
import com.hbm.lib.ModDamageSources;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.combinedassault.vehicle.event.VehicleAttackEvent;
import com.wf.combinedassault.vehicle.util.VectorUtil;
import com.wf.wflib.damage.api.WFDamageTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;

/**
 * NTM energy weapons (tau / laser beams, the gluon beam) against CombinedAssault vehicles. NTM sweeps strike the hull
 * mesh, not the loose bounding box; their damage arrives as CA's directed-energy burn ({@link WFDamageTypes#LASER}: no
 * armour threshold) instead of an untyped hit the hull threshold reduces to nothing.
 */
public final class NtmVehicleHits {
    private NtmVehicleHits() {
    }

    public static void init() {
        ProjectileHits.HIT_TEST.register((projectile, victim, from, to) -> {
            if (!(victim instanceof AbstractVehicle vehicle) || vehicle.hits() == null) {
                return ProjectileHits.Result.DEFAULT;
            }
            Vec3 at = VectorUtil.closestHullHit(vehicle, from, to);
            return at == null ? ProjectileHits.Result.MISS : ProjectileHits.Result.hit(at);
        });
        NeoForge.EVENT_BUS.addListener((VehicleAttackEvent e) -> {
            DamageSource s = e.getSource();
            if (!(s.getDirectEntity() instanceof EntityBulletBeamBase) && !s.is(ModDamageSources.GLUON)) {
                return;
            }
            e.setCanceled(true);
            Entity by = s.getEntity();
            Vec3 from = s.getSourcePosition() != null ? s.getSourcePosition()
                    : by != null ? by.getEyePosition() : e.getVehicle().position();
            DamageSource laser = new DamageSource(e.getVehicle().level().registryAccess()
                    .lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(WFDamageTypes.LASER), by, by, from);
            e.getVehicle().hurt(laser, e.getAmount());
        });
    }
}
