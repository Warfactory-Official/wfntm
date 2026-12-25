package com.wf.wfntm.world;

import com.mojang.logging.LogUtils;
import com.wf.wflib.world.api.RockLayers;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.ReplaceBlockConfiguration;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.WeakHashMap;

/**
 * Ore heights in a Warfactory world. Its rock layers follow the surface, with rock players cannot break from 64 blocks
 * down, while ores are authored at fixed heights. NTM's were written for 1.7, whose surface was at y 64: they keep their
 * depth below the surface, which lands all of them just above that rock. Vanilla's go through WFLib's own ore frame.
 * Everything here does nothing in a world without rock layers.
 */
public final class NtmOres {

    /** 1.7's surface height. */
    private static final int LEGACY_SURFACE = 64;

    /** 1.7's gaussian spread of the coltan deposit, and the furthest its veins reach from the centre. */
    public static final double COLTAN_SPREAD = 1500;
    private static final int COLTAN_REACH = 750;

    /** The surface points a worker thread last asked for: features ask block by block, and each is costly to work out. */
    private record Surface(DensityFunction of, ThreadLocal<Points> points) implements DensityFunction.SimpleFunction {
        private record Points(long[] at, double[] y) {
        }

        private Surface(DensityFunction of) {
            this(of, ThreadLocal.withInitial(() -> {
                long[] at = new long[4096];
                Arrays.fill(at, Long.MIN_VALUE);
                return new Points(at, new double[4096]);
            }));
        }

        @Override
        public double compute(FunctionContext context) {
            Points known = points.get();
            int slot = context.blockX() >> 2 & 63 | (context.blockZ() >> 2 & 63) << 6;
            long at = ChunkPos.asLong(context.blockX(), context.blockZ());
            if (known.at[slot] != at) {
                known.y[slot] = of.compute(context);
                known.at[slot] = at;
            }
            return known.y[slot];
        }

        @Override
        public double minValue() {
            return of.minValue();
        }

        @Override
        public double maxValue() {
            return of.maxValue();
        }

        @Override
        public KeyDispatchDataCodec<? extends DensityFunction> codec() {
            return of.codec();
        }
    }

    private record Rock(RockLayers layers, Surface surface) {
        private double surface(int x, int z) {
            return RockLayers.column(surface, x, z);
        }
    }

    private record Level(@Nullable Rock rock, int @Nullable [] coltan) {
    }

    private static final Map<ServerLevel, Level> LEVELS = Collections.synchronizedMap(new WeakHashMap<>());

    private NtmOres() {
    }

    private static Level level(ServerLevel level) {
        Level known = LEVELS.get(level);
        if (known == null) {
            Rock rock = !level.registryAccess().registry(RockLayers.REGISTRY).isPresent() ? null : RockLayers.of(level)
                    .map(l -> new Rock(l, new Surface(l.surface(level.getChunkSource().randomState())))).orElse(null);
            known = new Level(rock, rock == null ? null : findColtan(level, rock));
            LEVELS.put(level, known);
            if (rock != null) {
                LogUtils.getLogger().debug("Coltan deposit in {}: {}", level.dimension().location(), Arrays.toString(known.coltan));
            }
        }
        return known;
    }

    /** Whether this level's rock follows the surface. */
    public static boolean layered(WorldGenLevel level) {
        return level(level.getLevel()).rock != null;
    }

    /** How far to lift something NTM places at a 1.7 height in this column. */
    public static int lift(WorldGenLevel level, int x, int z) {
        Rock rock = level(level.getLevel()).rock;
        return rock == null ? 0 : Mth.floor(rock.surface(x, z)) - LEGACY_SURFACE;
    }

    /** The height an ore placed at {@code y} belongs at in this column; anything but an ore keeps its height. */
    public static int height(WorldGenLevel level, FeatureConfiguration config, int x, int y, int z) {
        BlockState ore = config instanceof OreConfiguration c && !c.targetStates.isEmpty() ? c.targetStates.getFirst().state
                : config instanceof ReplaceBlockConfiguration c && !c.targetStates.isEmpty() ? c.targetStates.getFirst().state : null;
        Rock rock = ore == null ? null : level(level.getLevel()).rock;
        if (rock == null) {
            return y;
        }
        if (BuiltInRegistries.BLOCK.getKey(ore.getBlock()).getNamespace().equals("hbm")) {
            // below 0 is the port's second band at the world's floor: it stays down there, for machines
            return y < 0 ? y : y + lift(level, x, z);
        }
        // above the frame is vanilla's mountain ore, already where it belongs
        return y > rock.layers.oreFrame().surface() ? y : rock.layers.oreY(y, rock.surface(x, z));
    }

    /** Where this world's one coltan deposit is centred, {@code {x, z}}; null: where 1.7 puts it. */
    public static int @Nullable [] coltan(ServerLevel level) {
        return level(level).coltan;
    }

    /** Coltan lies in the equatorial rainforest: the first draw with jungle and dry land all round, else the first on land. */
    private static int[] findColtan(ServerLevel level, Rock rock) {
        RandomState state = level.getChunkSource().randomState();
        int sea = level.getChunkSource().getGenerator().getSeaLevel();
        Random random = new Random(level.getSeed() + 5);
        int[] dry = null;
        for (int i = 0; i < 4000; i++) {
            int x = random.nextInt(-18000, 18001);
            int z = random.nextInt(-3000, 3001);
            boolean land = true;
            for (int[] side : List.of(new int[] {0, 0}, new int[] {1, 0}, new int[] {-1, 0}, new int[] {0, 1}, new int[] {0, -1})) {
                land &= rock.surface(x + side[0] * COLTAN_REACH / 2, z + side[1] * COLTAN_REACH / 2) > sea + 2;
            }
            if (!land) {
                continue;
            }
            Holder<Biome> biome = level.getChunkSource().getGenerator().getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x),
                    QuartPos.fromBlock(Mth.floor(rock.surface(x, z))), QuartPos.fromBlock(z), state.sampler());
            if (biome.is(BiomeTags.IS_JUNGLE)) {
                return new int[] {x, z};
            }
            if (dry == null) {
                dry = new int[] {x, z};
            }
        }
        return dry;
    }
}
