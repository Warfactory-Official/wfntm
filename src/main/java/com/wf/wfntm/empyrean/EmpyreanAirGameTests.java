package com.wf.wfntm.empyrean;

import com.hbm.blocks.ModDroneBlocks;
import com.hbm.entity.item.EntityDeliveryDrone;
import com.hbm.entity.item.EntityDroneBase;
import com.hbm.items.ModEntityItems;
import com.hbm.tileentity.network.RequestNetwork;
import com.hbm.tileentity.network.TileEntityDroneRequester;
import com.hbm.tileentity.network.TileEntityDroneWaypointRequest;
import com.mojang.logging.LogUtils;
import com.wf.combinedassault.CombinedAssault;
import com.wf.combinedassault.airdefense.AirDefense;
import com.wf.combinedassault.pack.CommonAssetsManager;
import com.wf.combinedassault.vehicle.data.BaseVehicleData;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.combinedassault.weapon.part.MissileHolderUnit;
import com.wf.combinedassault.weapon.part.WeaponUnit;
import com.wf.wflib.cam.api.CameraSpec;
import com.wf.wflib.cam.api.Datalink;
import com.wf.wflib.drone.api.DroneTask;
import com.wf.wflib.drone.api.DroneTasking;
import com.wf.wflib.missile.api.InterceptBattery;
import com.wf.wflib.missile.api.MissileEntity;
import com.wf.wflib.missile.api.MissileListenerData;
import com.wf.wflib.missile.api.SimMissile;
import com.wf.wflib.missile.api.SimMissileManager;
import com.wf.wflib.missile.api.WFEventType;
import com.wf.wflib.missile.api.WFTelemetry;
import com.wf.wflib.missile.api.WFTelemetryEvent;
import com.wf.wflib.missile.api.WFTelemetryService;
import com.wf.wflib.recon.api.ReconNet;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.drone.NtmDroneBody;
import com.wf.wfntm.drone.NtmDrones;
import com.wf.wfntm.mixin.MissileFlightAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.UUID;

/** PDA drones, NTM's delivery network, CombinedAssault's air defences and pad missiles over the moon's edges. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EmpyreanAirGameTests {
    private static final int DECK = EmpyreanTurretGameTests.DECK;

    private EmpyreanAirGameTests() {
    }

    private static Vec3[] spots(ServerLevel moon, int in, int over, int along) {
        return EmpyreanTurretGameTests.spots(moon, in, over, along, DECK);
    }

    private static Vec3 deck(ServerLevel moon, Vec3 at) {
        return EmpyreanTurretGameTests.deck(moon, at);
    }

    private static EntityDeliveryDrone drone(ServerLevel moon, Vec3 at) {
        EntityDeliveryDrone drone = new EntityDeliveryDrone(moon);
        drone.setPos(at);
        drone.setTarget(at.x, at.y, at.z);
        moon.addFreshEntity(drone);
        return drone;
    }

    private static double off(EntityDroneBase drone, Vec3 at) {
        return Math.hypot(drone.getX() - at.x, drone.getZ() - at.z);
    }

    /** Out over the edge on an order, holding there, and home again; never far off the straight line. */
    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 1600)
    public static void pdaDroneFliesOverCubeEdgeAndBack(GameTestHelper helper) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 12, 14, 1700);
        Vec3 start = deck(moon, at[0]).add(0, 3, 0);
        Vec3 order = deck(moon, at[2]);
        EntityDeliveryDrone drone = drone(moon, start);
        NtmDroneBody body = NtmDrones.body(drone);
        double[] astray = {0};
        helper.onEachTick(() -> {
            if (body.commanded()) {
                Vec3 p = NtmSeams.seen(moon, start, drone.position());
                astray[0] = Math.max(astray[0], Math.abs(p.z - start.z));
            }
        });
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    String error = DroneTasking.assign(body, null, DroneTasking.holdAtEnd(
                            java.util.List.of(DroneTask.Kind.MOVE_TO.at(order))));
                    helper.assertTrue(error == null, "order: " + error);
                })
                .thenWaitUntil(() -> helper.assertTrue(off(drone, order) < 3, "not at the order: " + drone.position()
                        + " for " + order + " " + body.flight().getDroneState()))
                .thenIdle(60)
                .thenExecute(() -> {
                    helper.assertTrue(off(drone, order) < 4, "did not hold there: " + drone.position());
                    float near = Datalink.quality(moon, CameraSpec.STANDARD, start, drone, drone.position());
                    helper.assertTrue(Datalink.usable(near), "no link over the edge: " + near);
                    String error = DroneTasking.recall(body, null);
                    helper.assertTrue(error == null, "recall: " + error);
                })
                .thenWaitUntil(() -> helper.assertTrue(off(drone, start) < 3, "not home: " + drone.position()
                        + " for " + start + " " + body.flight().getDroneState()))
                .thenExecute(() -> {
                    helper.assertTrue(astray[0] < 6, "strayed " + astray[0] + " off its line");
                    LogUtils.getLogger().info("empyrean: PASS PDA drone over and back, {} off its line", astray[0]);
                    drone.discard();
                })
                .thenSucceed();
    }

    /** An orbit around a point by the edge goes over it twice a lap. */
    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 1600)
    public static void pdaDroneOrbitsAcrossCubeEdge(GameTestHelper helper) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 8, 1, 1800);
        Vec3 start = deck(moon, at[0]).add(0, 3, 0);
        deck(moon, at[2]);
        Vec3 centre = new Vec3(at[2].x, start.y, at[2].z);
        EntityDeliveryDrone drone = drone(moon, start);
        NtmDroneBody body = NtmDrones.body(drone);
        int[] crossings = {0};
        double[] furthest = {0};
        Vec3[] last = {start};
        helper.onEachTick(() -> {
            Vec3 p = drone.position();
            crossings[0] += p.distanceTo(last[0]) > 500 ? 1 : 0;
            last[0] = p;
            furthest[0] = Math.max(furthest[0], NtmSeams.distance(moon, centre.x, centre.z, p.x, p.z));
        });
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    String error = DroneTasking.assign(body, null, new DroneTask.Loiter(centre, 8, 0));
                    helper.assertTrue(error == null, "order: " + error);
                })
                .thenWaitUntil(() -> helper.assertTrue(crossings[0] >= 4, "crossed " + crossings[0] + " times, at "
                        + drone.position() + " " + body.flight().getDroneState()))
                .thenExecute(() -> {
                    helper.assertTrue(furthest[0] < 25, "strayed " + furthest[0]);
                    LogUtils.getLogger().info("empyrean: PASS PDA drone orbits across the edge, within {}", furthest[0]);
                    drone.discard();
                })
                .thenSucceed();
    }

    private static void put(ServerLevel moon, BlockPos pos, Block block) {
        moon.setBlockAndUpdate(pos, block.defaultBlockState());
    }

    /** Dock and waypoint on one side, provider and requester on the other: the courier brings the goods and docks. */
    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 1600)
    public static void ntmDeliveryNetworkWorksAcrossCubeEdge(GameTestHelper helper) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        BlockPos dock = BlockPos.containing(deck(moon, spots(moon, 12, 0, 1900)[0]));
        BlockPos way = BlockPos.containing(deck(moon, spots(moon, 4, 0, 1900)[0]));
        BlockPos provider = BlockPos.containing(deck(moon, spots(moon, 4, 8, 1893)[2]));
        BlockPos requester = BlockPos.containing(deck(moon, spots(moon, 4, 8, 1907)[2]));
        put(moon, dock, ModDroneBlocks.DRONE_DOCK.get());
        put(moon, way, ModDroneBlocks.DRONE_WAYPOINT_REQUEST.get());
        put(moon, provider, ModDroneBlocks.DRONE_CRATE_PROVIDER.get());
        put(moon, requester, ModDroneBlocks.DRONE_CRATE_REQUESTER.get());
        ((Container) moon.getBlockEntity(dock)).setItem(0, ModEntityItems.drone.stack(
                com.hbm.items.tool.ItemDrone.EnumDroneType.REQUEST));
        ((Container) moon.getBlockEntity(provider)).setItem(0, new ItemStack(Items.DIAMOND, 5));
        TileEntityDroneRequester wants = (TileEntityDroneRequester) moon.getBlockEntity(requester);
        wants.setItem(0, new ItemStack(Items.DIAMOND));
        wants.nextMode(0);
        BlockPos node = ((TileEntityDroneWaypointRequest) moon.getBlockEntity(way)).nodePos();
        helper.succeedWhen(() -> {
            int got = wants.countItem(Items.DIAMOND) - 1;
            boolean home = ((Container) moon.getBlockEntity(dock)).hasAnyMatching(s -> !s.isEmpty());
            helper.assertTrue(got == 5 && home, "delivered " + got + ", drone home " + home + ", waypoint sees dock "
                    + RequestNetwork.hasPath(moon, node, dock.above()) + " provider "
                    + RequestNetwork.hasPath(moon, node, provider.above()) + " requester "
                    + RequestNetwork.hasPath(moon, node, requester.above()) + " nodes "
                    + RequestNetwork.localNodes(moon, way, 2).keySet() + " drones "
                    + moon.getEntitiesOfClass(EntityDroneBase.class, new net.minecraft.world.phys.AABB(way).inflate(40)));
            LogUtils.getLogger().info("empyrean: PASS courier drone delivered {} over the edge and docked", got);
        });
    }

    private static AbstractVehicle vehicle(ServerLevel moon, String id, Vec3 at) {
        BaseVehicleData data = CommonAssetsManager.vehicleDataManager()
                .getVehicleData(CombinedAssault.modLocation(id)).orElseThrow();
        AbstractVehicle v = data.construct(moon, at, 0, 0);
        v.setDisplayId(data.getVehicleId());
        moon.addFreshEntity(v);
        v.setEnergy(1.0e9f);
        return v;
    }

    private static AirDefense station(AbstractVehicle v, String part, AirDefense.FireMode fire) {
        AirDefense defence = ((WeaponUnit) v.getPartUnit(part).orElseThrow()).airDefense();
        defence.setMode(AirDefense.Mode.AUTO);
        defence.setSource(AirDefense.Source.ORGANIC);
        defence.setFireMode(fire);
        return defence;
    }

    /** A hostile missile hung {@code up} above a deck over the edge. */
    private static MissileEntity hung(ServerLevel moon, Vec3 there, int up) {
        MissileEntity m = EmpyreanTurretGameTests.pad(moon, there, (int) there.x + 300, (int) there.z);
        m.moveTo(there.x, DECK + up, there.z, 0, 0);
        m.setNoGravity(true);
        moon.addFreshEntity(m);
        return m;
    }

    private static void hold(MissileEntity m, Vec3 there, int up) {
        if (!m.isRemoved()) {
            m.moveTo(there.x, DECK + up, there.z, 0, 0);
            m.setDeltaMovement(Vec3.ZERO);
        }
    }

    private static String picture(ServerLevel moon, AirDefense defence) {
        return defence.state() + " " + ReconNet.picture(moon, defence.netId()).tracks().stream().map(t -> t.guess() + "/"
                + t.quality() + "/" + t.iff() + String.format("@%.0f,%.0f,%.0f", t.x(), t.y(), t.z())).toList();
    }

    /** The battery's own radar finds it, the round leaves toward it and gets there. */
    private static void battery(GameTestHelper helper, AirDefense.FireMode fire, int along) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 20, 150, along);
        Vec3 post = deck(moon, at[0]);
        BlockPos floor = BlockPos.containing(post).below();
        BlockPos.betweenClosed(floor.offset(-9, 0, -9), floor.offset(9, 0, 9))
                .forEach(p -> put(moon, p, Blocks.STONE));
        AbstractVehicle v = vehicle(moon, "mim104", post);
        Vec3 there = deck(moon, at[2]);
        MissileEntity threat = hung(moon, there, 60);
        MissileHolderUnit rack = (MissileHolderUnit) v.getPartUnit("canisters").orElseThrow();
        CompoundTag tag = rack.serializeNBT(moon.registryAccess());
        ListTag rounds = new ListTag();
        for (int i = 0; i < 4; i++) {
            CompoundTag round = (CompoundTag) new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation
                    .parse("wflib:missile_interceptor_hypersonic"))).save(moon.registryAccess());
            round.putByte("Slot", (byte) i);
            rounds.add(round);
        }
        tag.put("Rounds", rounds);
        rack.deserializeNBT(moon.registryAccess(), tag);
        AirDefense defence = station(v, "launcher", fire);
        MissileEntity[] shot = {null};
        double[] closest = {Double.MAX_VALUE};
        helper.onEachTick(() -> {
            hold(threat, there, 60);
            if (shot[0] == null) {
                shot[0] = moon.getEntitiesOfClass(MissileEntity.class, v.getBoundingBox().inflate(64),
                        m -> m.interceptor().isActive() && v.getUUID().equals(m.getControlId())).stream().findFirst()
                        .orElse(null);
            } else if (!shot[0].isRemoved()) {
                closest[0] = Math.min(closest[0], NtmSeams.seen(moon, shot[0].position(), threat.position())
                        .distanceTo(shot[0].position()));
            }
        });
        helper.succeedWhen(() -> {
            String state = fire + ": shot " + shot[0] + " closest " + closest[0] + " picture " + picture(moon, defence);
            helper.assertTrue(shot[0] != null && threat.getUUID().equals(shot[0].interceptor().lockTarget())
                    && shot[0].isRemoved() && closest[0] < 30, state);
            LogUtils.getLogger().info("empyrean: PASS MIM-104 over the edge, {}", state);
            v.discard();
            threat.discard();
        });
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 600)
    public static void caMissileBatteryCrossesCubeEdge(GameTestHelper helper) {
        battery(helper, AirDefense.FireMode.CLOSE, 2000);
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 600)
    public static void caMissileBatteryFiresEarlyOverCubeEdge(GameTestHelper helper) {
        battery(helper, AirDefense.FireMode.EARLY, 2600);
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 600)
    public static void caLaserBurnsOverCubeEdge(GameTestHelper helper) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 20, 60, 3200);
        AbstractVehicle v = vehicle(moon, "laser_emplacement", deck(moon, at[0]));
        Vec3 there = deck(moon, at[2]);
        MissileEntity threat = hung(moon, there, 40);
        float whole = threat.damage().getHealth();
        // WFLib's lasers are weak against missiles by design: a hundred ticks on target count
        AirDefense defence = station(v, "laser", AirDefense.FireMode.CLOSE);
        helper.onEachTick(() -> hold(threat, there, 40));
        helper.succeedWhen(() -> {
            float left = threat.isRemoved() ? 0 : threat.damage().getHealth();
            helper.assertTrue(left < whole - 0.05F, "laser: missile at " + left + " of " + whole + " picture "
                    + picture(moon, defence));
            LogUtils.getLogger().info("empyrean: PASS CA laser burnt a missile over the edge to {} of {}", left, whole);
            v.discard();
            threat.discard();
        });
    }

    /** What the gunner's lock sees over the edge. */
    @GameTest(template = "empty_80", batch = "empyrean")
    public static void gunnerLockReachesOverCubeEdge(GameTestHelper helper) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 20, 100, 3700);
        Vec3 eye = deck(moon, at[0]);
        Vec3 there = deck(moon, at[2]);
        MissileEntity threat = hung(moon, there, 30);
        helper.onEachTick(() -> hold(threat, there, 30));
        helper.succeedWhen(() -> {
            Vec3 look = NtmSeams.seen(moon, eye, threat.position()).subtract(eye);
            helper.assertTrue(InterceptBattery.lockCandidate(moon, eye, look, 300, Math.toRadians(3), e -> true)
                    == threat, "the gunner cannot lock it");
            helper.assertTrue(InterceptBattery.lockCandidate(moon, eye, look.scale(-1), 300, Math.toRadians(3),
                    e -> true) == null, "locked something behind");
            threat.discard();
            LogUtils.getLogger().info("empyrean: PASS lock over the edge");
        });
    }

    /** A missile flying off-world comes back into the world for a battery it nears from over the edge. */
    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 600)
    public static void simMissileWakesForListenerOverCubeEdge(GameTestHelper helper) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 20, 1000, 4300);
        Vec3 post = deck(moon, at[0]);
        UUID key = UUID.randomUUID();
        MissileListenerData.get(moon).register(key, new com.wf.wflib.missile.api.IMissileListener() {
            @Override
            public Vec3 listenerCenter() {
                return post;
            }

            @Override
            public double listenerRange() {
                return 300;
            }

            @Override
            public boolean listenerValid() {
                return true;
            }
        });
        MissileEntity m = EmpyreanTurretGameTests.pad(moon, at[2], (int) Math.floor(at[0].x) - 2000,
                (int) Math.floor(at[0].z));
        m.moveTo(at[2].x, 400, at[2].z, 0, 0);
        UUID id = m.getUUID();
        SimMissile sim = SimMissile.fromEntity(m);
        // toward the post's face, already unfolded into the frame it starts in
        Vec3 way = NtmSeams.seen(moon, at[2], at[0]).subtract(at[2]).multiply(1, 0, 1);
        sim.target = at[2].add(way.scale(3));
        sim.speed = 5;
        SimMissileManager.tier(moon).add(sim);
        helper.succeedWhen(() -> {
            SimMissile flying = SimMissileManager.find(moon, id);
            var back = moon.getEntity(id);
            helper.assertTrue(back != null, "still off-world at " + (flying == null ? null : flying.pos));
            double from = NtmSeams.distance(moon, post.x, post.z, back.getX(), back.getZ());
            boolean beyond = back.position().distanceTo(post) > 1000;
            helper.assertTrue(from > 200 && from < 700 && beyond, "came back " + from + " out, still over the edge "
                    + beyond);
            LogUtils.getLogger().info("empyrean: PASS sim missile came back {} from a listener over the edge", from);
            MissileListenerData.get(moon).deregister(key);
            back.discard();
        });
    }

    /** Both off-world: the interceptor goes the short way over the edge. */
    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 600)
    public static void simInterceptorCrossesCubeEdge(GameTestHelper helper) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 100, 1400, 5200);
        Vec3 high = new Vec3(at[2].x, 500, at[2].z);
        MissileEntity m = EmpyreanTurretGameTests.pad(moon, high, (int) high.x + 1, (int) high.z);
        m.moveTo(high.x, high.y, high.z, 0, 0);
        SimMissile target = SimMissile.fromEntity(m);
        Vec3 way = NtmSeams.seen(moon, at[2], at[0]).subtract(at[2]).multiply(1, 0, 1).normalize();
        target.target = high.add(way.scale(-20000));
        target.speed = 0.5;
        SimMissileManager.tier(moon).add(target);
        Vec3 from = new Vec3(at[0].x, 500, at[0].z);
        UUID shot = SimMissileManager.launchInterceptor(moon, from, target.id, 9, 1, 24000, UUID.randomUUID(), null);
        WFTelemetry fate = WFTelemetryService.open(target.id, moon.getGameTime());
        Vec3[] last = {from};
        helper.onEachTick(() -> {
            SimMissile s = SimMissileManager.find(moon, shot);
            last[0] = s == null ? last[0] : s.pos;
        });
        // WFLib stages the hit in the world some 100 ticks before they would meet
        helper.succeedWhen(() -> {
            var real = moon.getEntity(shot);
            // staged on one spot, in ground that is still loading they can meet before anyone sees them
            WFTelemetryEvent end = fate.latest();
            boolean hit = end != null && (end.type() == WFEventType.INTERCEPTED || end.type() == WFEventType.DETONATED);
            helper.assertTrue(real != null || hit, "interceptor still off-world, or lost, at " + last[0] + ", its target " + end);
            double met = (real != null ? real.position() : new Vec3(end.x(), end.y(), end.z())).distanceTo(high);
            helper.assertTrue(last[0].distanceTo(high) < 2000 && met < 700, "last off-world at " + last[0]
                    + ", staged " + met + " from its target");
            LogUtils.getLogger().info("empyrean: PASS off-world interceptor staged {} from its target over the edge, seen {}", met, real != null);
            moon.getEntitiesOfClass(MissileEntity.class, new net.minecraft.world.phys.AABB(high, high).inflate(800))
                    .forEach(MissileEntity::discard);
        });
    }

    /** Hills nobody has loaded lift a missile too, while it climbs. */
    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 200)
    public static void ntmPadMissileSurveysUnloadedGround(GameTestHelper helper) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3 at = spots(moon, 3000, 0, 7000)[0];
        Vec3 start = new Vec3(at.x, moon.getChunk(BlockPos.containing(at)).getHeight(
                net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(at.x),
                (int) Math.floor(at.z)) + 1, at.z);
        int x = (int) Math.floor(start.x) - 4000;
        int z = (int) Math.floor(start.z);
        int highest = 0;
        for (int d = 0; d <= 4000; d += 16) {
            highest = Math.max(highest, moon.getChunkSource().getGenerator().getBaseHeight(x + d, z,
                    net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, moon,
                    moon.getChunkSource().randomState()));
        }
        long began = System.nanoTime();
        MissileEntity missile = EmpyreanTurretGameTests.pad(moon, start, x, z);
        double took = (System.nanoTime() - began) / 1.0e6;
        int ground = highest;
        // from nothing: with NTM: Space the moon is its Mun, lower than any missile flies
        ((MissileFlightAccessor) (Object) missile.flight()).wfntm$cruiseAltitude(0);
        double before = missile.flight().getCruiseAltitude();
        helper.succeedWhen(() -> {
            double altitude = missile.flight().getCruiseAltitude();
            helper.assertTrue(altitude > before && altitude >= ground + 20, "cruise " + before + " -> " + altitude
                    + " over ground up to " + ground);
            LogUtils.getLogger().info("empyrean: PASS unloaded ground up to {} lifts the cruise from {} to {}, launch held up {} ms",
                    ground, before, altitude, took);
        });
    }

    /** Cliffs to the top of the world by the pad and by the target, and an edge between them. */
    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 2000)
    public static void ntmPadMissileClearsMountainsOverCubeEdge(GameTestHelper helper) {
        ServerLevel moon = EmpyreanGameTests.moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        Vec3[] at = spots(moon, 150, 450, 6000);
        Vec3 start = deck(moon, at[0]);
        Vec3 target = deck(moon, at[2]);
        EmpyreanTurretGameTests.cliff(moon, at[0], at[2]);
        EmpyreanTurretGameTests.cliff(moon, at[2], at[0]);
        long began = System.nanoTime();
        MissileEntity missile = EmpyreanTurretGameTests.pad(moon, start, (int) Math.floor(target.x),
                (int) Math.floor(target.z));
        double took = (System.nanoTime() - began) / 1.0e6;
        moon.addFreshEntity(missile);
        UUID id = missile.getUUID();
        double altitude = missile.flight().getCruiseAltitude();
        Vec3[] last = {start};
        double[] closest = {Double.MAX_VALUE};
        helper.succeedWhen(() -> {
            var e = moon.getEntity(id);
            SimMissile sim = SimMissileManager.find(moon, id);
            Vec3 p = e != null ? e.position() : sim != null ? sim.pos : null;
            last[0] = p == null ? last[0] : p;
            closest[0] = p == null ? closest[0] : Math.min(closest[0], p.distanceTo(target));
            helper.assertTrue(p == null, "pad missile still at " + p);
            double miss = closest[0];
            helper.assertTrue(miss < 12, "hit a mountain, closest " + miss + ", at " + last[0] + ", cruise " + altitude);
            LogUtils.getLogger().info("empyrean: PASS pad missile cleared mountains at {}, {} off, laid in {} ms",
                    altitude, miss, took);
        });
    }
}
