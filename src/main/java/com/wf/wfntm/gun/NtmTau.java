package com.wf.wfntm.gun;

import com.hbm.entity.projectile.EntityBulletBeamBase;
import com.hbm.items.weapon.sedna.BulletConfig;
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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Feature {@code wfntm:tau}: the MineAssault tau cannon fires NTM's own tau beam ({@link EntityBulletBeamBase}: NTM's
 * hitscan, penetration, damage and beam render) from the drawn muzzle along the look, instead of a WFLib round.
 * Primary: {@code tau_uranium} at NTM's tau damage. Alt (charged): the spectral {@code tau_uranium_charge}, damage
 * x NTM charge multiplier x 1..13 units by charge (NTM: one unit per half second of spin-up, 12 at most).
 */
public final class NtmTau {
    /** NTM's beam range, blocks. */
    public static final double RANGE = 250;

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
        return beam(p, alt ? XFactoryAccelerator.tau_uranium_charge : XFactoryAccelerator.tau_uranium, damage, origin, dir);
    }

    /** NTM beam from the muzzle to the point under the sight line: parallel to it, it lands a hand's width off. */
    static EntityBulletBeamBase beam(ServerPlayer p, BulletConfig config, float damage, Vec3 origin, Vec3 dir) {
        EntityBulletBeamBase beam = hit(p, config, damage, origin, dir);
        p.level().addFreshEntity(beam);
        return beam;
    }

    /** {@link #beam}'s hit alone: nothing is added to the level, so nothing is drawn. */
    static EntityBulletBeamBase hit(ServerPlayer p, BulletConfig config, float damage, Vec3 origin, Vec3 dir) {
        Vec3 eye = p.getEyePosition();
        Vec3 seen = sighted(p, eye, eye.add(dir.normalize().scale(RANGE)));
        Vec3 to = seen.subtract(origin);
        EntityBulletBeamBase beam = new EntityBulletBeamBase(p, config, damage);
        beam.setPos(origin);
        // a target nearer than the muzzle is behind it: keep the sight line's direction
        beam.setRotationsFromVector(seen.distanceTo(eye) < 2 || to.dot(dir) <= 0 ? dir : to);
        beam.performHitscanExternal(RANGE);
        return beam;
    }

    private static Vec3 sighted(ServerPlayer p, Vec3 eye, Vec3 end) {
        Vec3 wall = p.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p))
                .getLocation();
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(p.level(), p, eye, wall, new AABB(eye, wall).inflate(1),
                e -> e instanceof LivingEntity && e.isPickable() && !p.isPassengerOfSameVehicle(e), 0);
        // the result's own location is the mob's feet
        return hit == null ? wall : hit.getEntity().getBoundingBox().clip(eye, wall).orElse(wall);
    }

    /** NTM adds one unit at every ten ticks, capped after twelve steps in 130 ticks. */
    public static int chargeUnits(float charge) {
        return 1 + Math.min(12, Math.max(0, (int) (charge * 13)));
    }
}
