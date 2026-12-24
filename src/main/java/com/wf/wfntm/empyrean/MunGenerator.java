package com.wf.wfntm.empyrean;

import com.golem.spacemod.planet.world.PlanetSettings;
import com.golem.spacemod.planet.world.gen.CubePlanetChunkGenerator;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.ntmspace.world.gen.legacy.Block17;
import com.ntmspace.world.gen.legacy.MunTerrain17;
import com.ntmspace.world.populate.Populate17;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

/** The Mun as a cube planet: its shape from {@code wfntm:mun}'s noise, its caves, ores and deposits NTM: Space's own. */
public final class MunGenerator extends CubePlanetChunkGenerator {
    public static final MapCodec<MunGenerator> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource),
            NoiseGeneratorSettings.CODEC.fieldOf("settings").forGetter(g -> g.originalSettings),
            PlanetSettings.CODEC.fieldOf("planet").forGetter(g -> g.geometry.settings())
    ).apply(i, MunGenerator::new));

    private Caves caves;

    public MunGenerator(BiomeSource biomes, Holder<NoiseGeneratorSettings> settings, PlanetSettings planet) {
        super(biomes, settings, planet);
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public CubePlanetChunkGenerator withPlanet(PlanetSettings planet) {
        return new MunGenerator(biomeSource, originalSettings, planet);
    }

    @Override
    public void applyCarvers(WorldGenRegion level, long seed, RandomState random, BiomeManager biomes,
                             StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step) {
        if (isFace(chunk)) {
            caves(seed).carve(chunk);
        }
    }

    private synchronized Caves caves(long seed) {
        if (caves == null || caves.seed() != seed) {
            caves = new Caves(seed);
        }
        return caves;
    }

    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
        super.applyBiomeDecoration(level, chunk, structures);
        if (isFace(chunk)) {
            Populate17.populate(Populate17.Body.MUN, level, level.getSeed(), chunk.getPos().x, chunk.getPos().z, null, this);
        }
    }

    /**
     * Space's cave, ravine and brine generators, run on ground that is there already.
     * shortcut: they go by flat chunk coordinates, so a cave stops at a cube edge; carve on the sphere if that shows.
     */
    private static final class Caves extends MunTerrain17 {
        /** NTM: Space's default: a brine bubble every 100th chunk. */
        private static final int BRINE = 100;

        private Caves(long seed) {
            super(seed, BRINE);
        }

        private synchronized void carve(ChunkAccess chunk) {
            Block17[] before = new Block17[65536];
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int i = 0; i < before.length; i++) {
                Block block = chunk.getBlockState(at(at, chunk, i)).getBlock();
                before[i] = block == Blocks.AIR ? null : of(block);
            }
            Block17[] after = before.clone();
            byte[] metas = new byte[after.length];
            brine.setMetas(metas);
            caveGenV3.generate(this, chunk.getPos().x, chunk.getPos().z, after);
            rgen.generate(this, chunk.getPos().x, chunk.getPos().z, after);
            brine.generate(this, chunk.getPos().x, chunk.getPos().z, after);
            for (int i = 0; i < after.length; i++) {
                if (after[i] != before[i]) {
                    chunk.setBlockState(at(at, chunk, i), state(after[i], metas[i] & 255), false);
                }
            }
        }

        private static BlockPos at(BlockPos.MutableBlockPos at, ChunkAccess chunk, int i) {
            return at.set(chunk.getPos().getBlockX(i >> 12), i & 255, chunk.getPos().getBlockZ(i >> 8 & 15));
        }

        private static Block17 of(Block block) {
            String id = BuiltInRegistries.BLOCK.getKey(block).toString();
            for (Block17 known : new Block17[]{Block17.MOON_ROCK, Block17.MOON_TURF, Block17.BASALT}) {
                if (known.id.equals(id)) {
                    return known;
                }
            }
            return Block17.BEDROCK;
        }

        private static BlockState state(Block17 block, int meta) {
            if (block == null) {
                return Blocks.AIR.defaultBlockState();
            }
            String id = block.id(meta);
            return id.contains("[") ? com.hbm.util.SavedIds.stateFromName(id, null)
                    : BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).defaultBlockState();
        }
    }
}
