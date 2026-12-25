package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.satellite.Satellite;
import com.golem.spacemod.api.satellite.Satellites;
import com.golem.spacemod.api.satellite.TransferOrbit;
import com.golem.spacemod.planet.math.CubeFace;
import com.golem.spacemod.planet.world.FaceLayout;
import com.golem.spacemod.planet.world.PlanetLevels;
import com.golem.spacemod.space.SpaceTime;
import com.hbm.api.environment.Environment;
import com.mojang.logging.LogUtils;
import com.golem.spacemod.space.SpaceLevels;
import com.golem.spacemod.space.StarHeat;
import com.golem.spacemod.space.Universe;
import com.ntmspace.orbit.Propulsion;
import com.ntmspace.registry.StationBlocks;
import com.ntmspace.world.SolarSystem;
import com.ntmspace.entity.rocket.EntityRideableRocket;
import com.ntmspace.rocket.DriveBody;
import com.ntmspace.rocket.ItemCustomRocket;
import com.ntmspace.rocket.ItemVOTVdrive;
import com.ntmspace.rocket.RocketParts;
import com.ntmspace.rocket.RocketStruct;
import com.ntmspace.orbit.Orbit;
import com.ntmspace.orbit.OrbitalStation;
import com.ntmspace.orbit.StationData;
import com.ntmspace.registry.RocketItems;
import com.ntmspace.tileentity.station.TileEntityOrbitalStationComputer;
import com.ntmspace.world.SpaceDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/** The Mun tests of {@link SpaceGameTests}, apart from it: their signatures only load with both mods present. */
final class MunChecks {
    private MunChecks() {
    }

    /** The Mun's ground meets itself over every edge of a face, and has its seas, craters, caves and ores. */
    static void munGround(GameTestHelper helper, ServerLevel mun) {
        helper.assertTrue(mun.getServer().getPackRepository().getPack("mod/wfntm:planets").location().knownPackInfo().isEmpty(),
                "clients are sent the Mun, not left to look for it in their own packs");
        FaceLayout layout = PlanetLevels.geometry(mun).layout();
        int n = layout.faceSize();
        int worst = 0;
        for (CubeFace face : CubeFace.values()) {
            for (int along = 1000; along < n - 1000; along += 617) {
                for (int[] step : new int[][]{{0, along, -1, 0}, {n - 1, along, 1, 0}, {along, 0, 0, -1}, {along, n - 1, 0, 1}}) {
                    int x = layout.worldX(face, step[0]);
                    int z = layout.worldZ(face, step[1]);
                    FaceLayout.Location over = layout.locate(x + step[2], z - step[3]);
                    worst = Math.max(worst, Math.abs(ground(mun, x, z)
                            - ground(mun, layout.worldX(over.source(), over.si()), layout.worldZ(over.source(), over.sj()))));
                }
            }
        }
        helper.assertTrue(worst <= 3, "a step of " + worst + " blocks at an edge");

        long world = SphereCraters.world(mun.getChunkSource().randomState());
        for (int i = 0; i < 10_000; i++) {
            var here = SphereCraters.point(PlanetLevels.geometry(mun), layout.worldX(CubeFace.POS_Y, i * 37 % n), layout.worldZ(CubeFace.POS_Y, i * 1009 % n));
            var seen = SphereCraters.near(PlanetLevels.geometry(mun), world, 15, 8, 64, here, 0);
            var wide = SphereCraters.near(PlanetLevels.geometry(mun), world, 15, 8, 64, here, 200);
            wide.removeIf(c -> c.centre().distanceTo(here) >= c.radius());
            helper.assertTrue(seen.size() == wide.size(), "craters missed: " + seen + " of " + wide);
        }

        int sea = 0;
        int craters = 0;
        for (CubeFace face : CubeFace.values()) {
            for (int i = 0; i < 1024; i++) {
                int y = ground(mun, layout.worldX(face, (i % 32 * 2 + 1) * n / 64), layout.worldZ(face, (i / 32 * 2 + 1) * n / 64));
                sea += y == 64 ? 1 : 0;
                craters += y < 60 ? 1 : 0;
            }
        }
        int air = 0;
        Map<String, Integer> blocks = new TreeMap<>();
        for (int chunk = 0; chunk < 12; chunk++) {
            // along an edge, where decorating must not fail either
            var at = mun.getChunk(layout.worldX(CubeFace.POS_Y, n - 1) >> 4, chunk);
            for (BlockPos pos : BlockPos.betweenClosed(at.getPos().getBlockAt(0, 0, 0), at.getPos().getBlockAt(15, 100, 15))) {
                var state = at.getBlockState(pos);
                air += state.isAir() && pos.getY() < 45 ? 1 : 0;
                blocks.merge(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(), 1, Integer::sum);
            }
        }
        LogUtils.getLogger().info("mun: edge step {}, sea {} and craters {} of 6144 columns, cave air {}, {}", worst, sea,
                craters, air, blocks);
        helper.assertTrue(sea > 900 && sea < 2800, "seas: " + sea);
        helper.assertTrue(craters > 60, "craters: " + craters);
        helper.assertTrue(air > 0, "no caves");
        helper.assertTrue(blocks.keySet().stream().filter(id -> id.contains("ore")).count() > 5, "ores: " + blocks.keySet());

        helper.assertTrue(mun.getTimeOfDay(0) == mun.dimensionType().timeOfDay(mun.getDayTime()), "one clock");
        long day = SpaceTime.dayTime(SpaceDimensions.MUN.location(), 50_000);
        helper.assertTrue(day != 50_000, "the Mun has a day of its own");
        LogUtils.getLogger().info("empyrean: PASS mun ground");
        helper.succeed();
    }

    private static int ground(ServerLevel level, int x, int z) {
        return level.getChunkSource().getGenerator().getBaseHeight(x, z,
                net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, level, level.getChunkSource().randomState());
    }

    static void munLandings(GameTestHelper helper, ServerLevel mun) {
        FaceLayout layout = PlanetLevels.geometry(mun).layout();
        for (int i = 0; i < 2000; i++) {
            ItemStack drive = new ItemStack(RocketItems.drive(DriveBody.MUN));
            var rolled = ItemVOTVdrive.getApproximateDestination(drive, helper.getLevel().getRandom());
            helper.assertTrue(layout.onFace(rolled.x - 128, rolled.z - 128) && layout.onFace(rolled.x + 128, rolled.z + 128),
                    "rolled " + rolled.x + ", " + rolled.z);
        }
        ItemStack old = new ItemStack(RocketItems.drive(DriveBody.MUN));
        ItemVOTVdrive.setCoordinates(old, 13_000, 100);
        var moved = ItemVOTVdrive.getDestination(old);
        helper.assertTrue(layout.onFace(moved.x, moved.z) && moved.z == 100, "a gap lands at " + moved.x + ", " + moved.z);
        ItemVOTVdrive.setCoordinates(old, 20_000, 100);
        moved = ItemVOTVdrive.getDestination(old);
        helper.assertTrue(moved.x == 20_000 && moved.z == 100, "another face stays where it is");
        LogUtils.getLogger().info("empyrean: PASS mun landings");
        helper.succeed();
    }

    /** A crewed rocket flies from Earth to another face of the Mun and home again. Only its climbs are cut short. */
    static void munRoundTrip(GameTestHelper helper, ServerLevel mun) {
        ServerLevel earth = mun.getServer().getLevel(Level.OVERWORLD);
        FaceLayout layout = PlanetLevels.geometry(mun).layout();
        BlockPos there = new BlockPos(layout.worldX(CubeFace.POS_X, 9000), 0, layout.worldZ(CubeFace.POS_X, 700));
        EntityRideableRocket rocket = rocket(earth, 8.5, 8.5);
        LivingEntity pilot = EntityType.ARMOR_STAND.create(earth);
        pilot.setPos(8.5, 890, 8.5);
        UUID id = rocket.getUUID();
        Set<GlobalPos> forced = new HashSet<>();
        loadAt(forced, earth, new BlockPos(8, 0, 8));
        loadAt(forced, mun, there);
        loadAt(forced, earth, new BlockPos(300, 0, 300));
        boolean[] home = {false};
        EntityRideableRocket[] last = {rocket};
        helper.runAfterDelay(20, () -> {
            clear(mun, there);
            earth.addFreshEntity(pilot);
            earth.addFreshEntity(rocket);
            pilot.startRiding(rocket, true);
            launch(rocket, DriveBody.MUN, there);
        });
        helper.onEachTick(() -> {
            if (helper.getTick() < 21) {
                return;
            }
            EntityRideableRocket now = flying(mun.getServer(), id, last);
            if (now == null) {
                return;
            }
            ServerLevel level = (ServerLevel) now.level();
            loadAt(forced, level, now.blockPosition());
            if (now.getState() != EntityRideableRocket.RocketState.LANDED) {
                return;
            }
            int floor = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, now.getBlockX(), now.getBlockZ());
            helper.assertTrue(now.isVehicle() && Math.abs(now.getY() - floor) < 1, "landed with its pilot at " + now.position()
                    + " in " + level.dimension().location() + ", ground " + floor);
            LogUtils.getLogger().info("mun: landed at {} in {} on tick {}", now.blockPosition(), level.dimension().location(), helper.getTick());
            if (!home[0]) {
                home[0] = true;
                helper.assertTrue(level == mun && now.getBlockX() == there.getX() && now.getBlockZ() == there.getZ(), "on the Mun where it was sent");
                now.setPos(now.getX(), 890, now.getZ());
                launch(now, DriveBody.KERBIN, new BlockPos(300, 0, 300));
                return;
            }
            helper.assertTrue(level == earth, "home on Earth");
            now.getPassengers().forEach(Entity::discard);
            now.discard();
            forced.forEach(at -> mun.getServer().getLevel(at.dimension()).setChunkForced(at.pos().getX(), at.pos().getZ(), false));
            LogUtils.getLogger().info("empyrean: PASS mun round trip");
            helper.succeed();
        });
    }

    /** One crewed rocket from Earth to every other planet, all at once: each lands on the ground it was sent to. */
    static void planetFlights(GameTestHelper helper, List<String> planets) {
        ServerLevel earth = helper.getLevel().getServer().getLevel(Level.OVERWORLD);
        Set<GlobalPos> forced = new HashSet<>();
        Map<String, UUID> flying = new TreeMap<>();
        Map<String, BlockPos> targets = new HashMap<>();
        List<EntityRideableRocket> rockets = new ArrayList<>();
        Map<UUID, Way> ways = new HashMap<>();
        for (int i = 0; i < planets.size(); i++) {
            String planet = planets.get(i);
            ServerLevel to = PlanetChecks.level(helper, planet);
            FaceLayout layout = PlanetLevels.geometry(to).layout();
            // on dry land: Space's rockets tip over in a sea
            int along = 700;
            while (!to.getChunk(layout.worldX(CubeFace.NEG_Z, layout.faceSize() / 3) >> 4, layout.worldZ(CubeFace.NEG_Z, along) >> 4)
                    .getFluidState(to.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, new BlockPos(
                            layout.worldX(CubeFace.NEG_Z, layout.faceSize() / 3), 0, layout.worldZ(CubeFace.NEG_Z, along))).below()).isEmpty()) {
                along += 64;
            }
            BlockPos there = new BlockPos(layout.worldX(CubeFace.NEG_Z, layout.faceSize() / 3), 0, layout.worldZ(CubeFace.NEG_Z, along));
            targets.put(planet, there);
            double x = 8.5 + 64 * i;
            loadAt(forced, earth, BlockPos.containing(x, 0, 8));
            loadAt(forced, to, there);
            helper.runAfterDelay(20, () -> {
                clear(to, there);
                EntityRideableRocket rocket = rocket(earth, x, 8.5);
                LivingEntity pilot = EntityType.ARMOR_STAND.create(earth);
                pilot.setPos(x, 890, 8.5);
                earth.addFreshEntity(pilot);
                earth.addFreshEntity(rocket);
                pilot.startRiding(rocket, true);
                launch(rocket, DriveBody.valueOf(planet.toUpperCase(java.util.Locale.ROOT)), there);
                flying.put(planet, rocket.getUUID());
                rockets.add(rocket);
            });
        }
        helper.onEachTick(() -> {
            if (helper.getTick() < 21) {
                return;
            }
            for (EntityRideableRocket rocket : rockets) {
                if (!rocket.isRemoved()) {
                    ways.computeIfAbsent(rocket.getUUID(), id -> new Way(planets.get(rockets.indexOf(rocket)))).step(helper, rocket.level(), rocket.position());
                    loadAt(forced, (ServerLevel) rocket.level(), rocket.blockPosition());
                }
            }
            flying.entrySet().removeIf(flight -> {
                String planet = flight.getKey();
                ServerLevel level = PlanetChecks.level(helper, planet);
                if (!(level.getEntity(flight.getValue()) instanceof EntityRideableRocket now)
                        || now.getState() != EntityRideableRocket.RocketState.LANDED) {
                    return false;
                }
                int floor = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, now.getBlockX(), now.getBlockZ());
                BlockPos there = targets.get(planet);
                helper.assertTrue(now.isVehicle() && Math.abs(now.getY() - floor) < 1.01 && now.getBlockX() == there.getX()
                        && now.getBlockZ() == there.getZ(), planet + ": landed at " + now.position() + ", ground " + floor + ", sent to " + there);
                LogUtils.getLogger().info("planets: landed at {} on {} on tick {}", now.blockPosition(), planet, helper.getTick());
                now.getPassengers().forEach(Entity::discard);
                now.discard();
                return true;
            });
            if (flying.isEmpty()) {
                forced.forEach(at -> earth.getServer().getLevel(at.dimension()).setChunkForced(at.pos().getX(), at.pos().getZ(), false));
                LogUtils.getLogger().info("empyrean: PASS planet flights");
                helper.succeed();
            }
        });
    }

    /** Follows something from one body to another: from tick to tick its distance to both changes by little, so it never jumps. */
    private static final class Way {
        private final int[] ends;
        private double[] last;
        private Level level;

        Way(String planet) {
            ends = new int[]{RocketFlight.body(SolarSystem.body("kerbin")).index(), RocketFlight.body(SolarSystem.body(planet)).index()};
        }

        void step(GameTestHelper helper, Level now, Vec3 at) {
            var motion = com.golem.spacemod.api.space.Places.motion(now, at);
            helper.assertTrue(motion != null, "nowhere: " + at + " in " + now.dimension().location());
            step(helper, now, com.golem.spacemod.api.ApiMath.toMod(motion.position()), now == level ? 0.05 : 0.005);
            level = now;
        }

        void step(GameTestHelper helper, Level now, com.golem.spacemod.planet.math.Vec3 universe, double most) {
            var states = com.golem.spacemod.api.space.Bodies.states(now);
            double[] far = new double[ends.length];
            for (int i = 0; i < far.length; i++) {
                far[i] = universe.sub(states[ends[i]].position()).length();
                helper.assertTrue(last == null || Math.abs(far[i] / last[i] - 1) < most, "a jump by " + Universe.server().entry(ends[i]).id() + " in " + now.dimension().location() + ": " + (last == null ? 0 : last[i]) + " to " + far[i]);
            }
            last = far;
        }
    }

    /** An engine out of fuel, which notes what it was asked for, m/s. */
    private record DryEngine(BlockEntity getBlockEntity, double[] asked) implements Propulsion {
        @Override
        public boolean canPerformBurn(int shipMass, double deltaV) {
            asked[0] = deltaV;
            return false;
        }

        @Override
        public void addErrors(List<Component> errors) {
        }

        @Override
        public float getThrust() {
            return 1;
        }

        @Override
        public int startBurn() {
            return 0;
        }

        @Override
        public int endBurn() {
            return 0;
        }
    }

    /** Runs {@code go} once the station has its engine and core: their chunks may take a while. */
    private static void whenPowered(GameTestHelper helper, OrbitalStation station, boolean[] started, Runnable go) {
        helper.onEachTick(() -> {
            if (!started[0] && helper.getTick() > 40 && !station.engines().isEmpty() && station.getPort() != null) {
                go.run();
                started[0] = true;
            }
        });
    }

    /**
     * A station with an engine from Earth to Duna: its satellite makes the trip without a jump, somebody who leaves it on
     * the way can come back in, one who stays out arrives as well, and it ends up over Duna.
     */
    static void stationMove(GameTestHelper helper, ServerLevel earth) {
        var server = earth.getServer();
        ServerLevel orbit = server.getLevel(Orbit.ORBIT);
        ServerLevel space = server.getLevel(SpaceLevels.SPACE);
        int square = 11;
        OrbitalStation.addStation(server, square, square, SolarSystem.body("kerbin"));
        OrbitalStation station = OrbitalStation.getStation(server, square, square);
        int middle = square * OrbitalStation.STATION_SIZE + OrbitalStation.STATION_SIZE / 2;
        BlockPos engine = new BlockPos(middle + 8, 128, middle);
        Set<GlobalPos> forced = new HashSet<>();
        loadAt(forced, orbit, new BlockPos(middle, 0, middle));
        loadAt(forced, orbit, engine);
        loadAt(forced, space, BlockPos.ZERO);
        SpaceStations.sync(server);
        ServerPlayer walker = join(earth, "walker" + earth.random.nextInt(1_000_000));
        ServerPlayer stray = join(earth, "stray" + earth.random.nextInt(1_000_000));
        Way way = new Way("duna");
        int[] step = {0};
        int[] longest = {0};
        int[] rest = {0};
        boolean[] started = {false};
        helper.runAfterDelay(20, () -> {
            OrbitalStation.spawn(orbit, middle, middle);
            orbit.setBlockAndUpdate(engine, StationBlocks.PROPULSION_CREATIVE.get().defaultBlockState());
        });
        whenPowered(helper, station, started, () -> {
            // one that failed may have left it anywhere
            station.setState(OrbitalStation.StationState.ORBIT, 0);
            OrbitalStation.addStation(server, square, square, SolarSystem.body("kerbin"));
            SpaceStations.sync(server);
            station.travelTo(orbit, SolarSystem.body("duna"));
            helper.assertTrue(station.state == OrbitalStation.StationState.LEAVING, "under way with one engine, not " + station.state);
        });
        helper.onEachTick(() -> {
            if (!started[0]) {
                return;
            }
            for (ServerPlayer player : List.of(walker, stray)) {
                // what the connection does for a real one
                player.hasChangedDimension();
                if (!player.isRemoved()) {
                    player.serverLevel().getChunkSource().move(player);
                }
            }
            var shown = SpaceStations.shown(station);
            helper.assertTrue(shown != null, "always shown");
            var fix = Satellites.server(server).fix(shown);
            way.step(helper, orbit, fix.position(), 50.0 / Math.max(500, station.maxStateTimer));
            if (step[0] == 0 && station.state == OrbitalStation.StationState.TRANSFER && station.stateTimer > station.maxStateTimer / 2) {
                longest[0] = station.maxStateTimer;
                helper.assertTrue(shown.orbit() instanceof TransferOrbit, "on a trip");
                helper.assertTrue(SpaceStations.leave(walker, station) && SpaceStations.leave(stray, station), "out beside it");
                step[0] = 1;
            } else if (step[0] == 1 && walker.level() == space) {
                var beside = Satellites.server(server).context(shown).fix().position();
                double far = com.golem.spacemod.api.ApiMath.toMod(com.golem.spacemod.api.space.Places.motion(space, walker.position()).position())
                        .sub(beside).length();
                helper.assertTrue(far < 70, "beside it under way, not " + far);
                walker.setPos(SpaceStations.place(station));
                step[0] = 2;
            } else if (step[0] == 2 && walker.level() == orbit) {
                step[0] = 3;
            } else if (step[0] == 3 && station.state == OrbitalStation.StationState.ORBIT) {
                helper.assertTrue(station.orbiting == SolarSystem.body("duna"), "over Duna, by Space");
                SpaceStations.sync(server);
                shown = SpaceStations.shown(station);
                helper.assertTrue(shown.orbit() instanceof StationOrbit && shown.body().equals(RocketFlight.body(station.orbiting).key()), "over Duna");
                step[0] = 4;
            } else if (step[0] == 4 && ++rest[0] == 5) {
                var by = com.golem.spacemod.api.space.Places.overBody(space, stray.position());
                helper.assertTrue(stray.level() == space && by != null && by.body().key().equals(shown.body()) && by.height() < 10_000,
                        "who stayed out is left by Duna, not at " + stray.position() + " in " + stray.level().dimension().location());
                server.getPlayerList().remove(walker);
                server.getPlayerList().remove(stray);
                orbit.removeBlock(engine, false);
                station.hasStation = false;
                StationData.get(server).removeStation(station);
                SpaceStations.sync(server);
                forced.forEach(at -> server.getLevel(at.dimension()).setChunkForced(at.pos().getX(), at.pos().getZ(), false));
                LogUtils.getLogger().info("empyrean: PASS station move, {} ticks under way", longest[0]);
                helper.succeed();
            }
        });
    }

    /**
     * A station's computer sends it to the sun: it hangs over it out of the heat, its panels have light, who drifts off is
     * beside it in the sun's space, and it can go back to a planet. Nearer the sun they burn, but not with something against fire.
     */
    static void stationToSun(GameTestHelper helper, ServerLevel earth) {
        var server = earth.getServer();
        ServerLevel orbit = server.getLevel(Orbit.ORBIT);
        ServerLevel space = server.getLevel(SpaceLevels.SPACE);
        int square = 15;
        OrbitalStation.addStation(server, square, square, SolarSystem.body("kerbin"));
        OrbitalStation station = OrbitalStation.getStation(server, square, square);
        int middle = square * OrbitalStation.STATION_SIZE + OrbitalStation.STATION_SIZE / 2;
        BlockPos engine = new BlockPos(middle + 8, 128, middle);
        BlockPos desk = new BlockPos(middle + 8, 128, middle + 8);
        Set<GlobalPos> forced = new HashSet<>();
        loadAt(forced, orbit, new BlockPos(middle, 0, middle));
        loadAt(forced, orbit, engine);
        loadAt(forced, space, BlockPos.ZERO);
        SpaceStations.sync(server);
        ServerPlayer walker = join(earth, "icarus" + earth.random.nextInt(1_000_000));
        int[] step = {0};
        int[] wait = {0};
        boolean[] started = {false};
        helper.runAfterDelay(20, () -> {
            OrbitalStation.spawn(orbit, middle, middle);
            orbit.setBlockAndUpdate(engine, StationBlocks.PROPULSION_CREATIVE.get().defaultBlockState());
            orbit.setBlockAndUpdate(desk, StationBlocks.ORBITAL_STATION_COMPUTER.get().defaultBlockState());
        });
        whenPowered(helper, station, started, () -> {
            station.setState(OrbitalStation.StationState.ORBIT, 0);
            SpaceStations.sync(server);
            DryEngine dry = new DryEngine(orbit.getBlockEntity(engine), new double[1]);
            OrbitalStation.addPropulsion(dry);
            CompoundTag order = new CompoundTag();
            order.putBoolean(SpaceStations.TO_SUN, true);
            var computer = (TileEntityOrbitalStationComputer) orbit.getBlockEntity(desk);
            computer.receiveControl(order);
            helper.assertTrue(station.state == OrbitalStation.StationState.ORBIT && dry.asked()[0] > 5000 && dry.asked()[0] < 9000,
                    "too little fuel, no trip: asked for " + dry.asked()[0]);
            OrbitalStation.removePropulsion(dry);
            computer.receiveControl(order);
            helper.assertTrue(station.state == OrbitalStation.StationState.LEAVING && station.target == Sun.BODY, "off to the sun");
        });
        helper.onEachTick(() -> {
            if (!started[0]) {
                return;
            }
            walker.hasChangedDimension();
            if (!walker.isRemoved()) {
                walker.serverLevel().getChunkSource().move(walker);
                walker.doTick();
            }
            var shown = SpaceStations.shown(station);
            var sun = RocketFlight.body(Sun.BODY);
            if (step[0] == 0 && station.state == OrbitalStation.StationState.TRANSFER && shown.orbit() instanceof TransferOrbit trip) {
                helper.assertTrue(trip.to().body().equals(sun.key()), "to the sun");
                helper.assertTrue(Float.isFinite(station.getSunPower(orbit.getGameTime())), "light on the way");
                step[0] = 1;
            } else if (step[0] == 1 && station.state == OrbitalStation.StationState.ORBIT) {
                SpaceStations.sync(server);
                shown = SpaceStations.shown(station);
                var fix = Satellites.server(server).fix(shown);
                helper.assertTrue(shown.body().equals(sun.key()) && Math.abs(fix.altitude() - Sun.HEIGHT * sun.radius()) < 1, "over the sun, " + fix.altitude());
                helper.assertTrue(Double.isFinite(shown.orbit().period(fix.context())), "a period");
                float light = station.getSunPower(orbit.getGameTime());
                helper.assertTrue(light > 1 && light == Sun.INNERMOST.getSunPower(), "bright and never eclipsed, not " + light);
                helper.assertTrue(SpaceStations.leave(walker, station), "out beside it");
                step[0] = 2;
            } else if (step[0] == 2 && walker.level() == space && ++wait[0] == 25) {
                var frame = frame(walker);
                helper.assertTrue(frame != null && frame.body().isStar() && !frame.near(), "in the sun's space");
                helper.assertTrue(walker.position().distanceTo(SpaceStations.place(station)) < 70, "beside the station");
                helper.assertTrue(!burned(walker), "not hot there");
                walker.setGameMode(GameType.SURVIVAL);
                walker.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 1000));
                walker.setPos(RocketFlight.centre(sun).add(0, 1.1 * sun.radius(), 0));
                step[0] = 3;
            } else if (step[0] == 3 && ++wait[0] == 50) {
                helper.assertTrue(!burned(walker), "kept from the heat");
                walker.removeAllEffects();
                step[0] = 4;
            } else if (step[0] == 4 && burned(walker)) {
                station.travelTo(orbit, SolarSystem.body("duna"));
                helper.assertTrue(station.state == OrbitalStation.StationState.LEAVING && !SpaceStations.toSun(orbit, station), "and away again");
                step[0] = 5;
                server.getPlayerList().remove(walker);
                orbit.removeBlock(engine, false);
                orbit.removeBlock(desk, false);
                station.hasStation = false;
                StationData.get(server).removeStation(station);
                SpaceStations.sync(server);
                forced.forEach(at -> server.getLevel(at.dimension()).setChunkForced(at.pos().getX(), at.pos().getZ(), false));
                LogUtils.getLogger().info("empyrean: PASS station to the sun");
                helper.succeed();
            }
        });
    }

    private static boolean burned(ServerPlayer player) {
        return player.getLastDamageSource() != null && player.getLastDamageSource().is(StarHeat.DAMAGE);
    }

    private static SpaceLevels.Frame frame(ServerPlayer player) {
        return SpaceLevels.frameAt(Universe.server(), player.getX(), player.getY(), player.getZ());
    }

    /**
     * A station moves 15 degrees round Earth without a jump, and a rocket sent off meanwhile docks at it where it is by then.
     * Nobody floats into it on the way. It stays at its new place when it is saved, without engines and over another body.
     */
    static void stationSail(GameTestHelper helper, ServerLevel earth) {
        var server = earth.getServer();
        ServerLevel orbit = server.getLevel(Orbit.ORBIT);
        ServerLevel space = server.getLevel(SpaceLevels.SPACE);
        int square = 13;
        OrbitalStation.addStation(server, square, square, SolarSystem.body("kerbin"));
        OrbitalStation station = OrbitalStation.getStation(server, square, square);
        int middle = square * OrbitalStation.STATION_SIZE + OrbitalStation.STATION_SIZE / 2;
        BlockPos engine = new BlockPos(middle + 8, 128, middle);
        Set<GlobalPos> forced = new HashSet<>();
        loadAt(forced, orbit, new BlockPos(middle, 0, middle));
        loadAt(forced, orbit, engine);
        loadAt(forced, space, BlockPos.ZERO);
        loadAt(forced, earth, new BlockPos(8, 0, 8));
        SpaceStations.sync(server);
        ServerPlayer walker = join(earth, "sailor" + earth.random.nextInt(1_000_000));
        EntityRideableRocket rocket = rocket(earth, 8.5, 8.5);
        UUID id = rocket.getUUID();
        EntityRideableRocket[] last = {rocket};
        double turn = Math.toRadians(15);
        double[] goal = {0};
        double[] missed = {Double.MAX_VALUE};
        double[] before = {Double.NaN, 0};
        boolean[] arrived = {false};
        int[] step = {0};
        boolean[] started = {false};
        helper.runAfterDelay(20, () -> {
            OrbitalStation.spawn(orbit, middle, middle);
            orbit.setBlockAndUpdate(engine, StationBlocks.PROPULSION_CREATIVE.get().defaultBlockState());
        });
        whenPowered(helper, station, started, () -> {
            station.setState(OrbitalStation.StationState.ORBIT, 0);
            SpaceStations.sync(server);
            StationOrbit held = (StationOrbit) SpaceStations.shown(station).orbit();
            goal[0] = held.longitude() + turn;
            helper.assertTrue(!SpaceStations.move(orbit, station, Double.NaN) && !SpaceStations.move(orbit, station, held.longitude()), "nowhere to go");
            helper.assertTrue(SpaceStations.move(orbit, station, goal[0]), "under way");
            helper.assertTrue(!SpaceStations.move(orbit, station, 0), "one move at a time");
            // it keeps going with nobody there
            forced.removeIf(p -> {
                if (p.dimension() == Orbit.ORBIT) {
                    orbit.setChunkForced(p.pos().getX(), p.pos().getZ(), false);
                }
                return p.dimension() == Orbit.ORBIT;
            });
            earth.addFreshEntity(rocket);
            LivingEntity rider = EntityType.ARMOR_STAND.create(earth);
            rider.setPos(8.5, 890, 8.5);
            earth.addFreshEntity(rider);
            helper.assertTrue(rider.startRiding(rocket), "aboard");
            launch(rocket, DriveBody.ORBIT, new BlockPos(square, 0, square));
        });
        helper.onEachTick(() -> {
            if (!started[0] || step[0] == 9) {
                return;
            }
            walker.hasChangedDimension();
            walker.serverLevel().getChunkSource().move(walker);
            var satellites = Satellites.server(server);
            var shown = SpaceStations.shown(station);
            StationOrbit now = (StationOrbit) shown.orbit();
            double at = now.longitude(satellites.tick());
            double fastest = 1.5 * turn / StationOrbit.ticks(turn);
            // the clock may be put right by some ticks
            helper.assertTrue(Double.isNaN(before[0]) || Math.abs(StationOrbit.turn(before[0], at)) < fastest * 25, "jumps from " + before[0] + " to " + at);
            before[0] = at;
            EntityRideableRocket flying = flying(server, id, last);
            if (flying != null) {
                loadAt(forced, (ServerLevel) flying.level(), flying.blockPosition());
                if (flying.level() == space) {
                    for (var trip : satellites.all()) {
                        if (trip.typeId().equals(RocketFlight.TYPE) && trip.name().equals("Rocket of " + flying.getFirstPassenger().getName().getString())) {
                            missed[0] = Math.min(missed[0], satellites.fix(trip).distanceTo(satellites.fix(shown)));
                        }
                    }
                } else if (flying.level() == orbit && now.moving() && !arrived[0]) {
                    arrived[0] = true;
                } else if (flying.level() == orbit && flying.getState() == EntityRideableRocket.RocketState.LANDED && step[0] > 0) {
                    before[1] = 1;
                }
            }
            if (now.moving() && step[0] == 0 && station.stateTimer > station.maxStateTimer / 3) {
                var fix = satellites.fix(shown);
                double speed = fix.groundSpeed();
                double tick = satellites.tick();
                double path = StationOrbit.turn(now.longitude(tick - 1), now.longitude(tick + 1)) / 2 * now.periapsis(fix.context());
                helper.assertTrue(path > 1 && Math.abs(speed - path) < 0.01 * path, "its speed is that of its path, " + path + ", not " + speed);
                helper.assertTrue(SpaceStations.leave(walker, station), "out beside it");
                step[0] = 1;
            } else if (step[0] == 1 && walker.level() == space) {
                walker.setPos(SpaceStations.place(station));
                step[0] = 2;
            } else if (step[0] == 2) {
                helper.assertTrue(walker.level() == space, "it takes in nobody on the way");
                if (station.state == OrbitalStation.StationState.ORBIT && before[1] == 1) {
                    helper.assertTrue(arrived[0], "the rocket got there while it moved");
                    helper.assertTrue(missed[0] < 100, "the rocket docks where the station is, not " + missed[0] + " off");
                    SpaceStations.sync(server);
                    now = (StationOrbit) shown.orbit();
                    helper.assertTrue(!now.moving() && Math.abs(StationOrbit.turn(now.longitude(), goal[0])) < 1e-6, "at its goal, not " + now);
                    var saved = Satellite.load(shown.save(false));
                    helper.assertTrue(saved != null && saved.orbit().equals(now) && saved.data().equals(shown.data()), "saved as it is");
                    DryEngine dry = new DryEngine(orbit.getBlockEntity(engine), new double[1]);
                    OrbitalStation.addPropulsion(dry);
                    helper.assertTrue(!SpaceStations.move(orbit, station, 0) && !station.errorsAt.isEmpty(), "too little fuel, no move");
                    double asked = now.deltaV(StationOrbit.turn(now.longitude(), 0), RocketFlight.body(station.orbiting).radius());
                    helper.assertTrue(asked > 10 && Math.abs(dry.asked()[0] - asked) < 0.01 * asked, "asked for " + dry.asked()[0] + " m/s, not " + asked);
                    OrbitalStation.removePropulsion(dry);
                    orbit.removeBlock(engine, false);
                    helper.assertTrue(!SpaceStations.move(orbit, station, 0), "no engine, no move");
                    SpaceStations.sync(server);
                    helper.assertTrue(shown.orbit().equals(now), "refused, it stays where it is");
                    OrbitalStation.addStation(server, square, square, SolarSystem.body("duna"));
                    SpaceStations.sync(server);
                    var there = SpaceStations.shown(station);
                    helper.assertTrue(there.body().equals(RocketFlight.body(SolarSystem.body("duna")).key())
                            && Math.abs(StationOrbit.turn(((StationOrbit) there.orbit()).longitude(), goal[0])) < 1e-6, "the same place over Duna");
                    step[0] = 9;
                    last[0].getPassengers().forEach(Entity::discard);
                    last[0].discard();
                    server.getPlayerList().remove(walker);
                    station.hasStation = false;
                    StationData.get(server).removeStation(station);
                    SpaceStations.sync(server);
                    forced.forEach(p -> server.getLevel(p.dimension()).setChunkForced(p.pos().getX(), p.pos().getZ(), false));
                    LogUtils.getLogger().info("empyrean: PASS station sail, {} ticks under way, rocket {} off", StationOrbit.ticks(turn), missed[0]);
                    helper.succeed();
                }
            }
        });
    }

    /**
     * Two aboard from Earth to a station and down again, through Empyrean's space both ways. On the way up the rocket is
     * saved and loaded again, as by a restart.
     */
    static void stationTrip(GameTestHelper helper, ServerLevel earth) {
        var server = earth.getServer();
        ServerLevel orbit = server.getLevel(Orbit.ORBIT);
        ServerLevel space = server.getLevel(SpaceLevels.SPACE);
        int square = 9;
        OrbitalStation.addStation(server, square, square, SolarSystem.body("kerbin"));
        OrbitalStation station = OrbitalStation.getStation(server, square, square);
        int stations = StationData.get(server).getStations().size();
        Set<GlobalPos> forced = new HashSet<>();
        BlockPos home = new BlockPos(300, 0, 300);
        loadAt(forced, earth, new BlockPos(8, 0, 8));
        loadAt(forced, earth, home);
        // a level without a player or a forced chunk falls asleep, and this crew are not players
        loadAt(forced, orbit, new BlockPos(square * OrbitalStation.STATION_SIZE + OrbitalStation.STATION_SIZE / 2, 0,
                square * OrbitalStation.STATION_SIZE + OrbitalStation.STATION_SIZE / 2));
        EntityRideableRocket rocket = rocket(earth, 8.5, 8.5);
        UUID id = rocket.getUUID();
        int[] leg = {0};
        EntityRideableRocket[] last = {rocket};
        double[] highest = {0};
        helper.runAfterDelay(40, () -> {
            clear(earth, home);
            // a rocket tips over in water
            BlockPos.betweenClosed(home.offset(-2, 0, -2), home.offset(2, 0, 2)).forEach(at -> earth.setBlockAndUpdate(
                    at.atY(earth.getHeight(Heightmap.Types.WORLD_SURFACE, at.getX(), at.getZ()) - 1), Blocks.STONE.defaultBlockState()));
            helper.assertTrue(SpaceStations.place(station) != null, "the station is a satellite");
            earth.addFreshEntity(rocket);
            for (int i = 0; i < 2; i++) {
                LivingEntity rider = EntityType.ARMOR_STAND.create(earth);
                rider.setPos(8.5, 890, 8.5);
                earth.addFreshEntity(rider);
                helper.assertTrue(rider.startRiding(rocket), "seat " + i);
            }
            helper.assertTrue(!EntityType.ARMOR_STAND.create(earth).startRiding(rocket), "two seats only");
            launch(rocket, DriveBody.ORBIT, new BlockPos(square, 0, square));
        });
        helper.onEachTick(() -> {
            EntityRideableRocket now = flying(server, id, last);
            if (now == null || helper.getTick() < 41) {
                return;
            }
            ServerLevel level = (ServerLevel) now.level();
            loadAt(forced, level, now.blockPosition());
            helper.assertTrue(now.getPassengers().size() == 2, "both aboard in " + level.dimension().location() + ": " + now.getPassengers());
            if (level == space) {
                var over = com.golem.spacemod.api.space.Places.overBody(level, now.position());
                helper.assertTrue(over.body().key().equals(Universe.server().home(Level.OVERWORLD).key()), "over Earth");
                highest[0] = Math.max(highest[0], over.height());
                if (leg[0] == 0 && now.getStateTimer() == 200) {
                    var saved = new net.minecraft.nbt.CompoundTag();
                    now.save(saved);
                    now.getPassengers().forEach(Entity::discard);
                    now.discard();
                    space.addFreshEntityWithPassengers(EntityType.loadEntityRecursive(saved, space, e -> e));
                    leg[0] = 1;
                }
            } else if (level == orbit && leg[0] == 1 && now.getState() == EntityRideableRocket.RocketState.LANDED) {
                LogUtils.getLogger().info("station: docked at {} on tick {}, highest {}", now.position(), helper.getTick(), highest[0]);
                helper.assertTrue(highest[0] > 5000, "flew through Empyrean's space");
                highest[0] = 0;
                leg[0] = 2;
                launch(now, DriveBody.KERBIN, home);
                now.setState(EntityRideableRocket.RocketState.UNDOCKING);
            } else if (level == earth && leg[0] == 2 && now.getState() == EntityRideableRocket.RocketState.LANDED) {
                LogUtils.getLogger().info("station: landed at {} on tick {}, highest {}", now.position(), helper.getTick(), highest[0]);
                helper.assertTrue(highest[0] > 5000 && now.getBlockX() == home.getX() && now.getBlockZ() == home.getZ(), "home where it was sent");
                helper.assertTrue(StationData.get(server).getStations().size() == stations, "no timer left over");
                now.getPassengers().forEach(Entity::discard);
                now.discard();
                station.hasStation = false;
                StationData.get(server).removeStation(station);
                SpaceStations.sync(server);
                helper.assertTrue(SpaceStations.place(station) == null, "a station that is gone leaves the sky");
                forced.forEach(at -> server.getLevel(at.dimension()).setChunkForced(at.pos().getX(), at.pos().getZ(), false));
                LogUtils.getLogger().info("empyrean: PASS station trip");
                helper.succeed();
            }
        });
    }

    /**
     * Two players off to Duna. A restart on the way puts both back in their seats; then one leaves the game, comes back
     * after the landing and stands beside the rocket.
     */
    static void crewTrip(GameTestHelper helper, ServerLevel duna) {
        ServerLevel earth = duna.getServer().overworld();
        ServerLevel space = duna.getServer().getLevel(SpaceLevels.SPACE);
        FaceLayout layout = PlanetLevels.geometry(duna).layout();
        BlockPos there = new BlockPos(layout.worldX(CubeFace.NEG_Z, 5000), 0, layout.worldZ(CubeFace.NEG_Z, 700));
        Set<GlobalPos> forced = new HashSet<>();
        loadAt(forced, earth, new BlockPos(8, 0, 8));
        loadAt(forced, duna, there);
        // new players each run: those of one that failed still have their seat in its rocket
        int run = earth.random.nextInt(1_000_000);
        ServerPlayer[] crew = {join(earth, "pilot" + run), join(earth, "guest" + run)};
        EntityRideableRocket rocket = rocket(earth, 8.5, 8.5);
        UUID id = rocket.getUUID();
        EntityRideableRocket[] last = {rocket};
        long[] left = {0};
        int[] step = {0};
        helper.runAfterDelay(40, () -> {
            clear(duna, there);
            earth.addFreshEntity(rocket);
            for (ServerPlayer player : crew) {
                player.teleportTo(earth, 8.5, 890, 8.5, 0, 0);
                helper.assertTrue(player.startRiding(rocket), "a seat for " + player.getScoreboardName());
            }
            launch(rocket, DriveBody.DUNA, there);
        });
        helper.onEachTick(() -> {
            if (helper.getTick() < 41) {
                return;
            }
            for (ServerPlayer player : crew) {
                // what the connection does for a real one
                player.hasChangedDimension();
                if (!player.isRemoved()) {
                    player.serverLevel().getChunkSource().move(player);
                }
            }
            EntityRideableRocket now = flying(earth.getServer(), id, last);
            if (step[0] == 0 && now != null && now.level() == space && now.getStateTimer() == 100) {
                helper.assertTrue(now.getPassengers().size() == 2, "both aboard in space");
                earth.getServer().getPlayerList().remove(crew[0]);
                // as a server that stops saves it: the rocket with its chunk, not with the last player
                crew[1].stopRiding();
                earth.getServer().getPlayerList().remove(crew[1]);
                left[0] = helper.getTick();
                step[0] = 1;
            } else if (step[0] == 1 && helper.getTick() == left[0] + 400) {
                helper.assertTrue(now == null || now.level() == space, "it waits for its crew on the way, not at " + now);
                crew[0] = join(earth, "pilot" + run);
                crew[1] = join(earth, "guest" + run);
                left[0] = helper.getTick();
                step[0] = 2;
            } else if (step[0] == 2 && helper.getTick() == left[0] + 150) {
                for (ServerPlayer player : crew) {
                    helper.assertTrue(now != null && player.getVehicle() == now && now.level() == space, "back in the seat: "
                            + player.getVehicle() + " in " + player.level().dimension().location() + " at " + player.position());
                }
                earth.getServer().getPlayerList().remove(crew[1]);
                step[0] = 3;
            } else if (step[0] == 3 && now != null && now.getState() == EntityRideableRocket.RocketState.LANDED) {
                helper.assertTrue(now.level() == duna && crew[0].getVehicle() == now, "landed on Duna with its pilot");
                crew[1] = join(earth, "guest" + run);
                left[0] = helper.getTick();
                step[0] = 4;
            } else if (step[0] == 4 && helper.getTick() == left[0] + 20) {
                helper.assertTrue(now != null && crew[1].level() == duna && crew[1].distanceTo(now) < 6, "the other one beside the rocket: "
                        + crew[1].level().dimension().location() + " at " + crew[1].position());
                for (ServerPlayer player : crew) {
                    earth.getServer().getPlayerList().remove(player);
                }
                now.discard();
                forced.forEach(at -> earth.getServer().getLevel(at.dimension()).setChunkForced(at.pos().getX(), at.pos().getZ(), false));
                LogUtils.getLogger().info("empyrean: PASS crew trip");
                helper.succeed();
            }
        });
    }

    /** A player with nobody at the other end, saved and loaded under the name like any other. */
    private static ServerPlayer join(ServerLevel level, String name) {
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(
                new com.mojang.authlib.GameProfile(net.minecraft.core.UUIDUtil.createOfflinePlayerUUID(name), name), false);
        ServerPlayer player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.CREATIVE);
        return player;
    }

    /** Takes away what a run that failed left standing there: Space lands beside another rocket. */
    private static void clear(ServerLevel level, BlockPos at) {
        level.getEntitiesOfClass(EntityRideableRocket.class, new net.minecraft.world.phys.AABB(at).inflate(20, 2000, 20))
                .forEach(Entity::discard);
    }

    /** The rocket, also where it has flown out of the loaded chunks: a player aboard would keep them loaded, a stand does not. */
    private static EntityRideableRocket flying(MinecraftServer server, UUID id, EntityRideableRocket[] last) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getEntity(id) instanceof EntityRideableRocket found) {
                last[0] = found;
            }
        }
        return last[0].isRemoved() ? null : last[0];
    }

    private static EntityRideableRocket rocket(ServerLevel level, double x, double z) {
        RocketStruct parts = new RocketStruct(RocketParts.get(RocketParts.CAPSULE));
        for (int stage = 0; stage < 2; stage++) {
            parts.addStage(RocketParts.get("ntmspace:rp_f_20_12"), RocketParts.get("ntmspace:rp_l_20"),
                    RocketParts.get("hbm:mp_thruster_20_kerosene"), 1, 1);
        }
        return EntityRideableRocket.create(level, x, 890, z, ItemCustomRocket.build(parts, true));
    }

    private static void launch(EntityRideableRocket rocket, DriveBody to, BlockPos at) {
        ItemStack drive = new ItemStack(RocketItems.drive(to));
        ItemVOTVdrive.setCoordinates(drive, at.getX(), at.getZ());
        ItemVOTVdrive.setProcessed(drive, true);
        rocket.navDrive = drive;
        rocket.setDrive(drive);
        rocket.setState(EntityRideableRocket.RocketState.LAUNCHING);
    }

    private static void loadAt(Set<GlobalPos> forced, ServerLevel level, BlockPos at) {
        if (SpaceLevels.isSpace(level)) {
            // as Empyrean does about a vehicle with a player in it
            level.getChunkSource().addRegionTicket(net.minecraft.server.level.TicketType.PORTAL, new net.minecraft.world.level.ChunkPos(at), 4, at);
            // and any forced chunk: a level with neither that nor a player stops ticking
            at = BlockPos.ZERO;
        }
        BlockPos chunk = new BlockPos(at.getX() >> 4, 0, at.getZ() >> 4);
        if (forced.add(GlobalPos.of(level.dimension(), chunk))) {
            level.setChunkForced(chunk.getX(), chunk.getZ(), true);
        }
    }

    /** One sealed room over each edge of a face, straight and turned: air on both sides, a breach on the far side empties it. */
    static void munRoomOverEdges(GameTestHelper helper, ServerLevel mun) {
        FaceLayout layout = PlanetLevels.geometry(mun).layout();
        int n = layout.faceSize();
        int[][] roots = {{2, 5000}, {n - 3, 5000}, {5000, 2}, {5000, n - 3}};
        int[][] out = {{-1, 0}, {1, 0}, {0, 1}, {0, -1}};
        List<SpaceGameTests.Oxygen> vents = new ArrayList<>();
        for (int[] at : roots) {
            BlockPos root = new BlockPos(layout.worldX(CubeFace.POS_Y, at[0]), 250, layout.worldZ(CubeFace.POS_Y, at[1]));
            vents.add(new SpaceGameTests.Oxygen(mun, root));
            force(mun, layout, root, true);
        }
        helper.runAfterDelay(20, () -> vents.forEach(vent -> box(mun, layout, vent.root, false)));
        helper.runAfterDelay(60, () -> vents.forEach(SpaceGameTests.Oxygen::open));
        helper.runAfterDelay(65, () -> {
            for (int i = 0; i < 4; i++) {
                BlockPos root = vents.get(i).root;
                BlockPos far = real(layout, root.offset(out[i][0] * 6, 0, out[i][1] * 6));
                helper.assertTrue(Math.abs(far.getX() - root.getX()) + Math.abs(far.getZ() - root.getZ()) > 500, "far is over the edge");
                helper.assertTrue(vents.get(i).blob.getBlobSize() == 13 * 3 * 13, i + ": sealed, " + vents.get(i).blob.getBlobSize());
                helper.assertTrue(Environment.breatheAir(mun, root, 0), i + ": air on the near side");
                helper.assertTrue(Environment.breatheAir(mun, far, 0), i + ": air on the far side");
                BlockPos beyond = real(layout, root.offset(out[i][0] * 8, 0, out[i][1] * 8));
                helper.assertTrue(!Environment.breatheAir(mun, beyond, 0), i + ": a vacuum beyond the far wall");
                mun.setBlockAndUpdate(real(layout, root.offset(out[i][0] * 7, 0, out[i][1] * 7)), Blocks.AIR.defaultBlockState());
            }
        });
        helper.runAfterDelay(75, () -> {
            for (int i = 0; i < 4; i++) {
                BlockPos root = vents.get(i).root;
                helper.assertTrue(vents.get(i).blob.getBlobSize() == 0, i + ": a breach on the far side empties it");
                mun.setBlockAndUpdate(real(layout, root.offset(out[i][0] * 7, 0, out[i][1] * 7)), Blocks.IRON_BLOCK.defaultBlockState());
            }
        });
        helper.runAfterDelay(85, () -> {
            for (int i = 0; i < 4; i++) {
                helper.assertTrue(vents.get(i).blob.getBlobSize() == 13 * 3 * 13, i + ": mended, " + vents.get(i).blob.getBlobSize());
            }
            vents.forEach(vent -> {
                vent.close();
                box(mun, layout, vent.root, true);
                force(mun, layout, vent.root, false);
            });
            LogUtils.getLogger().info("empyrean: PASS mun room over edges");
            helper.succeed();
        });
    }

    /** A 13 x 3 x 13 room with iron walls around {@code root}, over the edge where it is past one. */
    private static void box(ServerLevel level, FaceLayout layout, BlockPos root, boolean clear) {
        for (BlockPos at : BlockPos.betweenClosed(root.offset(-7, -2, -7), root.offset(7, 2, 7))) {
            boolean wall = Math.abs(at.getX() - root.getX()) == 7 || Math.abs(at.getZ() - root.getZ()) == 7
                    || Math.abs(at.getY() - root.getY()) == 2;
            if (wall) {
                level.setBlockAndUpdate(real(layout, at), (clear ? Blocks.AIR : Blocks.IRON_BLOCK).defaultBlockState());
            }
        }
    }

    static BlockPos real(FaceLayout layout, BlockPos at) {
        FaceLayout.Location place = layout.locate(at.getX(), at.getZ());
        return new BlockPos(layout.worldX(place.source(), place.si()), at.getY(), layout.worldZ(place.source(), place.sj()));
    }

    static void force(ServerLevel level, FaceLayout layout, BlockPos root, boolean on) {
        for (int x = -16; x <= 16; x += 16) {
            for (int z = -16; z <= 16; z += 16) {
                BlockPos at = root.offset(x, 0, z);
                BlockPos real = real(layout, at);
                level.setChunkForced(at.getX() >> 4, at.getZ() >> 4, on);
                level.setChunkForced(real.getX() >> 4, real.getZ() >> 4, on);
            }
        }
    }
}
