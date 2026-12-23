package com.wf.wfntm.turret;

import com.hbm.api.entity.IRadarDetectableNT;
import com.hbm.entity.logic.EntityBomber;
import com.hbm.entity.missile.EntityMissileBaseNT;
import com.hbm.entity.projectile.EntityArtilleryRocket;
import com.hbm.entity.projectile.EntityArtilleryShell;
import com.hbm.entity.train.EntityRailCarBase;
import com.hbm.items.ModFinalConsumableItems;
import com.hbm.items.ModUpgradeItems;
import com.hbm.items.machine.ItemMachineUpgrade;
import com.hbm.items.machine.ItemMachineUpgrade.UpgradeType;
import com.hbm.items.weapon.sedna.factory.XFactoryTurret;
import com.hbm.lib.ModDamageSources;
import com.hbm.lib.ModDamageSources.DamageClass;
import com.hbm.particle.ParticleGiblet;
import com.hbm.particle.helper.ParticleEffects;
import com.hbm.potion.ModEffects;
import com.hbm.sound.ModSounds;
import com.hbm.util.EntityDamageUtil;
import com.wf.combinedassault.vehicleai.VehicleAI;
import com.wf.combinedassault.vehicleai.VehicleAISpec;
import com.wf.combinedassault.vehicleai.TargetClasses;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.combinedassault.weapon.VehicleLaser;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.convert.NtmConversions;
import com.wf.wflib.ammo.api.AmmoItems;
import com.hbm.items.ModItems;
import dev.golem.core.world.Compat;
import dev.golem.core.world.Effects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * NTM turrets as CA emplacements (pack {@code wfntm_turrets}): NTM machine class, stealth, Tauon / Maxwell beam
 * hits, Maxwell upgrades.
 */
public final class NtmTurrets {

    public static final ResourceLocation MACHINES = rl("machines");
    private static final ResourceLocation GOALKEEPER = ResourceLocation.fromNamespaceAndPath("wflib", "30x173/ap");
    /** NTM Maxwell {@code getValidUpgrades}: every listed type caps at 27. */
    private static final Map<UpgradeType, Integer> MAXWELL_CAPS = Map.of(UpgradeType.SPEED, 27, UpgradeType.POWER, 27,
            UpgradeType.EFFECT, 27, UpgradeType.AFTERBURN, 27, UpgradeType.OVERDRIVE, 27);

    /** NTM Maxwell {@code checkDelay}: upgrade rescan period, ticks. */
    static final int UPGRADE_SCAN = 20;
    /** NTM Maxwell: range 64 + 3 x effect; draw 10000 - 300 x power, 5G => 10 (pack base = NTM base). */
    private static final double RANGE_PER_EFFECT = 3.0;
    private static final float DRAW_PER_POWER = 300F;
    private static final float DRAW_5G = 10F;

    private NtmTurrets() {
    }

    static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path);
    }

    public static void init(IEventBus modBus) {
        // NTM entityAcceptableTarget targetMachines (descending missiles; stealth = veto below)
        TargetClasses.register(MACHINES, 35, e -> e instanceof EntityMissileBaseNT m ? m.getDeltaMovement().y < 0D
                : e instanceof AbstractMinecart || e instanceof EntityRailCarBase || e instanceof EntityBomber
                || e instanceof EntityArtilleryRocket || e instanceof EntityArtilleryShell);
        VehicleAI.VETOES.register(rl("radar_stealth"), 0,
                (fc, e) -> e instanceof IRadarDetectableNT d && !d.canBeSeenBy(null));
        VehicleAI.VETOES.register(rl("turret_filter"), 10,
                (fc, e) -> fc.unit().getVehicle() instanceof NtmTurret turret && turret.refuses(e));
        VehicleLaser.HITS.register(rl("tauon"), NtmTurrets::tauon);
        VehicleLaser.HITS.register(rl("maxwell"), NtmTurrets::maxwell);
        modBus.addListener(NtmBeamPacket::register);
        NtmTurret.register(modBus);
        modBus.addListener(NtmTurretPackets::register);
        // NTM belt (stacks to 4) -> 16 real Goalkeeper rounds: a full belt stack = one cartridge stack
        NtmConversions.register(stack -> stack.is(ModItems.ammo_dgk.get())
                ? AmmoItems.stack(GOALKEEPER, 16 * stack.getCount()) : null);
    }

    /** Maxwell upgrade slot accepts: capped NTM upgrade types, 5G, screm. */
    public static boolean upgrade(ItemStack stack) {
        return maxwellUpgrade(stack) != null || stack.is(ModFinalConsumableItems.upgrade_5g.get())
                || stack.is(ModUpgradeItems.upgrade_screm.get());
    }

    @Nullable
    private static UpgradeType maxwellUpgrade(ItemStack stack) {
        var up = ItemMachineUpgrade.upgradeOf(stack.getItem());
        return up != null && MAXWELL_CAPS.containsKey(up.type()) ? up.type() : null;
    }

    /** NTM UpgradeManagerNT: tiers of one type summed, capped. */
    public static int level(NtmTurret turret, UpgradeType type) {
        int level = 0;
        for (ItemStack stack : turret.upgrades().getItems()) {
            var up = ItemMachineUpgrade.upgradeOf(stack.getItem());
            if (up != null && up.type() == type) {
                level += up.tier();
            }
        }
        return Math.min(level, MAXWELL_CAPS.getOrDefault(type, 0));
    }

    static void tuneMaxwell(NtmTurret turret, VehicleAI fc) {
        VehicleAISpec base = fc.base();
        fc.tune(base.range() + RANGE_PER_EFFECT * level(turret, UpgradeType.EFFECT),
                installed(turret, ModFinalConsumableItems.upgrade_5g.get()) ? DRAW_5G
                        : base.energyPerTick() - DRAW_PER_POWER * level(turret, UpgradeType.POWER));
    }

    private static boolean installed(NtmTurret turret, net.minecraft.world.item.Item item) {
        return turret.upgrades().hasAnyMatching(s -> s.is(item));
    }

    /** NTM Tauon: subatomic base x (1 + U(0, 1/3)) to the target; 3-tick wave beam. */
    private static void tauon(VehicleLaser laser, ServerLevel level, Vec3 from, Vec3 end, @Nullable Entity target,
                              @Nullable Entity shooter) {
        if (target != null) {
            float damage = XFactoryTurret.TURRET_TAUON_DAMAGE.get() * (1 + level.getRandom().nextFloat() / 3F);
            Compat.hurt(target, level, ModDamageSources.bullet(level, DamageClass.SUBATOMIC.type(), null, null), damage);
        }
        NtmBeamPacket.send(level, laser.getVehicle(), from, end, NtmBeamPacket.TAU);
    }

    /** NTM Maxwell: (overdrive x 10 + speed + 1) x base microwave, afterburn, 5G vs players, kill gore / scream. */
    private static void maxwell(VehicleLaser laser, ServerLevel level, Vec3 from, Vec3 end, @Nullable Entity target,
                                @Nullable Entity shooter) {
        NtmTurret vehicle = (NtmTurret) laser.getVehicle();
        if (target != null) {
            int overdrive = level(vehicle, UpgradeType.OVERDRIVE);
            int speed = level(vehicle, UpgradeType.SPEED);
            int afterburn = level(vehicle, UpgradeType.AFTERBURN);
            if (target instanceof Player player && installed(vehicle, ModFinalConsumableItems.upgrade_5g.get())) {
                player.addEffect(Effects.instanceRegistered(ModEffects.DEATH.get(), 30 * 60 * 20, 0, true, true));
            } else {
                EntityDamageUtil.attackEntityFromIgnoreIFrame(target, ModDamageSources.microwave(level),
                        (overdrive * 10 + speed + 1F) * XFactoryTurret.TURRET_MAXWELL_DAMAGE.get());
            }
            if (afterburn > 0) {
                Effects.ignite(target, afterburn * 3);
            }
            if (!target.isAlive() && target instanceof LivingEntity living) {
                ParticleEffects.giblets(level, living, ParticleGiblet.TYPE_MEAT);
                if (installed(vehicle, ModUpgradeItems.upgrade_screm.get())) {
                    level.playSound(null, living.getX(), living.getY(), living.getZ(), ModSounds.SCREM.get(),
                            SoundSource.HOSTILE, 20.0F, 1.0F);
                } else {
                    level.playSound(null, living.getX(), living.getY(), living.getZ(),
                            SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.HOSTILE, 2.0F,
                            0.95F + level.getRandom().nextFloat() * 0.2F);
                }
            }
        }
        NtmBeamPacket.send(level, vehicle, from, end, NtmBeamPacket.MASER);
    }
}
