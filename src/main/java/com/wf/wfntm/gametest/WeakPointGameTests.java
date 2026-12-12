package com.wf.wfntm.gametest;

import com.wf.combinedassault.ballistics.component.StationSupport;
import com.wf.combinedassault.ballistics.component.VehicleSystems;
import com.wf.combinedassault.firecontrol.FireControl;
import com.wf.combinedassault.firecontrol.TargetClasses;
import com.wf.combinedassault.pack.CommonAssetsManager;
import com.wf.combinedassault.vehicle.data.BaseVehicleData;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.combinedassault.vehicle.part.PartUnit;
import com.wf.combinedassault.weapon.AbstractVehicleWeapon;
import com.wf.combinedassault.weapon.part.WeaponUnit;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.ammo.api.AmmoItems;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Sensor / magazine / electrics parts carried by the turret station (CA {@link StationSupport}). */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WeakPointGameTests {

    private static final BlockPos AT = new BlockPos(20, 1, 20);

    private WeakPointGameTests() {
    }

    private static Vec3 ground(GameTestHelper helper, BlockPos rel) {
        BlockPos abs = helper.absolutePos(rel);
        int y = helper.getLevel().getHeight(Heightmap.Types.MOTION_BLOCKING, abs.getX(), abs.getZ());
        return new Vec3(abs.getX() + 0.5, y, abs.getZ() + 0.5);
    }

    private static AbstractVehicle spawn(GameTestHelper helper, String id) {
        BaseVehicleData data = CommonAssetsManager.vehicleDataManager()
                .getVehicleData(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, id)).orElseThrow();
        AbstractVehicle v = data.construct(helper.getLevel(), ground(helper, AT), 0, 0);
        v.setDisplayId(data.getVehicleId());
        helper.getLevel().addFreshEntity(v);
        return v;
    }

    private static WeaponUnit station(AbstractVehicle v) {
        return (WeaponUnit) v.getPartUnit("turret").orElseThrow();
    }

    /** AUTO on hostiles, charged. */
    private static AbstractVehicleWeapon<?> arm(AbstractVehicle v) {
        FireControl fc = station(v).fireControl();
        fc.classes().clear();
        fc.toggle(TargetClasses.HOSTILE);
        fc.setMode(FireControl.Mode.AUTO);
        v.setEnergy(1.0e9f);
        return station(v).currentWeapon();
    }

    /** {@link #arm} + 100 x .50 ball. */
    private static AbstractVehicleWeapon<?> armBmg(AbstractVehicle v) {
        AbstractVehicleWeapon<?> gun = arm(v);
        gun.setRemainAmmo(100);
        gun.setLoadedRound(AmmoItems.stack(ResourceLocation.fromNamespaceAndPath("wflib", "12.7x99/ball"), 1));
        return gun;
    }

    private static Zombie zombie(GameTestHelper helper, int dz) {
        Zombie z = EntityType.ZOMBIE.create(helper.getLevel());
        Vec3 at = ground(helper, AT.offset(dz / 2, 0, dz));
        z.moveTo(at.x, at.y, at.z, 180, 0);
        z.setNoAi(true);
        z.setInvulnerable(true);
        z.setPersistenceRequired();
        helper.getLevel().addFreshEntity(z);
        return z;
    }

    private static PartUnit<?> part(AbstractVehicle v, String id) {
        return v.getPartUnit(id).orElseThrow();
    }

    /** 10% = BROKEN. */
    private static void breakPart(AbstractVehicle v, String id) {
        PartUnit<?> p = part(v, id);
        p.setHealth(p.getMaxHealth() * 0.1f);
    }

    /** Sensor BROKEN: no engagement, link 0; repaired: engages, link 1. */
    @GameTest(template = "empty_80", timeoutTicks = 400, batch = "weak_sensor")
    public static void brokenSensorBlindsTheTurret(GameTestHelper helper) {
        AbstractVehicle v = spawn(helper, "chekhov");
        AbstractVehicleWeapon<?> gun = armBmg(v);
        breakPart(v, "sensor");
        zombie(helper, 12);
        helper.runAfterDelay(80, () -> {
            helper.assertTrue(gun.shotCount() == 0, "fired blind: " + gun.shotCount());
            helper.assertTrue(station(v).fireControl().target() == null, "acquired blind");
            helper.assertTrue(v.link() == 0 && v.linkLost(), "link " + v.link());
            part(v, "sensor").setHealth(part(v, "sensor").getMaxHealth());
        });
        helper.runAfterDelay(300, () -> {
            helper.assertTrue(gun.shotCount() > 0, "repaired sensor never fired");
            helper.assertTrue(v.link() == 1, "link after repair " + v.link());
            v.discard();
            helper.succeed();
        });
    }

    /** Sensor at half: link follows, laid aim wanders <= MAX_AIM_ERROR / 2. */
    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "weak_sensor_half")
    public static void damagedSensorDegradesLinkAndAim(GameTestHelper helper) {
        AbstractVehicle v = spawn(helper, "jeremy");
        PartUnit<?> sensor = part(v, "sensor");
        sensor.setHealth(sensor.getMaxHealth() * 0.5f);
        float[] peak = {0};
        helper.onEachTick(() -> {
            var e = StationSupport.aimError(station(v), StationSupport.sensor(station(v)));
            peak[0] = Math.max(peak[0], Math.max(Math.abs(e.x), Math.abs(e.y)));
        });
        helper.runAfterDelay(90, () -> {
            helper.assertTrue(Math.abs(v.link() - 0.5f) < 0.05f, "link " + v.link());
            helper.assertTrue(peak[0] > 0.3f && peak[0] <= StationSupport.MAX_AIM_ERROR / 2 + 1e-3f, "aim error peak " + peak[0]);
            v.discard();
            helper.succeed();
        });
    }

    /** Magazine BROKEN: target held, nothing fired. */
    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "weak_magazine")
    public static void brokenMagazineStopsFire(GameTestHelper helper) {
        AbstractVehicle v = spawn(helper, "chekhov");
        AbstractVehicleWeapon<?> gun = armBmg(v);
        breakPart(v, "magazine");
        zombie(helper, 12);
        helper.runAfterDelay(120, () -> {
            helper.assertTrue(station(v).fireControl().target() != null, "no target");
            helper.assertTrue(gun.shotCount() == 0, "fired with a dead magazine: " + gun.shotCount());
            v.discard();
            helper.succeed();
        });
    }

    /** Electrics BROKEN: no traverse toward an off-axis target, no fire. */
    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "weak_electrics")
    public static void brokenElectricsFreezeTauon(GameTestHelper helper) {
        AbstractVehicle v = spawn(helper, "tauon");
        AbstractVehicleWeapon<?> gun = arm(v);
        breakPart(v, "electrical");
        zombie(helper, 12);
        float yaw = station(v).getYRot();
        helper.runAfterDelay(120, () -> {
            helper.assertTrue(station(v).getYRot() == yaw, "traversed unpowered: " + yaw + " -> " + station(v).getYRot());
            helper.assertTrue(gun.shotCount() == 0, "fired unpowered");
            helper.assertTrue(v.link() == 0, "link " + v.link());
            v.discard();
            helper.succeed();
        });
    }

    /** Hull + station BROKEN, carried parts whole => dead anyway. */
    @GameTest(template = "empty_80", timeoutTicks = 20, batch = "weak_death")
    public static void carriedPartsDoNotHoldTheTurretAlive(GameTestHelper helper) {
        AbstractVehicle v = spawn(helper, "jeremy");
        helper.assertFalse(VehicleSystems.allFailed(v), "fresh turret counted dead");
        v.setHealth(v.getMaxHealth() * 0.1f);
        breakPart(v, "turret");
        helper.assertTrue(VehicleSystems.allFailed(v), "intact sensor / magazine hold the wreck alive");
        v.discard();
        helper.succeed();
    }
}
