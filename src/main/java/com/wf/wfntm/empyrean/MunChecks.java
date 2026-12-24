package com.wf.wfntm.empyrean;

import com.golem.spacemod.planet.math.CubeFace;
import com.golem.spacemod.planet.world.FaceLayout;
import com.golem.spacemod.planet.world.PlanetLevels;
import com.golem.spacemod.space.SpaceTime;
import com.hbm.api.environment.Environment;
import com.mojang.logging.LogUtils;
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
import com.ntmspace.world.SpaceDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

import java.util.Map;
import java.util.List;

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

        int sea = 0;
        int craters = 0;
        for (int x = -2000; x < 2000; x += 50) {
            for (int z = -2000; z < 2000; z += 50) {
                int y = ground(mun, x, z);
                sea += y == 64 ? 1 : 0;
                craters += y < 60 ? 1 : 0;
            }
        }
        int air = 0;
        java.util.Map<String, Integer> blocks = new java.util.TreeMap<>();
        for (int chunk = 0; chunk < 12; chunk++) {
            // along an edge, where decorating must not fail either
            var at = mun.getChunk(layout.worldX(CubeFace.POS_Y, n - 1) >> 4, chunk);
            for (BlockPos pos : BlockPos.betweenClosed(at.getPos().getBlockAt(0, 0, 0), at.getPos().getBlockAt(15, 100, 15))) {
                var state = at.getBlockState(pos);
                air += state.isAir() && pos.getY() < 45 ? 1 : 0;
                blocks.merge(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(), 1, Integer::sum);
            }
        }
        LogUtils.getLogger().info("mun: edge step {}, sea {} and craters {} of 6400 columns, cave air {}, {}", worst, sea,
                craters, air, blocks);
        helper.assertTrue(sea > 600 && sea < 4500, "seas: " + sea);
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
        java.util.UUID id = rocket.getUUID();
        java.util.Set<net.minecraft.core.GlobalPos> forced = new java.util.HashSet<>();
        loadAt(forced, earth, new BlockPos(8, 0, 8));
        loadAt(forced, mun, there);
        loadAt(forced, earth, new BlockPos(300, 0, 300));
        boolean[] home = {false};
        helper.runAfterDelay(20, () -> {
            earth.addFreshEntity(pilot);
            earth.addFreshEntity(rocket);
            pilot.startRiding(rocket, true);
            launch(rocket, DriveBody.MUN, there);
        });
        helper.onEachTick(() -> {
            if (helper.getTick() < 21) {
                return;
            }
            EntityRideableRocket now = null;
            for (ServerLevel level : mun.getServer().getAllLevels()) {
                if (level.getEntity(id) instanceof EntityRideableRocket found) {
                    now = found;
                }
            }
            if (now == null) {
                // in transfer, where a player would keep the chunk loaded
                for (OrbitalStation station : StationData.get(mun.getServer()).getStations()) {
                    int half = OrbitalStation.STATION_SIZE / 2;
                    loadAt(forced, mun.getServer().getLevel(Orbit.ORBIT), new BlockPos(station.dX * OrbitalStation.STATION_SIZE + half,
                            0, station.dZ * OrbitalStation.STATION_SIZE + half));
                }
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
            now.getPassengers().forEach(net.minecraft.world.entity.Entity::discard);
            now.discard();
            forced.forEach(at -> mun.getServer().getLevel(at.dimension()).setChunkForced(at.pos().getX(), at.pos().getZ(), false));
            LogUtils.getLogger().info("empyrean: PASS mun round trip");
            helper.succeed();
        });
    }

    /** One crewed rocket from Earth to every other planet, all at once: each lands on the ground it was sent to. */
    static void planetFlights(GameTestHelper helper, List<String> planets) {
        ServerLevel earth = helper.getLevel().getServer().getLevel(Level.OVERWORLD);
        java.util.Set<net.minecraft.core.GlobalPos> forced = new java.util.HashSet<>();
        Map<String, java.util.UUID> flying = new java.util.TreeMap<>();
        Map<String, BlockPos> targets = new java.util.HashMap<>();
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
                EntityRideableRocket rocket = rocket(earth, x, 8.5);
                LivingEntity pilot = EntityType.ARMOR_STAND.create(earth);
                pilot.setPos(x, 890, 8.5);
                earth.addFreshEntity(pilot);
                earth.addFreshEntity(rocket);
                pilot.startRiding(rocket, true);
                launch(rocket, DriveBody.valueOf(planet.toUpperCase(java.util.Locale.ROOT)), there);
                flying.put(planet, rocket.getUUID());
            });
        }
        helper.onEachTick(() -> {
            if (helper.getTick() < 21) {
                return;
            }
            for (OrbitalStation station : StationData.get(earth.getServer()).getStations()) {
                int half = OrbitalStation.STATION_SIZE / 2;
                loadAt(forced, earth.getServer().getLevel(Orbit.ORBIT), new BlockPos(station.dX * OrbitalStation.STATION_SIZE + half,
                        0, station.dZ * OrbitalStation.STATION_SIZE + half));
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
                now.getPassengers().forEach(net.minecraft.world.entity.Entity::discard);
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

    private static void loadAt(java.util.Set<net.minecraft.core.GlobalPos> forced, ServerLevel level, BlockPos at) {
        BlockPos chunk = new BlockPos(at.getX() >> 4, 0, at.getZ() >> 4);
        if (forced.add(net.minecraft.core.GlobalPos.of(level.dimension(), chunk))) {
            level.setChunkForced(chunk.getX(), chunk.getZ(), true);
        }
    }

    /** One sealed room over each edge of a face, straight and turned: air on both sides, a breach on the far side empties it. */
    static void munRoomOverEdges(GameTestHelper helper, ServerLevel mun) {
        FaceLayout layout = PlanetLevels.geometry(mun).layout();
        int n = layout.faceSize();
        int[][] roots = {{2, 5000}, {n - 3, 5000}, {5000, 2}, {5000, n - 3}};
        int[][] out = {{-1, 0}, {1, 0}, {0, 1}, {0, -1}};
        java.util.List<SpaceGameTests.Oxygen> vents = new java.util.ArrayList<>();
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

    private static BlockPos real(FaceLayout layout, BlockPos at) {
        FaceLayout.Location place = layout.locate(at.getX(), at.getZ());
        return new BlockPos(layout.worldX(place.source(), place.si()), at.getY(), layout.worldZ(place.source(), place.sj()));
    }

    private static void force(ServerLevel level, FaceLayout layout, BlockPos root, boolean on) {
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
