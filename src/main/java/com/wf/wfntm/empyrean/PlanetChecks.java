package com.wf.wfntm.empyrean;

import com.golem.spacemod.planet.math.CubeFace;
import com.golem.spacemod.planet.world.FaceLayout;
import com.golem.spacemod.planet.world.PlanetLevels;
import com.golem.spacemod.space.SpaceTime;
import com.mojang.logging.LogUtils;
import com.ntmspace.rocket.DriveBody;
import com.ntmspace.rocket.ItemVOTVdrive;
import com.ntmspace.registry.RocketItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/** The planet tests of {@link SpaceGameTests}, apart from it: their signatures only load with both mods present. */
final class PlanetChecks {
    /** What NTM: Space's own planets measure: middle height of every biome, and the share of the ground it covers. */
    private static final Map<String, Map<String, double[]>> SPACE = Map.of(
            "ike", Map.of("ike", new double[]{71, 1}),
            "minmus", Map.of("basins", new double[]{48, .51}, "hills", new double[]{70, .49}),
            "dres", Map.of("canyon", new double[]{48, .51}, "plains", new double[]{74, .49}),
            "moho", Map.of("plateau", new double[]{68, .29}, "lava_sea", new double[]{53, .28}, "basalt", new double[]{63, .13}, "crag", new double[]{66, .31}),
            "duna", Map.of("polar_hills", new double[]{78, .42}, "hills", new double[]{72, .15}, "polar", new double[]{72, .14},
                    "lowlands", new double[]{55, .13}, "plains", new double[]{68, .15}),
            "eve", Map.of("river", new double[]{58, .01}, "seismic_plains", new double[]{69, .03}, "ocean", new double[]{56, .35},
                    "mountains", new double[]{72, .27}, "plains", new double[]{67, .34}),
            "laythe", Map.of("coast", new double[]{57, .45}, "polar", new double[]{63, .04}, "ocean", new double[]{34, .29}, "islands", new double[]{70, .23}),
            "tekto", Map.of("vinyl_sands", new double[]{72, .2}, "forest", new double[]{72, .26}, "tetrachloric_river", new double[]{57, .02},
                    "halogen_hills", new double[]{72, .25}, "polyvinyl_plains", new double[]{68, .27}));

    private PlanetChecks() {
    }

    static ServerLevel level(GameTestHelper helper, String planet) {
        return helper.getLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("ntmspace", planet)));
    }

    /** Biomes and heights as NTM: Space's, ground that meets itself over every edge, ores and caves in it, valid landings, one clock. */
    static void ground(GameTestHelper helper, String planet) {
        ServerLevel level = level(helper, planet);
        FaceLayout layout = PlanetLevels.geometry(level).layout();
        int n = layout.faceSize();
        var generator = level.getChunkSource().getGenerator();
        var random = level.getChunkSource().randomState();

        // ground without its sea, as Space's numbers are
        Map<String, List<Integer>> heights = new TreeMap<>();
        Random dice = new Random(7);
        var stone = ((PlanetGenerator) generator).generatorSettings().value().defaultBlock();
        for (int i = 0; i < 3000; i++) {
            CubeFace face = CubeFace.values()[i % 6];
            int x = layout.worldX(face, dice.nextInt(n));
            int z = layout.worldZ(face, dice.nextInt(n));
            var column = generator.getBaseColumn(x, z, level, random);
            int y = 200;
            while (y > 0 && column.getBlock(y) != stone) {
                y--;
            }
            String biome = generator.getBiomeSource().getNoiseBiome(x >> 2, 0, z >> 2, random.sampler()).unwrapKey().orElseThrow().location().getPath();
            heights.computeIfAbsent(biome.replace(planet + "_", ""), name -> new ArrayList<>()).add(y + 1);
        }
        StringBuilder report = new StringBuilder();
        List<String> off = new ArrayList<>();
        SPACE.get(planet).forEach((biome, space) -> {
            List<Integer> all = heights.getOrDefault(biome, List.of(0));
            Collections.sort(all);
            int middle = all.get(all.size() / 2);
            double share = all.size() / 3000.0;
            report.append(String.format("%n  %s: %.2f of it (Space %.2f), y %d %d %d (Space's middle %.0f)", biome, share, space[1],
                    all.get(all.size() / 10), middle, all.get(all.size() * 9 / 10), space[0]));
            if (Math.abs(middle - space[0]) > 6 || Math.abs(share - space[1]) > .12) {
                off.add(biome);
            }
        });

        // steps between neighbouring columns: over an edge, and just inside it. Mean, worst, and how many are cliffs
        double[] over = new double[3];
        double[] inside = new double[3];
        int samples = 0;
        for (CubeFace face : CubeFace.values()) {
            for (int along = 200; along < n - 200; along += n / 120) {
                for (int[] step : new int[][]{{0, along, -1, 0}, {n - 1, along, 1, 0}, {along, 0, 0, -1}, {along, n - 1, 0, 1}}) {
                    int x = layout.worldX(face, step[0]);
                    int z = layout.worldZ(face, step[1]);
                    FaceLayout.Location there = layout.locate(x + step[2], z - step[3]);
                    tally(over, height(level, x, z) - height(level, layout.worldX(there.source(), there.si()), layout.worldZ(there.source(), there.sj())));
                    tally(inside, height(level, x - 9 * step[2], z + 9 * step[3]) - height(level, x - 10 * step[2], z + 10 * step[3]));
                    samples++;
                }
            }
        }
        double edgeMean = over[0] / samples;
        double insideMean = inside[0] / samples;

        // finished ground: the real chunks on both sides of an edge
        Map<String, Integer> blocks = new TreeMap<>();
        double[] built = new double[3];
        StringBuilder cliffs = new StringBuilder();
        double[] builtInside = new double[3];
        long start = System.nanoTime();
        for (int along = 0; along < 6; along++) {
            int x = layout.worldX(CubeFace.POS_Y, n - 1);
            int z = layout.worldZ(CubeFace.POS_Y, n / 8 + along * (n / 8));
            LevelChunk here = level.getChunk(x >> 4, z >> 4);
            for (int i = 0; i < 16; i++) {
                int at = (z & ~15) + i;
                FaceLayout.Location there = layout.locate(x + 1, at);
                int tx = layout.worldX(there.source(), there.si());
                int tz = layout.worldZ(there.source(), there.sj());
                int step = top(level, x, at) - top(level, tx, tz);
                tally(built, step);
                if (Math.abs(step) > 8) {
                    cliffs.append(String.format(" %d,%d %d(%d)/%d(%d)", x, at, top(level, x, at), height(level, x, at), top(level, tx, tz), height(level, tx, tz)));
                }
                tally(builtInside, top(level, x - 7, at) - top(level, x - 8, at));
            }
            for (BlockPos pos : BlockPos.betweenClosed(here.getPos().getBlockAt(0, 0, 0), here.getPos().getBlockAt(15, 120, 15))) {
                var state = here.getBlockState(pos);
                String id = state.isAir() ? pos.getY() < 45 ? "cave" : "air" : BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                blocks.merge(id, 1, Integer::sum);
            }
        }
        long built12 = (System.nanoTime() - start) / 1_000_000;
        LogUtils.getLogger().info("planet {}: of " + samples + " edge step mean {} worst {} cliffs {}, inside {} worst {} cliffs {}; built edge {} worst {}, inside {} worst {}; {} ms{}\n  {}\n  cliffs{}", planet,
                String.format("%.2f", edgeMean), over[1], over[2], String.format("%.2f", insideMean), inside[1], inside[2], String.format("%.2f", built[0] / 96), built[1],
                String.format("%.2f", builtInside[0] / 96), builtInside[1], built12, report, blocks, cliffs);
        helper.assertTrue(off.isEmpty(), planet + " unlike Space's: " + off + report);
        helper.assertTrue(edgeMean <= insideMean * 1.5 + .1 && over[2] <= inside[2] * 1.5 + 10, planet + " edge steps " + edgeMean + ", inside " + insideMean);
        helper.assertTrue(blocks.keySet().stream().anyMatch(id -> id.contains("ore")), planet + " ores: " + blocks.keySet());

        for (int i = 0; i < 500; i++) {
            ItemStack drive = new ItemStack(RocketItems.drive(DriveBody.valueOf(planet.toUpperCase(java.util.Locale.ROOT))));
            var rolled = ItemVOTVdrive.getApproximateDestination(drive, helper.getLevel().getRandom());
            helper.assertTrue(layout.onFace(rolled.x - 128, rolled.z - 128) && layout.onFace(rolled.x + 128, rolled.z + 128),
                    planet + " landing at " + rolled.x + ", " + rolled.z);
        }
        helper.assertTrue(level.getTimeOfDay(0) == level.dimensionType().timeOfDay(level.getDayTime())
                && SpaceTime.dayTime(level.dimension().location(), 50_000) != 50_000, planet + " has a day of its own");
    }

    private static void tally(double[] steps, int step) {
        steps[0] += Math.abs(step);
        steps[1] = Math.max(steps[1], Math.abs(step));
        steps[2] += Math.abs(step) > 3 ? 1 : 0;
    }

    private static int height(ServerLevel level, int x, int z) {
        return level.getChunkSource().getGenerator().getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, level.getChunkSource().randomState());
    }

    private static int top(ServerLevel level, int x, int z) {
        return level.getChunk(x >> 4, z >> 4).getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
    }
}
