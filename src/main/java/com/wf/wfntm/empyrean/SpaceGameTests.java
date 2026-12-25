package com.wf.wfntm.empyrean;

import com.golem.spacemod.space.SpaceGravity;
import com.golem.spacemod.space.SpaceLevels;
import com.hbm.api.environment.Environment;
import com.hbm.api.environment.SkyOwnership;
import com.hbm.inventory.fluid.FluidType;
import com.hbm.inventory.fluid.Fluids;
import com.mojang.logging.LogUtils;
import com.ntmspace.fluid.SpaceFluids;
import com.ntmspace.atmosphere.AtmosphereBlob;
import com.ntmspace.atmosphere.AtmosphereHandler;
import com.ntmspace.atmosphere.AtmosphereProvider;
import com.ntmspace.orbit.Orbit;
import com.ntmspace.trait.CelestialTraits;
import com.ntmspace.world.SpaceDimensions;
import com.ntmspace.world.SpaceSkies;
import com.wf.wfntm.WfNtm;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/**
 * Empyrean and NTM: Space together: who answers for air, gravity and sky where. Like {@link EmpyreanGameTests} they need
 * a cube planet world ({@code runServer -PwithEmpyrean -PwithNtmSpace}); elsewhere they pass doing nothing.
 */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SpaceGameTests {
    private SpaceGameTests() {
    }

    private static ServerLevel moon(GameTestHelper helper) {
        return ModList.get().isLoaded("ntmspace") ? EmpyreanGameTests.moon(helper) : null;
    }

    @GameTest(template = "empty_80", batch = "empyrean_space")
    public static void spaceAirByPlace(GameTestHelper helper) {
        ServerLevel moon = moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        var server = moon.getServer();
        ServerLevel earth = server.getLevel(Level.OVERWORLD);
        // pressure, a fire burns, air to compress, groundwater, surface, orbit
        place(helper, "earth", earth, 1, true, true, Fluids.WATER, true, false);
        place(helper, "Empyrean's moon", moon, 0, false, false, Fluids.NONE, true, false);
        place(helper, "Empyrean's space", server.getLevel(SpaceLevels.SPACE), 0, false, false, Fluids.NONE, false, true);
        helper.assertTrue(moon.dimension() == SpaceDimensions.MUN, "Empyrean's moon is Space's Mun");
        place(helper, "Duna", server.getLevel(SpaceDimensions.DUNA), 0.1, false, true, Fluids.NONE, true, false);
        place(helper, "Eve", server.getLevel(SpaceDimensions.EVE), 5, false, true, Fluids.MERCURY, true, false);
        place(helper, "Tekto", server.getLevel(SpaceDimensions.TEKTO), 1.5, false, true, SpaceFluids.CCL, true, false);
        place(helper, "Laythe", server.getLevel(SpaceDimensions.LAYTHE), 0.6, true, true, Fluids.WATER, true, false);
        place(helper, "Space's orbit", server.getLevel(Orbit.ORBIT), 0, false, false, Fluids.NONE, false, true);

        helper.assertTrue(SpaceSkies.body(earth) == null && SpaceSkies.body(moon) == null
                && SpaceSkies.body(server.getLevel(SpaceDimensions.DUNA)) == null, "Empyrean draws its skies");
        helper.assertTrue(SkyOwnership.claimed(earth) && SkyOwnership.claimed(moon), "NTM draws neither");
        LogUtils.getLogger().info("empyrean: PASS space air by place");
        helper.succeed();
    }

    private static void place(GameTestHelper helper, String name, ServerLevel level, double pressure, boolean burns,
                              boolean compresses, FluidType water, boolean surface, boolean orbit) {
        helper.assertTrue(level != null, name + " exists");
        BlockPos pos = new BlockPos(0, 300, 0);
        double air = Environment.pressure(level, pos);
        helper.assertTrue(Math.abs(air - pressure) < 0.01, name + " pressure " + air);
        helper.assertTrue(Environment.breatheAir(level, pos, 0) == burns, name + ": a fire burns should be " + burns);
        helper.assertTrue(Environment.compressAir(level, pos, 0) == compresses, name + ": compresses should be " + compresses);
        FluidType table = Environment.groundwater(level, pos);
        helper.assertTrue(table == water, name + " groundwater " + table.getRegistryName());
        helper.assertTrue(Environment.isSurface(level) == surface, name + ": surface should be " + surface);
        helper.assertTrue(Environment.inOrbit(level) == orbit, name + ": orbit should be " + orbit);
    }

    @GameTest(template = "empty_80", batch = "empyrean_space")
    public static void spaceSealedRoomOnTheMoon(GameTestHelper helper) {
        ServerLevel moon = moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        BlockPos root = new BlockPos(8, 250, 8);
        moon.getChunk(root);
        for (BlockPos at : BlockPos.betweenClosed(root.offset(-2, -2, -2), root.offset(2, 2, 2))) {
            boolean wall = Math.max(Math.abs(at.getX() - 8), Math.max(Math.abs(at.getY() - 250), Math.abs(at.getZ() - 8))) == 2;
            moon.setBlockAndUpdate(at, (wall ? Blocks.IRON_BLOCK : Blocks.AIR).defaultBlockState());
        }
        Oxygen vent = new Oxygen(moon, root);
        LivingEntity zombie = EntityType.ZOMBIE.create(moon);
        try {
            vent.open();
            helper.assertTrue(vent.blob != null && vent.blob.getBlobSize() == 27, "the room is sealed");
            BlockPos outside = root.above(4);
            helper.assertTrue(Environment.breatheAir(moon, root, 5) && vent.consumed == 5, "a fire burns the room's oxygen");
            helper.assertTrue(Math.abs(Environment.pressure(moon, root) - 0.2) < 1e-6, "the room has its pressure");
            helper.assertTrue(!Environment.breatheAir(moon, outside, 0) && Environment.pressure(moon, outside) == 0,
                    "a vacuum outside");
            // living things ask Space directly, not through NTM's hooks
            zombie.setPos(root.getX() + 0.5, root.getY(), root.getZ() + 0.5);
            helper.assertTrue(AtmosphereHandler.canBreathe(AtmosphereHandler.getAtmosphere(zombie)), "breathing inside");
            zombie.setPos(outside.getX() + 0.5, outside.getY(), outside.getZ() + 0.5);
            helper.assertTrue(!AtmosphereHandler.canBreathe(AtmosphereHandler.getAtmosphere(zombie)), "suffocating outside");
        } finally {
            vent.close();
            zombie.discard();
            for (BlockPos at : BlockPos.betweenClosed(root.offset(-2, -2, -2), root.offset(2, 2, 2))) {
                moon.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
            }
        }

        // gas let out on the moon is the moon's, and leaves Earth's air alone
        ServerLevel earth = moon.getServer().getLevel(Level.OVERWORLD);
        CelestialTraits.emitGas(moon, Fluids.OXYGEN, 0.5 * CelestialTraits.MB_PER_ATM);
        double onMoon = Environment.pressure(moon, root);
        double onEarth = Environment.pressure(earth, root);
        CelestialTraits.clearTraits(CelestialTraits.bodyOf(moon));
        helper.assertTrue(Math.abs(onMoon - 0.5) < 1e-6 && onEarth == 1, "gas: moon " + onMoon + ", earth " + onEarth);
        helper.assertTrue(Environment.pressure(moon, root) == 0, "a vacuum again");
        LogUtils.getLogger().info("empyrean: PASS space sealed room");
        helper.succeed();
    }

    @GameTest(template = "empty_80", batch = "empyrean_space")
    public static void spaceGravityOnce(GameTestHelper helper) {
        ServerLevel moon = moon(helper);
        if (moon == null) {
            helper.succeed();
            return;
        }
        for (ServerLevel level : new ServerLevel[]{moon, moon.getServer().getLevel(Level.OVERWORLD)}) {
            String name = level.dimension().location().toString();
            level.getChunk(0, 0);
            LivingEntity zombie = EntityType.ZOMBIE.create(level);
            zombie.setPos(8.5, 200, 8.5);
            level.addFreshEntity(zombie);
            double pull = SpaceGravity.factor(zombie);
            double vanilla = zombie.getGravity() / 0.08;
            double ntm = Environment.gravity(zombie);
            zombie.discard();
            helper.assertTrue(Math.abs(vanilla - pull) < 1e-3, name + " pulls " + vanilla + ", should be " + pull);
            helper.assertTrue(Math.abs(ntm - pull) < 1e-3, name + " NTM gravity " + ntm + ", should be " + pull);
        }
        LogUtils.getLogger().info("empyrean: PASS space gravity");
        helper.succeed();
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 600)
    public static void munGround(GameTestHelper helper) {
        ServerLevel mun = moon(helper);
        if (mun == null) {
            helper.succeed();
            return;
        }
        MunChecks.munGround(helper, mun);
    }

    @GameTest(template = "empty_80", batch = "empyrean_space")
    public static void munLandings(GameTestHelper helper) {
        ServerLevel mun = moon(helper);
        if (mun == null) {
            helper.succeed();
            return;
        }
        MunChecks.munLandings(helper, mun);
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 12000)
    public static void munRoundTrip(GameTestHelper helper) {
        ServerLevel mun = moon(helper);
        if (mun == null) {
            helper.succeed();
            return;
        }
        MunChecks.munRoundTrip(helper, mun);
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 12000)
    public static void stationTrip(GameTestHelper helper) {
        ServerLevel mun = moon(helper);
        if (mun == null) {
            helper.succeed();
            return;
        }
        MunChecks.stationTrip(helper, mun.getServer().overworld());
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 6000)
    public static void stationMove(GameTestHelper helper) {
        ServerLevel mun = moon(helper);
        if (mun == null) {
            helper.succeed();
            return;
        }
        MunChecks.stationMove(helper, mun.getServer().overworld());
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 6000)
    public static void stationToSun(GameTestHelper helper) {
        ServerLevel mun = moon(helper);
        if (mun == null) {
            helper.succeed();
            return;
        }
        MunChecks.stationToSun(helper, mun.getServer().overworld());
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 9000)
    public static void stationSail(GameTestHelper helper) {
        ServerLevel mun = moon(helper);
        if (mun == null) {
            helper.succeed();
            return;
        }
        MunChecks.stationSail(helper, mun.getServer().overworld());
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 12000)
    public static void crewTrip(GameTestHelper helper) {
        ServerLevel mun = moon(helper);
        if (mun == null) {
            helper.succeed();
            return;
        }
        MunChecks.crewTrip(helper, PlanetChecks.level(helper, "duna"));
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 400)
    public static void munRoomOverEdges(GameTestHelper helper) {
        ServerLevel mun = moon(helper);
        if (mun == null) {
            helper.succeed();
            return;
        }
        MunChecks.munRoomOverEdges(helper, mun);
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 100)
    public static void changingAir(GameTestHelper helper) {
        ServerLevel mun = moon(helper);
        if (mun == null) {
            helper.succeed();
            return;
        }
        WarChecks.changingAir(helper, mun.getServer().getLevel(SpaceDimensions.DUNA));
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 100)
    public static void spaceSuits(GameTestHelper helper) {
        ServerLevel mun = moon(helper);
        if (mun == null) {
            helper.succeed();
            return;
        }
        WarChecks.suits(helper, mun);
    }

    @GameTest(template = "empty_80", batch = "space_combat", timeoutTicks = 1000)
    public static void spaceCombat(GameTestHelper helper) {
        if (ModList.get().isLoaded("ntmspace")) {
            WarChecks.combat(helper);
        } else {
            helper.succeed();
        }
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 500)
    public static void warOverEdges(GameTestHelper helper) {
        ServerLevel mun = moon(helper);
        if (mun == null) {
            helper.succeed();
            return;
        }
        WarChecks.overEdges(helper, mun);
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 2400)
    public static void planetMissiles(GameTestHelper helper) {
        if (moon(helper) == null) {
            helper.succeed();
            return;
        }
        WarChecks.missiles(helper);
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 200)
    public static void planetRounds(GameTestHelper helper) {
        if (moon(helper) != null) {
            MinecraftServer server = helper.getLevel().getServer();
            RoundChecks.flight(helper, helper.getLevel(), 1, 1);
            RoundChecks.flight(helper, server.getLevel(SpaceLevels.SPACE), 0, 0);
            RoundChecks.flight(helper, moon(helper), 0.166, 0);
            RoundChecks.flight(helper, PlanetChecks.level(helper, "minmus"), 0.05, 0);
            RoundChecks.flight(helper, PlanetChecks.level(helper, "duna"), 0.3, 0.1);
            RoundChecks.flight(helper, PlanetChecks.level(helper, "eve"), 1.7, 5);
            LogUtils.getLogger().info("empyrean: PASS planet rounds");
        }
        helper.succeed();
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 600)
    public static void planetIke(GameTestHelper helper) {
        planet(helper, "ike");
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 600)
    public static void planetMinmus(GameTestHelper helper) {
        planet(helper, "minmus");
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 600)
    public static void planetDres(GameTestHelper helper) {
        planet(helper, "dres");
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 600)
    public static void planetMoho(GameTestHelper helper) {
        planet(helper, "moho");
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 600)
    public static void planetDuna(GameTestHelper helper) {
        planet(helper, "duna");
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 600)
    public static void planetEve(GameTestHelper helper) {
        planet(helper, "eve");
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 600)
    public static void planetLaythe(GameTestHelper helper) {
        planet(helper, "laythe");
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 600)
    public static void planetTekto(GameTestHelper helper) {
        planet(helper, "tekto");
    }

    @GameTest(template = "empty_80", batch = "empyrean_space", timeoutTicks = 12000)
    public static void planetFlights(GameTestHelper helper) {
        if (moon(helper) == null) {
            helper.succeed();
            return;
        }
        MunChecks.planetFlights(helper, List.of("ike", "minmus", "dres", "moho", "duna", "eve", "laythe", "tekto"));
    }

    private static void planet(GameTestHelper helper, String planet) {
        if (moon(helper) != null) {
            PlanetChecks.ground(helper, planet);
            LogUtils.getLogger().info("empyrean: PASS planet {}", planet);
        }
        helper.succeed();
    }

    static final class Oxygen implements AtmosphereProvider {
        final Level level;
        final BlockPos root;
        AtmosphereBlob blob;
        int consumed;

        Oxygen(Level level, BlockPos root) {
            this.level = level;
            this.root = root;
        }

        // handed over in here: in the test class it would make Java load Space's interface even without Space
        void open() {
            AtmosphereHandler.registerAtmosphere(this);
        }

        void close() {
            AtmosphereHandler.unregisterAtmosphere(this);
        }

        @Override
        public Level atmosphereLevel() {
            return level;
        }

        @Override
        public int getMaxBlobRadius() {
            return 12;
        }

        @Override
        public BlockPos getRootPosition() {
            return root;
        }

        @Override
        public FluidType getFluidType() {
            return Fluids.OXYGEN;
        }

        @Override
        public double getFluidPressure() {
            return blob == null || blob.getBlobSize() == 0 ? 0 : 0.2;
        }

        @Override
        public void consume(int amount) {
            consumed += amount;
        }

        @Override
        public void produce(int amount) {
        }

        @Override
        public void onBlobCreated(AtmosphereBlob blob) {
            this.blob = blob;
        }
    }
}
