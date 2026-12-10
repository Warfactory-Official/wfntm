package com.wf.wfntm.gametest;

import com.hbm.api.entity.ProjectileHits;
import com.hbm.blocks.machine.ModMachineBlocks;
import com.hbm.blocks.turret.ModTurretBlocks;
import com.hbm.entity.missile.EntityMissileAntiBallistic;
import com.hbm.entity.missile.EntityMissileBaseNT;
import com.hbm.entity.projectile.EntityBulletBaseMK4;
import com.hbm.items.ModMissileItems;
import com.hbm.items.weapon.ItemMissileStandard;
import com.hbm.items.weapon.sedna.factory.XFactory50;
import com.hbm.lib.ModDamageSources;
import com.hbm.tileentity.bomb.TileEntityLaunchPad;
import com.hbm.tileentity.bomb.TileEntityLaunchPadBase;
import com.hbm.tileentity.turret.TileEntityTurretChekhov;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.missile.api.InterceptTarget;
import com.wf.wflib.missile.api.InterceptTargets;
import com.wf.wflib.missile.api.MissileContent;
import com.wf.wflib.missile.api.MissileEntity;
import com.wf.wflib.recon.api.ContactClass;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AirDefenceGameTests {

    private static final BlockPos PAD = new BlockPos(10, 1, 10);
    private static final BlockPos TURRET = new BlockPos(40, 1, 40);

    private AirDefenceGameTests() {
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "air_defence_abm")
    public static void ntmAbmLaunchesWflibInterceptor(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        TileEntityLaunchPadBase.registerLaunchables();
        TileEntityLaunchPad pad = new TileEntityLaunchPad(helper.absolutePos(PAD),
                ModMachineBlocks.launch_pad.get().defaultBlockState());
        pad.setLevel(level);
        ItemMissileStandard abm = ModMissileItems.missile_anti_ballistic.get();
        pad.inventory.setStackInSlot(0, new ItemStack(abm));
        pad.setFuel(abm);
        pad.tanks[0].setFill(abm.fuelCap);
        pad.tanks[1].setFill(abm.fuelCap);
        pad.power = TileEntityLaunchPadBase.maxPower;
        Vec3 high = Vec3.atCenterOf(helper.absolutePos(PAD)).add(0D, 150D, 0D);
        Entity target = ntmMissile(level, ModMissileItems.missile_generic.get(), high);
        level.addFreshEntity(target);

        helper.assertTrue(pad.launchToEntity(target).wasSuccessful(), "pad refused the ABM");

        AABB around = new AABB(pad.getBlockPos()).inflate(16D);
        List<MissileEntity> launched = level.getEntitiesOfClass(MissileEntity.class, around);
        helper.assertTrue(launched.size() == 1, "expected one WFLib interceptor, found " + launched.size());
        MissileEntity interceptor = launched.get(0);
        helper.assertTrue(interceptor.interceptor().isActive(), "launched missile is no interceptor");
        helper.assertTrue(target.getUUID().equals(interceptor.interceptor().lockTarget()),
                "interceptor not locked on the radar target");
        helper.assertTrue(level.getEntitiesOfClass(EntityMissileAntiBallistic.class, around).isEmpty(),
                "NTM ABM entity still spawned");
        interceptor.leaveWorld();
        target.discard();
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "air_defence_adapter")
    public static void ntmMissileIsWflibAirTarget(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3 high = Vec3.atCenterOf(helper.absolutePos(PAD)).add(0D, 150D, 0D);
        Entity missile = ntmMissile(level, ModMissileItems.missile_generic.get(), high);
        InterceptTarget target = InterceptTargets.of(missile);
        helper.assertTrue(target != null && target.interceptEngageable()
                && target.interceptClass() == ContactClass.MISSILE, "NTM missile not an engageable air target");
        helper.assertTrue(InterceptTargets.of(ntmMissile(level, ModMissileItems.missile_stealth.get(), high)) == null,
                "NTM stealth missile engageable (1.7 ABM refuses it)");

        target.interceptKill();

        helper.assertTrue(((EntityMissileBaseNT) missile).health <= 0 && missile.isRemoved(),
                "interceptKill left the NTM missile flying");
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "air_defence_turret")
    public static void ntmTurretEngagesWflibMissile(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        TileEntityTurretChekhov turret = new TileEntityTurretChekhov(helper.absolutePos(TURRET),
                ModTurretBlocks.turret_chekhov.get().defaultBlockState());
        turret.setLevel(level);
        MissileEntity missile = wflibMissile(level, Vec3.atCenterOf(helper.absolutePos(TURRET)).add(0D, 30D, 0D));

        missile.setDeltaMovement(0D, -1D, 0D);
        helper.assertTrue(turret.acceptsTarget(missile), "turret refused a descending WFLib missile");
        missile.setDeltaMovement(0D, 1D, 0D);
        helper.assertFalse(turret.acceptsTarget(missile), "turret took a climbing missile (1.7: descending only)");
        missile.setDeltaMovement(0D, -1D, 0D);
        turret.targetMachines = false;
        helper.assertFalse(turret.acceptsTarget(missile), "turret took a missile with machines off");
        helper.assertTrue(ProjectileHits.shootable(missile), "NTM rounds pass through WFLib missiles");

        // Chekhov round = 10 < WFLib small-arms floor 20: counts only as air defence
        AABB around = new AABB(turret.getBlockPos()).inflate(8D);
        turret.spawnBullet(XFactory50.bmg50_sp);
        List<EntityBulletBaseMK4> rounds = level.getEntitiesOfClass(EntityBulletBaseMK4.class, around);
        helper.assertTrue(rounds.size() == 1, "expected one turret round, found " + rounds.size());
        EntityBulletBaseMK4 round = rounds.get(0);
        float before = missile.damage().getHealth();
        missile.hurt(bullet(level, round), round.damage);
        helper.assertTrue(missile.damage().getHealth() == before - round.damage,
                "turret round did not chip the missile: " + before + " -> " + missile.damage().getHealth());

        EntityBulletBaseMK4 rifle = new EntityBulletBaseMK4(level, XFactory50.bmg50_sp, round.damage, 0F, 0F, 0F);
        float chipped = missile.damage().getHealth();
        missile.hurt(bullet(level, rifle), rifle.damage);
        helper.assertTrue(missile.damage().getHealth() == chipped, "non-turret round under the floor hurt the missile");
        round.discard();
        helper.succeed();
    }

    private static Entity ntmMissile(ServerLevel level, net.minecraft.world.item.Item item, Vec3 at) {
        return TileEntityLaunchPadBase.createMissileEntity(level, item, (float) at.x, (float) at.y, (float) at.z,
                (int) at.x + 500, (int) at.z);
    }

    private static MissileEntity wflibMissile(ServerLevel level, Vec3 at) {
        MissileEntity m = MissileEntity.builder(MissileContent.STEALTH_MISSILE.get(), level)
                .target(at.add(200D, 0D, 0D)).health(40F).startArmed().build();
        m.moveTo(at.x, at.y, at.z, 0F, 0F);
        return m;
    }

    private static DamageSource bullet(ServerLevel level, EntityBulletBaseMK4 round) {
        return ModDamageSources.bullet(level, ModDamageSources.DamageClass.PHYSICAL.type(), round, null);
    }
}
