package com.wf.wfntm.gun;

import com.hbm.entity.projectile.EntityBulletBeamBase;
import com.hbm.items.weapon.sedna.BulletConfig;
import com.hbm.items.weapon.sedna.factory.XFactoryEnergy;
import com.mojang.serialization.Codec;
import com.wf.mineassault.pack.Round;
import com.wf.mineassault.pack.api.feature.Features;
import com.wf.mineassault.pack.api.feature.GunFeature;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.wfntm.ammo.NtmAmmo;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Feature {@code wfntm:tesla}: the MineAssault tesla cannon fires NTM's own lightning ({@link EntityBulletBeamBase}: it
 * runs through mobs, bursts where it lands and stuns; low wavelength jumps on to everything within 20 blocks) instead of
 * the laser round its capacitors make in every other gun.
 */
public final class NtmTesla {
    private NtmTesla() {
    }

    public static void init() {
        Features.REGISTRY.register(NtmAmmo.rl("tesla"), new GunFeature<Unit>() {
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
            public long[] launch(ServerPlayer p, ItemStack gun, GunDef def, Unit config, Round round, Vec3 origin,
                                 Vec3 dir, float charge, boolean alt, long viewTick) {
                return new long[]{NtmLagComp.during(p, viewTick, () -> fire(p, origin, dir, round.id().getPath(),
                        NtmBlastDamage.factor(gun))).getId()};
            }
        });
    }

    /** One bolt of the capacitor {@code variant} ({@code capacitor/<role>}); it has hit by return. */
    public static EntityBulletBeamBase fire(ServerPlayer p, Vec3 origin, Vec3 dir, String variant) {
        return fire(p, origin, dir, variant, 1);
    }

    private static EntityBulletBeamBase fire(ServerPlayer p, Vec3 origin, Vec3 dir, String variant, float factor) {
        BulletConfig config = variant.endsWith("/overcharge") ? XFactoryEnergy.energy_tesla_overcharge
                : variant.endsWith("/ir") ? XFactoryEnergy.energy_tesla_ir : XFactoryEnergy.energy_tesla;
        return NtmTau.beam(p, config, XFactoryEnergy.GUN_TESLA_CANNON_DAMAGE.get() * factor, origin, dir);
    }
}
