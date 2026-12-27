package com.wf.wfntm.empyrean;

import com.hbm.blocks.machine.ModMachineBlocks;
import com.hbm.entity.item.EntityDeliveryDrone;
import com.hbm.entity.projectile.EntityArtilleryShell;
import com.hbm.items.ModAmmoItems;
import com.hbm.items.ModMissileItems;
import com.hbm.tileentity.bomb.TileEntityLaunchPad;
import com.hbm.tileentity.bomb.TileEntityLaunchPadBase;
import com.hbm.tileentity.machine.TileEntityMachineRadarNT;
import com.mojang.logging.LogUtils;
import com.wf.combinedassault.vehicleai.VehicleAI;
import com.wf.combinedassault.vehicleai.TargetClasses;
import com.wf.combinedassault.pack.CommonAssetsManager;
import com.wf.combinedassault.vehicle.data.BaseVehicleData;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.combinedassault.weapon.AbstractVehicleWeapon;
import com.wf.combinedassault.weapon.VehicleSprayJet;
import com.wf.combinedassault.weapon.part.WeaponUnit;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.ammo.api.AmmoItems;
import com.wf.wflib.missile.api.MissileEntity;
import com.wf.wflib.missile.api.SimMissile;
import com.wf.wflib.missile.api.SimMissileManager;
import com.wf.wflib.round.api.KineticPreset;
import com.wf.wflib.round.api.KineticPresets;
import com.wf.wflib.round.api.Rounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

/** NTM's turrets, artillery, pad missiles, ABMs, drones and radar map over the moon's edges; see {@link EmpyreanGameTests}. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EmpyreanTurretGameTests {
    /** Clear of the terrain. */
    static final int DECK = 220;

    private EmpyreanTurretGameTests() {
    }

    /** {@link EmpyreanGameTests#edge}, {@code along} blocks along the edge from its middle: {from, unfolded, real}. */
    static Vec3[] spots(ServerLevel moon, int in, int over, int along, double y) {
        double[][] e = EmpyreanGameTests.edge(moon, in, over);
        Vec3 from = new Vec3(e[0][0], y, e[0][1] + along);
        Vec3 unfolded = new Vec3(e[1][0], y, e[1][1] + along);
        double[] real = NtmSeams.walked(moon, from.x, from.z, unfolded.x, unfolded.z);
        return new Vec3[] {from, unfolded, new Vec3(real[0], y, real[1])};
    }

    /** A 5x5 stone deck, its chunks kept loaded and ticking. @return the place on top of it */
    static Vec3 deck(ServerLevel moon, Vec3 at) {
        BlockPos middle = BlockPos.containing(at.x, DECK, at.z);
        for (BlockPos p : BlockPos.betweenClosed(middle.offset(-2, 0, -2), middle.offset(2, 0, 2))) {
            moon.setChunkForced(p.getX() >> 4, p.getZ() >> 4, true);
            moon.setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
        }
        return new Vec3(middle.getX() + 0.5, DECK + 1, middle.getZ() + 0.5);
    }

    /** A lob is up for 2200 ticks in the Moon's gravity. */
    private static final int MOON_LOB = 3600;

    private static AbstractVehicle turret(ServerLevel moon, String id, Vec3 at) {
        BaseVehicleData data = CommonAssetsManager.vehicleDataManager()
                .getVehicleData(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, id)).orElseThrow();
        // a failed run leaves its own there, which would jam this one
        moon.getEntitiesOfClass(AbstractVehicle.class, AABB.ofSize(at, 16, 16, 16)).forEach(Entity::discard);
        AbstractVehicle v = data.construct(moon, at, 0, 0);
        v.setDisplayId(data.getVehicleId());
        moon.addFreshEntity(v);
        VehicleAI fc = station(v).vehicleAI();
        fc.classes().clear();
        fc.toggle(TargetClasses.HOSTILE);
        fc.setMode(VehicleAI.Mode.AUTO);
        v.setEnergy(1.0e9f);
        return v;
    }

    private static WeaponUnit station(AbstractVehicle v) {
        return (WeaponUnit) v.getPartUnit("turret").orElseThrow();
    }

    private static void load(AbstractVehicle v, String variant, int n) {
        AbstractVehicleWeapon<?> gun = station(v).currentWeapon();
        gun.setRemainAmmo(n);
        gun.setLoadedRound(AmmoItems.stack(ResourceLocation.parse(variant), 1));
    }

    /** A turret 6 blocks inside an edge against a target {@code over} beyond it. */
    private static void shoots(GameTestHelper helper, String id, int over, int along, java.util.function.Consumer<AbstractVehicle> arm) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 6, over, along, DECK);
        AbstractVehicle v = turret(moon, id, deck(moon, at[0]));
        arm.accept(v);
        Vec3 there = deck(moon, at[2]);
        Zombie z = EntityType.ZOMBIE.create(moon);
        z.moveTo(there.x, there.y, there.z, 180, 0);
        z.setNoAi(true);
        z.setPersistenceRequired();
        // no sunburn: the damage seen must be the turret's
        z.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
        moon.addFreshEntity(z);
        helper.succeedWhen(() -> {
            var source = z.getLastDamageSource();
            String state = String.format("%s: target %s shots %d zombie %.1f at %s by %s", id,
                    station(v).vehicleAI().target(), station(v).currentWeapon().shotCount(), z.getHealth(),
                    z.position(), source == null ? null : source.getMsgId());
            helper.assertTrue(station(v).currentWeapon().shotCount() > 0, state);
            // the moon's vacuum hurts it too: only the turret's own damage counts
            helper.assertTrue(source != null && !source.is(net.minecraft.world.damagesource.DamageTypes.DROWN)
                    && !source.getMsgId().contains("vacuum") && z.getHealth() < z.getMaxHealth(), state);
            LogUtils.getLogger().info("empyrean: PASS {}", state);
            v.discard();
            z.discard();
        });
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 400)
    public static void ntmGunTurretCrossesCubeEdge(GameTestHelper helper) {
        shoots(helper, "chekhov", 20, 200, v -> load(v, "wflib:12.7x99/ball", 100));
    }

    /** One block past the edge: a round's step there starts on the other face. */
    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 400)
    public static void ntmGunTurretHitsJustPastCubeEdge(GameTestHelper helper) {
        shoots(helper, "chekhov", 3, 300, v -> load(v, "wflib:12.7x99/ball", 100));
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 400)
    public static void ntmLaserTurretCrossesCubeEdge(GameTestHelper helper) {
        shoots(helper, "tauon", 20, 400, v -> v.getItemStacks().set(0, new ItemStack(ModAmmoItems.tau_uranium.get(), 64)));
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 400)
    public static void ntmFlameTurretCrossesCubeEdge(GameTestHelper helper) {
        shoots(helper, "fritz", 6, 500, v -> ((VehicleSprayJet) station(v).currentWeapon()).fill(new FluidStack(
                com.hbm.inventory.fluid.Fluids.DIESEL.getFluid(), 4000), IFluidHandler.FluidAction.EXECUTE));
    }

    /** A crossing shell flies the arc of one that crosses nothing, to a hair. */
    @GameTest(template = "empty_80", batch = "empyrean")
    public static void ntmShellKeepsItsArcOverCubeEdge(GameTestHelper helper) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        KineticPreset shell = KineticPresets.get(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "406mm/normal"));
        // above the build limit it waits for no chunks
        double y = moon.getMaxBuildHeight() + 300;
        Vec3 near = spots(moon, 100, 0, 0, y)[0];
        Vec3 inside = near.add(-5000, 0, 0);
        Vec3 v = new Vec3(9.3, 2, 3.1);
        long a = Rounds.launch(moon, shell, near, v, null, null);
        long b = Rounds.launch(moon, shell, inside, v, null, null);
        for (int i = 0; i < 40; i++) {
            Rounds.step(moon, a);
            Rounds.step(moon, b);
        }
        Vec3 crossed = Rounds.position(moon, a);
        Vec3 straight = Rounds.position(moon, b).subtract(inside);
        double raw = crossed.distanceTo(near);
        Vec3 flown = NtmSeams.seen(moon, near, crossed).subtract(near);
        Rounds.destroy(moon, a);
        Rounds.destroy(moon, b);
        helper.assertTrue(raw > 1_000, "it is on the next face: " + crossed);
        helper.assertTrue(flown.distanceTo(straight) < 0.01, "flew " + flown + ", want " + straight);
        LogUtils.getLogger().info("empyrean: PASS shell arc off by {}", flown.distanceTo(straight));
        helper.succeed();
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 600)
    public static void ntmArtilleryHitsOverCubeEdge(GameTestHelper helper) {
        shoots(helper, "arty", 100, 600, v -> {
            station(v).vehicleAI().setMode(VehicleAI.Mode.AUTO_DIRECT);
            load(v, "wfntm:406mm/normal", 5);
        });
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 2400)
    public static void ntmRocketArtilleryCrossesCubeEdge(GameTestHelper helper) {
        mission(helper, "himars", "wfntm:227mm/small", 1500, 800, false);
    }

    /** Greg's lob, turned to its bearing, comes down over an edge and a cliff at either end. */
    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = MOON_LOB)
    public static void ntmArtilleryLobsOverCubeEdgeAndMountains(GameTestHelper helper) {
        mission(helper, "arty", "wfntm:406mm/normal", 1500, -300, true);
    }

    /** Near full range, where the arc is lowest. */
    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = MOON_LOB)
    public static void ntmArtilleryLobsFarOverCubeEdgeAndMountains(GameTestHelper helper) {
        mission(helper, "arty", "wfntm:406mm/normal", 2900, -600, true);
    }

    /** A 100 block cliff to the top of the world, 50 blocks from {@code end} on the way to {@code other}. */
    static void cliff(ServerLevel moon, Vec3 end, Vec3 other) {
        Vec3 way = NtmSeams.seen(moon, end, other).subtract(end).multiply(1, 0, 1).normalize();
        BlockPos foot = BlockPos.containing(end.x + way.x * 50, DECK, end.z + way.z * 50);
        int wx = Math.abs(way.x) > 0.5 ? 0 : 20;
        for (BlockPos p : BlockPos.betweenClosed(foot.offset(-wx, 0, wx - 20),
                foot.offset(wx, moon.getMaxBuildHeight() - 1 - DECK, 20 - wx))) {
            moon.setBlock(p, Blocks.STONE.defaultBlockState(), 2);
        }
    }

    private static void mission(GameTestHelper helper, String id, String variant, int over, int along, boolean cliffs) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 60, over, along, DECK);
        // level with the launcher, which cannot point down at low ground
        Vec3 target = deck(moon, at[2]);
        AbstractVehicle v = turret(moon, id, deck(moon, at[0]));
        VehicleAI fc = station(v).vehicleAI();
        fc.setMode(VehicleAI.Mode.QUEUE);
        load(v, variant, 1);
        if (cliffs) {
            cliff(moon, at[0], at[2]);
            cliff(moon, at[2], at[0]);
        }
        helper.assertTrue(fc.enqueue(target), "in range over the edge");
        double[] closest = {Double.MAX_VALUE};
        boolean[] crossed = {false};
        long[] fired = {0};
        Vec3 bearing = at[1].subtract(at[0]).normalize();
        helper.onEachTick(() -> {
            if (fired[0] == 0) {
                long[] near = Rounds.within(moon, AABB.ofSize(v.position(), 90, 200, 90));
                fired[0] = near.length > 0 ? near[0] : 0;
            }
            Vec3 p = fired[0] == 0 ? null : Rounds.position(moon, fired[0]);
            if (p == null) {
                return;
            }
            Vec3 flown = NtmSeams.seen(moon, at[0], p).subtract(at[0]).multiply(1, 0, 1);
            crossed[0] |= flown.length() > 45 && flown.length() < 500 && flown.normalize().dot(bearing) > 0.98;
            // nearest point of the coming step
            Vec3 q = Rounds.velocity(moon, fired[0]);
            double t = Math.max(0, Math.min(1, target.subtract(p).dot(q) / q.lengthSqr()));
            closest[0] = Math.min(closest[0], p.add(q.scale(t)).distanceTo(target));
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(crossed[0] && closest[0] < (id.equals("arty") ? 10 : 25), id + " crossed "
                    + crossed[0] + " closest " + closest[0] + " shots "
                    + station(v).currentWeapon().shotCount() + " queue " + fc.queue());
            LogUtils.getLogger().info("empyrean: PASS {} round crossed on its bearing, closest to target {}", id, closest[0]);
            v.discard();
        });
    }

    static MissileEntity pad(ServerLevel moon, Vec3 at, int x, int z) {
        TileEntityLaunchPadBase.registerLaunchables();
        TileEntityLaunchPad pad = new TileEntityLaunchPad(BlockPos.containing(at),
                ModMachineBlocks.launch_pad.get().defaultBlockState());
        pad.setLevel(moon);
        pad.inventory.setStackInSlot(0, new ItemStack(ModMissileItems.missile_generic.get()));
        return (MissileEntity) pad.instantiateMissile(x, z);
    }

    /** What a pad really launches, further than half the gap between faces, and through WFLib's off-world flight. */
    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 2000)
    public static void ntmPadMissileCrossesCubeEdge(GameTestHelper helper) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 300, 1700, 900, DECK);
        Vec3 start = deck(moon, at[0]);
        MissileEntity missile = pad(moon, start, (int) Math.floor(at[2].x), (int) Math.floor(at[2].z));
        moon.addFreshEntity(missile);
        UUID id = missile.getUUID();
        double[] closest = {Double.MAX_VALUE};
        boolean[] simulated = {false};
        Vec3[] last = {start};
        helper.succeedWhen(() -> {
            Entity e = moon.getEntity(id);
            SimMissile sim = SimMissileManager.find(moon, id);
            simulated[0] |= sim != null;
            Vec3 p = e != null ? e.position() : sim != null ? sim.pos : null;
            if (p != null) {
                last[0] = p;
                closest[0] = Math.min(closest[0], NtmSeams.distance(moon, at[2].x, at[2].z, p.x, p.z));
                if (helper.getTick() % 100 == 0) {
                    LogUtils.getLogger().info("empyrean: pad missile {} {} sim {} closest {}", helper.getTick(), p,
                            sim != null, closest[0]);
                }
            }
            helper.assertTrue(p == null, "pad missile at " + p + " closest " + closest[0]);
            helper.assertTrue(closest[0] < 12, "pad missile ended at " + last[0] + " closest " + closest[0]);
            LogUtils.getLogger().info("empyrean: PASS pad missile ended {} from its target at {}, simulated {}", closest[0], last[0], simulated[0]);
        });
    }

    /** An ABM fired at a missile on the other side of the edge. */
    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 600)
    public static void ntmAbmCrossesCubeEdge(GameTestHelper helper) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 60, 150, 1100, DECK);
        Vec3 start = deck(moon, at[0]);
        Vec3 there = deck(moon, at[2]);
        // hangs in the air as a target
        MissileEntity target = pad(moon, there, (int) there.x + 300, (int) there.z);
        target.moveTo(there.x, DECK + 60, there.z, 0, 0);
        target.setNoGravity(true);
        TileEntityLaunchPad pad = new TileEntityLaunchPad(BlockPos.containing(start),
                ModMachineBlocks.launch_pad.get().defaultBlockState());
        pad.setLevel(moon);
        pad.inventory.setStackInSlot(0, new ItemStack(ModMissileItems.missile_anti_ballistic.get()));
        moon.addFreshEntity(target);
        MissileEntity abm = (MissileEntity) pad.instantiateMissile((int) there.x, (int) there.z);
        abm.interceptor().setLock(target.getUUID());
        moon.addFreshEntity(abm);
        double[] closest = {Double.MAX_VALUE};
        helper.succeedWhen(() -> {
            if (!abm.isRemoved() && !target.isRemoved()) {
                closest[0] = Math.min(closest[0], NtmSeams.seen(moon, abm.position(), target.position())
                        .distanceTo(abm.position()));
            }
            helper.assertTrue(abm.isRemoved(), "abm at " + abm.position() + " target " + target.position());
            helper.assertTrue(closest[0] < 30, "abm got within " + closest[0]);
            LogUtils.getLogger().info("empyrean: PASS abm within {}, target removed {}", closest[0], target.isRemoved());
            target.discard();
        });
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 600)
    public static void ntmDroneCrossesCubeEdge(GameTestHelper helper) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 12, 15, 1200, DECK);
        Vec3 start = deck(moon, at[0]);
        Vec3 there = deck(moon, at[2]);
        var drone = (EntityDeliveryDrone) BuiltInRegistries.ENTITY_TYPE.stream()
                .filter(t -> t.getDescriptionId().contains("delivery_drone")).findFirst().orElseThrow().create(moon);
        drone.setPos(start.x, start.y + 3, start.z);
        drone.setTarget(there.x, there.y + 3, there.z);
        moon.addFreshEntity(drone);
        var vehicle = moon.getEntity(drone.getUUID());
        helper.succeedWhen(() -> {
            helper.assertTrue(vehicle.position().distanceTo(there.add(0, 3, 0)) < 0.5, "drone at " + vehicle.position()
                    + " for " + there);
            LogUtils.getLogger().info("empyrean: PASS drone arrived at {}", vehicle.position());
            vehicle.discard();
        });
    }

    /** The radar's map cell over the edge holds the other face's ground: a deck put there. */
    @GameTest(template = "empty_80", batch = "empyrean")
    public static void ntmRadarMapCrossesCubeEdge(GameTestHelper helper) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 50, 0, 1400, DECK);
        TileEntityMachineRadarNT radar = new TileEntityMachineRadarNT(BlockPos.containing(at[0]),
                BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("hbm", "machine_radar"))
                        .defaultBlockState());
        radar.setLevel(moon);
        int range = radar.getRange();
        // cell 150, 100: half the range to the east, on the radar's own line
        int index = 100 * 200 + 150;
        int x = radar.origin.getX() - range + 150 * range * 2 / 200;
        double[] real = NtmSeams.walked(moon, radar.origin.getX() + 0.5, radar.origin.getZ() + 0.5, x + 0.5,
                radar.origin.getZ() + 0.5);
        deck(moon, new Vec3(real[0], DECK, real[1]));
        moon.getChunk((int) Math.floor(real[0]) >> 4, (int) Math.floor(real[1]) >> 4);
        radar.sampleSlot(moon, index / 100);
        helper.assertTrue(real[0] != x + 0.5 && radar.map[index] == (byte) 128,
                "map cell " + radar.map[index] + " range " + range);
        LogUtils.getLogger().info("empyrean: PASS radar map cell {} at range {}", radar.map[index], range);
        helper.succeed();
    }

    /** Greg finds and hits a target of his own choosing, {@code over} beyond the edge. */
    private static void gregHunts(GameTestHelper helper, int over, int along) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 60, over, along, DECK);
        Vec3 there = deck(moon, at[2]);
        Zombie z = EntityType.ZOMBIE.create(moon);
        z.moveTo(there.x, there.y, there.z, 0, 0);
        z.setNoAi(true);
        z.setPersistenceRequired();
        z.setInvulnerable(true);
        z.setCustomName(Component.literal("prey" + over));
        moon.addFreshEntity(z);
        AbstractVehicle v = turret(moon, "arty", deck(moon, at[0]));
        VehicleAI fc = station(v).vehicleAI();
        // only this one: other tests' targets are in his 3 km too
        fc.classes().clear();
        fc.toggle(TargetClasses.HOSTILE);
        fc.toggle(TargetClasses.HOSTILE);
        fc.always("prey" + over);
        load(v, "wfntm:406mm/normal", 1);
        double[] closest = {Double.MAX_VALUE};
        long[] fired = {0};
        helper.onEachTick(() -> {
            z.setAirSupply(300);
            if (fired[0] == 0) {
                long[] near = Rounds.within(moon, AABB.ofSize(v.position(), 90, 200, 90));
                fired[0] = near.length > 0 ? near[0] : 0;
            }
            Vec3 p = fired[0] == 0 ? null : Rounds.position(moon, fired[0]);
            if (p != null) {
                Vec3 q = Rounds.velocity(moon, fired[0]);
                double t = Math.max(0, Math.min(1, there.subtract(p).dot(q) / q.lengthSqr()));
                closest[0] = Math.min(closest[0], p.add(q.scale(t)).distanceTo(there));
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(closest[0] < 10, "greg at " + over + ": target " + fc.target() + " shots "
                    + station(v).currentWeapon().shotCount() + " closest " + closest[0] + " prey " + z.position()
                    + " alive " + z.isAlive());
            LogUtils.getLogger().info("empyrean: PASS greg's own target {} over the edge, closest {}", over, closest[0]);
            v.discard();
            z.discard();
        });
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = MOON_LOB)
    public static void ntmArtilleryFindsItsOwnTargetOverCubeEdge(GameTestHelper helper) {
        gregHunts(helper, 500, -900);
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = MOON_LOB)
    public static void ntmArtilleryFindsItsOwnFarTargetOverCubeEdge(GameTestHelper helper) {
        gregHunts(helper, 2500, -1100);
    }

    /** A cargo shell, NTM's own entity, lands by the point it was sent to with what it carries. */
    private static void cargo(GameTestHelper helper, int over, int along) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 60, over, along, DECK);
        Vec3 target = deck(moon, at[2]);
        AbstractVehicle v = turret(moon, "arty", deck(moon, at[0]));
        VehicleAI fc = station(v).vehicleAI();
        fc.setMode(VehicleAI.Mode.QUEUE);
        load(v, "wfntm:406mm/cargo", 1);
        com.hbm.items.ModDataComponents.ARTY_CARGO.set(((AbstractVehicleWeapon<?>) station(v).currentWeapon())
                .getLoadedRound(), new ItemStack(Items.DIAMOND, 7));
        helper.assertTrue(fc.enqueue(target), "in range over the edge");
        EntityArtilleryShell[] shell = {null};
        double[] closest = {Double.MAX_VALUE};
        Vec3[] last = {null};
        helper.onEachTick(() -> {
            if (shell[0] == null) {
                shell[0] = moon.getEntitiesOfClass(EntityArtilleryShell.class, AABB.ofSize(v.position(), 200, 400, 200))
                        .stream().findFirst().orElse(null);
            } else if (!shell[0].isRemoved()) {
                last[0] = shell[0].position();
                closest[0] = Math.min(closest[0], last[0].distanceTo(target));
            }
        });
        helper.succeedWhen(() -> {
            String state = "cargo shell " + over + " over: last " + last[0] + " closest " + closest[0] + " for " + target
                    + " shots " + station(v).currentWeapon().shotCount();
            helper.assertTrue(last[0] != null && !shell[0].isRemoved() && last[0].distanceTo(target) < 12
                    && shell[0].getDeltaMovement().horizontalDistance() < 0.1, state);
            CompoundTag saved = shell[0].saveWithoutId(new CompoundTag());
            helper.assertTrue(saved.toString().contains("diamond"), "lost its cargo: " + saved);
            LogUtils.getLogger().info("empyrean: PASS {}", state);
            shell[0].discard();
            v.discard();
        });
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 2400)
    public static void ntmCargoShellCrossesCubeEdge(GameTestHelper helper) {
        cargo(helper, 500, -1300);
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 2400)
    public static void ntmCargoShellCrossesCubeEdgeFar(GameTestHelper helper) {
        cargo(helper, 2700, -1500);
    }
}
