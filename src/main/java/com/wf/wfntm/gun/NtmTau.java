package com.wf.wfntm.gun;

import com.hbm.entity.projectile.EntityBulletBeamBase;
import com.hbm.items.weapon.sedna.factory.XFactoryAccelerator;
import com.mojang.serialization.Codec;
import com.wf.mineassault.pack.api.feature.Features;
import com.wf.mineassault.pack.api.feature.GunFeature;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.wfntm.WfNtm;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Feature {@code wfntm:tau}: the MineAssault tau cannon fires NTM's own tau beam ({@link EntityBulletBeamBase}: NTM's
 * hitscan, penetration, damage and beam render) from the drawn muzzle along the look, instead of a WFLib round.
 * Primary: {@code tau_uranium} at NTM's tau damage. Alt (charged): the spectral {@code tau_uranium_charge}, damage
 * x NTM charge multiplier x 1..13 units by charge (NTM: one unit per half second of spin-up, 12 at most).
 */
public final class NtmTau {
    /** NTM's beam range, blocks. */
    private static final double RANGE = 250;

    private NtmTau() {
    }

    public static void init() {
        Features.REGISTRY.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "tau"), new GunFeature<Unit>() {
            @Override
            public Codec<Unit> codec() {
                return Codec.unit(Unit.INSTANCE);
            }

            @Override
            public Set<Target> targets() {
                return Set.of(Target.GUN);
            }

            @Override
            public boolean launchesShots() {
                return true;
            }

            @Override
            public long[] launch(ServerPlayer p, ItemStack gun, GunDef def, Unit config, Vec3 origin, Vec3 dir,
                                 float charge, boolean alt, long viewTick) {
                return new long[]{NtmLagComp.during(p, viewTick, () -> fire(p, origin, dir, charge, alt)).getId()};
            }
        });
    }

    /** One tau shot from {@code origin} (the drawn muzzle) along MineAssault's shot {@code dir}; it has hit by return. */
    public static EntityBulletBeamBase fire(ServerPlayer p, Vec3 origin, Vec3 dir, float charge, boolean alt) {
        float damage = XFactoryAccelerator.GUN_TAU_CANNON_DAMAGE.get();
        if (alt) {
            damage *= XFactoryAccelerator.GUN_TAU_CANNON_CHARGE_DAMAGE.get() * chargeUnits(charge);
        }
        EntityBulletBeamBase beam = new EntityBulletBeamBase(p,
                alt ? XFactoryAccelerator.tau_uranium_charge : XFactoryAccelerator.tau_uranium, damage);
        beam.setPos(origin);
        beam.setRotationsFromVector(dir);
        beam.performHitscanExternal(RANGE);
        p.level().addFreshEntity(beam);
        return beam;
    }

    /** NTM adds one unit at every ten ticks, capped after twelve steps in 130 ticks. */
    public static int chargeUnits(float charge) {
        return 1 + Math.min(12, Math.max(0, (int) (charge * 13)));
    }
}
