package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.satellite.Satellites;
import com.hbm.saveddata.satellites.SatelliteDeathRay;
import com.hbm.api.environment.Environment;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.entity.Entity;
import net.minecraft.core.registries.BuiltInRegistries;
import com.hbm.tileentity.bomb.TileEntityLaunchPadBase;
import com.hbm.saveddata.satellites.SatelliteRayScan;
import com.hbm.entity.logic.BomberPayload;
import com.hbm.saveddata.SatelliteSavedData;
import com.hbm.saveddata.satellites.Satellite;
import com.hbm.saveddata.satellites.SatelliteType;
import com.mojang.logging.LogUtils;
import com.wf.wfntm.WfNtm;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Empyrean compat on its moon. They need a server with a cube planet world ({@code runServer -PwithEmpyrean}, then
 * {@code /test run ntmsatellitesorbit}): the game test server has no moon level, so there these pass doing nothing.
 */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EmpyreanGameTests {
    private static final int FREQ = 7700;

    private EmpyreanGameTests() {
    }

    static ServerLevel moon(GameTestHelper helper) {
        if (!NtmCoverage.EMPYREAN) {
            return null;
        }
        ServerLevel moon = Bodies.moon(helper.getLevel().getServer());
        if (moon == null) {
            LogUtils.getLogger().warn("empyrean: no moon level here, test skipped");
        }
        return moon;
    }

    @GameTest(template = "empty_80", batch = "empyrean")
    public static void ntmSatellitesOrbit(GameTestHelper helper) {
        ServerLevel moon = moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        var server = moon.getServer();
        SatelliteSavedData data = SatelliteSavedData.get(moon);
        String[] kinds = {"mapper", "laser", "relay", "horizons"};
        for (int i = 0; i < kinds.length; i++) {
            data.descend(FREQ + i);
            Satellite sat = SatelliteType.byName(kinds[i]).create();
            data.put(FREQ + i, sat);
        }
        NtmOrbits.sync(server);
        var orbits = Satellites.server(server);
        for (int i = 0; i < kinds.length; i++) {
            Satellite sat = data.getSatFromFreq(FREQ + i);
            helper.assertTrue(NtmOrbits.link(sat) != null && orbits.get(NtmOrbits.link(sat)) != null,
                    kinds[i] + " is in orbit");
            helper.assertTrue(NtmCoverage.inView(sat, 0, 0), kinds[i] + " is over its launch site at launch");
            var context = orbits.context(orbits.get(NtmOrbits.link(sat)));
            int seen = 0;
            for (int t = 0; t < 100; t++) {
                long later = context.tick() + t * 2_400L;
                var states = com.golem.spacemod.space.Universe.server().ephemeris().states(later, 0);
                seen += orbits.get(NtmOrbits.link(sat))
                        .fix(com.golem.spacemod.space.Universe.server(), states, later, 0)
                        .canSee(0, 63, 0, NtmOrbits.MIN_ELEVATION) ? 1 : 0;
            }
            LogUtils.getLogger().info("empyrean: {} in view of its launch site {}% of 10 days",
                    kinds[i], seen);
        }

        Satellite mapper = data.getSatFromFreq(FREQ);
        mapper.onCommand(moon, "spotplayers");
        helper.assertTrue(!NtmCoverage.NO_SIGNAL.equals(mapper.tx), "answers over its site: " + mapper.tx);
        BlockPos far = null;
        for (int x = 1_000; x <= 40_000 && far == null; x += 1_000) {
            far = NtmCoverage.inView(mapper, x, 0) ? null : new BlockPos(x, 0, 0);
        }
        helper.assertTrue(far != null, "a low satellite cannot see the whole moon");
        mapper.onCommand(moon, "settarget", "" + far.getX(), "0");
        mapper.onCommand(moon, "spotplayers");
        helper.assertTrue(NtmCoverage.NO_SIGNAL.equals(mapper.tx), "no signal below the horizon: " + mapper.tx);
        mapper.onCommand(moon, "gettarget");
        helper.assertTrue((far.getX() + ";0").equals(mapper.tx), "housekeeping still answers: " + mapper.tx);

        var laser = (SatelliteDeathRay) data.getSatFromFreq(FREQ + 1);
        int hidden = 0;
        while (NtmCoverage.inView(laser, hidden, 0) && hidden < 80_000) {
            hidden += 1_000;
        }
        helper.assertTrue(!NtmCoverage.inView(laser, hidden, 0), "a medium orbit cannot see the whole moon");
        laser.onCoordAction(moon, null, hidden, -1, 0);
        helper.assertTrue(laser.lastShot == 0 && laser.targetX != hidden, "the designator cannot fire out of view");

        var laserOrbit = NtmOrbits.link(data.getSatFromFreq(FREQ + 1));
        data.descend(FREQ + 1);
        NtmOrbits.sync(server);
        helper.assertTrue(orbits.get(laserOrbit) == null, "a descended satellite leaves orbit");
        orbits.remove(orbits.get(NtmOrbits.link(data.getSatFromFreq(FREQ + 2))),
                com.golem.spacemod.api.satellite.Satellite.RemovalReason.DESTROYED);
        helper.assertTrue(data.getSatFromFreq(FREQ + 2) == null, "a destroyed orbit takes the NTM satellite");

        for (int i = 0; i < kinds.length; i++) {
            data.descend(FREQ + i);
        }
        NtmOrbits.sync(server);
        LogUtils.getLogger().info("empyrean: PASS");
        helper.succeed();
    }

    @GameTest(template = "empty_80", batch = "empyrean")
    public static void ntmEnvironmentOnTheMoon(GameTestHelper helper) {
        ServerLevel moon = moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        BlockPos pos = new BlockPos(0, 64, 0);
        helper.assertTrue(Environment.isSurface(moon) && !Environment.inOrbit(moon), "the moon is a surface");
        helper.assertTrue(Environment.pressure(moon, pos) == 0, "no air pressure");
        helper.assertTrue(!Environment.breatheAir(moon, pos, 0), "no fire");
        helper.assertTrue(!Environment.compressAir(moon, pos, 1), "nothing to compress");
        ServerLevel space = moon.getServer().getLevel(com.golem.spacemod.space.SpaceLevels.SPACE);
        helper.assertTrue(space != null && Environment.inOrbit(space) && Environment.isVacuum(space, pos),
                "space is orbit");
        ServerLevel overworld = moon.getServer().getLevel(Level.OVERWORLD);
        helper.assertTrue(Environment.pressure(overworld, pos) == 1 && Environment.breatheAir(overworld, pos, 0),
                "Earth is left alone");
        LogUtils.getLogger().info("empyrean: PASS");
        helper.succeed();
    }

    /** A spot {@code in} blocks inside the +x side of a moon face, and {@code over} blocks beyond it, unfolded and real. */
    static double[][] edge(ServerLevel moon, int in, int over) {
        var g = com.golem.spacemod.planet.world.PlanetLevels.geometry(moon);
        var face = com.golem.spacemod.planet.math.CubeFace.values()[0];
        int n = g.layout().faceSize();
        double[] from = {g.layout().originX(face) + n - in + 0.5, g.layout().originZ(face) + n / 2 + 0.5};
        double[] unfolded = {from[0] + in + over, from[1]};
        return new double[][] {from, unfolded, NtmSeams.real(moon, unfolded[0], unfolded[1])};
    }

    @GameTest(template = "empty_80", batch = "empyrean")
    public static void ntmRangesCrossCubeEdges(GameTestHelper helper) {
        ServerLevel moon = moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        double[][] e = edge(moon, 50, 100);
        double[] from = e[0];
        double[] real = e[2];
        helper.assertTrue(Math.hypot(real[0] - from[0], real[1] - from[1]) > 1_000, "the faces lie apart");
        double[] seen = NtmSeams.seen(moon, from[0], from[1], real[0], real[1]);
        helper.assertTrue(Math.hypot(seen[0] - e[1][0], seen[1] - e[1][1]) < 2, "unfolded back over the edge");
        double[] back = NtmSeams.seen(moon, real[0], real[1], from[0], from[1]);
        helper.assertTrue(Math.abs(Math.hypot(back[0] - real[0], back[1] - real[1]) - 150) < 2,
                "the same distance both ways");

        SatelliteRayScan.reportEvent(moon, (int) real[0], 64, (int) real[1], "across", 200);
        Satellite scan = SatelliteType.byName("ray_scan").create();
        scan.setTarget((int) from[0], (int) from[1]);
        scan.onCommand(moon, "survey");
        scan.onCommand(moon, "count");
        SatelliteRayScan.rayEvents.values().removeIf(ray -> ray.info.equals("across"));
        helper.assertTrue("1".equals(scan.tx), "the scan reaches over the edge: " + scan.tx);
        // loads the mapper with its mixin
        SatelliteType.byName("mapper").create().onCommand(moon, "spotplayers");
        LogUtils.getLogger().info("empyrean: PASS");
        helper.succeed();
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 2400)
    public static void ntmMissileCrossesCubeEdge(GameTestHelper helper) {
        ServerLevel moon = moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        double[][] e = edge(moon, 200, 250);
        int x = (int) Math.floor(e[0][0]);
        int z = (int) Math.floor(e[0][1]);
        moon.getChunk(x >> 4, z >> 4);
        moon.setChunkForced(x >> 4, z >> 4, true);
        Entity missile = TileEntityLaunchPadBase.createMissileEntity(moon,
                BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("hbm", "missile_generic")),
                x + 0.5F, moon.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 3, z + 0.5F,
                (int) e[2][0], (int) e[2][1]);
        helper.assertTrue(missile != null && moon.addFreshEntity(missile), "launched");
        track(helper, moon, missile, e[2], (closest, ticks) -> {
            moon.setChunkForced(x >> 4, z >> 4, false);
            helper.assertTrue(closest < 12, "the missile lands on the far face's target: " + closest);
        });
    }

    @GameTest(template = "empty_80", batch = "empyrean", timeoutTicks = 600)
    public static void ntmBomberCrossesCubeEdge(GameTestHelper helper) {
        ServerLevel moon = moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        double[][] e = edge(moon, 20, -20);
        // clear of the missile test, should they run at once
        e[0][1] -= 400;
        // and of the moon's hills, 50 below its flight
        var bomber = BomberPayload.CARPET.create(moon, e[0][0], 200, e[0][1]);
        bomber.addToLevel();
        track(helper, moon, bomber, e[0], (closest, ticks) -> {
            helper.assertTrue(ticks > 150, "the bomber keeps flying over the edge: " + ticks);
            helper.assertTrue(closest < 30, "and passes its target: " + closest);
        });
    }

    private interface Gone {
        void check(double closest, int ticks);
    }

    /** Follows an entity until it is removed (or its chunk drops it, which stops the clock) and checks how near it got. */
    private static void track(GameTestHelper helper, ServerLevel level, Entity entity, double[] target, Gone gone) {
        double[] closest = {Double.MAX_VALUE};
        boolean[] done = {false};
        helper.onEachTick(() -> {
            if (done[0]) {
                return;
            }
            closest[0] = Math.min(closest[0],
                    NtmSeams.distance(level, target[0], target[1], entity.getX(), entity.getZ()));
            if (helper.getTick() % 40 == 0 || entity.isRemoved()) {
                LogUtils.getLogger().info("empyrean: {} t={} at {} {} {} closest {} removed {} {}",
                        entity.getType(), entity.tickCount, (int) entity.getX(), (int) entity.getY(),
                        (int) entity.getZ(), (int) closest[0], entity.isRemoved(),
                        entity.getRemovalReason());
            }
            if (entity.isRemoved()) {
                done[0] = true;
                gone.check(closest[0], entity.tickCount);
                LogUtils.getLogger().info("empyrean: PASS");
                helper.succeed();
            }
        });
    }

    /** Apart from the tests: its lambdas only load with Empyrean present. */
    private static final class Bodies {
        /** Empyrean's moon; NTM: Space's Mun takes its place where both are installed. */
        static ServerLevel moon(net.minecraft.server.MinecraftServer server) {
            return com.golem.spacemod.space.Universe.server().entries().stream()
                    .filter(body -> body.id().toString().equals("spacemod:moon")).findFirst()
                    .flatMap(body -> body.body().dimension()).map(server::getLevel).orElse(null);
        }
    }
}
