package com.wf.wfntm.empyrean;

import com.golem.spacemod.planet.world.PlanetSettings;
import com.golem.spacemod.planet.world.gen.CubePlanetChunkGenerator;
import com.golem.spacemod.planet.world.gen.SeamFeatures;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.ntmspace.world.DresChunkGenerator;
import com.ntmspace.world.DunaChunkGenerator;
import com.ntmspace.world.EveChunkGenerator;
import com.ntmspace.world.IkeChunkGenerator;
import com.ntmspace.world.LayeredChunkGenerator;
import com.ntmspace.world.LaytheChunkGenerator;
import com.ntmspace.world.MinmusChunkGenerator;
import com.ntmspace.world.MohoChunkGenerator;
import com.ntmspace.world.MunChunkGenerator;
import com.ntmspace.world.TektoChunkGenerator;
import com.ntmspace.world.gen.legacy.Block17;
import com.ntmspace.world.gen.legacy.CelestialTerrain17;
import com.ntmspace.world.gen.legacy.LayeredBodyTerrain17;
import com.ntmspace.world.structure.BodyStructures;
import dev.golem.core.world.CompatChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * One of NTM: Space's planets as a cube planet: shape and biomes from noise on the sphere, and everything on and in that
 * ground (surface, caves, craters, ores, plants) from Space's own generator for the planet.
 */
public final class PlanetGenerator extends CubePlanetChunkGenerator {
    private static final Map<String, Function<BiomeSource, CompatChunkGenerator>> BODIES = Map.of(
            "mun", MunChunkGenerator::new, "minmus", MinmusChunkGenerator::new, "duna", DunaChunkGenerator::new,
            "ike", IkeChunkGenerator::new, "eve", EveChunkGenerator::new, "moho", MohoChunkGenerator::new,
            "dres", DresChunkGenerator::new, "laythe", LaytheChunkGenerator::new, "tekto", TektoChunkGenerator::new);

    public static final MapCodec<PlanetGenerator> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource),
            NoiseGeneratorSettings.CODEC.fieldOf("settings").forGetter(g -> g.originalSettings),
            PlanetSettings.CODEC.fieldOf("planet").forGetter(g -> g.geometry.settings()),
            Codec.stringResolver(name -> name, name -> BODIES.containsKey(name) ? name : null).fieldOf("body").forGetter(g -> g.body)
    ).apply(i, PlanetGenerator::new));

    static Set<String> bodies() {
        return BODIES.keySet();
    }

    private static final LevelHeightAccessor HEIGHTS = LevelHeightAccessor.create(0, 256);
    private final String body;
    private Space space;

    record Space(long seed, CompatChunkGenerator generator, CelestialTerrain17 terrain, CubeGround ground) {
    }

    public PlanetGenerator(BiomeSource biomes, Holder<NoiseGeneratorSettings> settings, PlanetSettings planet, String body) {
        super(biomes, settings, planet);
        this.body = body;
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public CubePlanetChunkGenerator withPlanet(PlanetSettings planet) {
        return new PlanetGenerator(biomeSource, originalSettings, planet, body);
    }

    synchronized Space space(long seed, RandomState random) {
        if (space == null || space.seed != seed) {
            CompatChunkGenerator generator = BODIES.get(body).apply(biomeSource).useSeed(seed);
            CelestialTerrain17 terrain = switch (generator) {
                // Space rolls some shapes anew every time the game starts; here they stay, or they would tear
                case LayeredChunkGenerator layered -> layered.useSessionSeed(seed).terrain();
                case MunChunkGenerator mun -> mun.terrain();
                case IkeChunkGenerator ike -> ike.terrain();
                default -> throw new IllegalStateException(body);
            };
            CubeGround ground = new CubeGround(geometry, biomeSource, random, generatorSettings().value(), body, seed,
                    (x, z) -> super.getBaseColumn(x, z, HEIGHTS, random));
            ((CubeTerrain) terrain).wfntm$setGround(ground);
            space = new Space(seed, generator, terrain, ground);
        }
        return space;
    }

    /** Space's surface pass comes with its caves, in {@link #applyCarvers}. */
    @Override
    public void buildSurface(WorldGenRegion level, StructureManager structures, RandomState random, ChunkAccess chunk) {
    }

    @Override
    public void applyCarvers(WorldGenRegion level, long seed, RandomState random, BiomeManager biomes,
                             StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step) {
        if (!isFace(chunk)) {
            return;
        }
        Space on = space(level.getSeed(), random);
        CelestialTerrain17.Primer primer;
        Block17[] before = new Block17[65536];
        synchronized (on.terrain) {
            on.ground.chunk = chunk;
            on.ground.blocks(on.terrain, chunk.getPos().x, chunk.getPos().z, before);
            primer = on.terrain.provide(chunk.getPos().x, chunk.getPos().z);
            on.ground.chunk = null;
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < before.length; i++) {
            if (primer.blocks[i] == before[i] && primer.metas[i] == 0) {
                continue;
            }
            BlockState state = LayeredChunkGenerator.state(primer.blocks[i], primer.metas[i]);
            chunk.setBlockState(at(at, chunk, i), state, false);
            if (state.hasBlockEntity()) {
                CompoundTag tag = new CompoundTag();
                tag.putString("id", "DUMMY");
                tag.putInt("x", at.getX());
                tag.putInt("y", at.getY());
                tag.putInt("z", at.getZ());
                chunk.setBlockEntityNbt(tag);
            }
        }
    }

    /** Where entry {@code i} of a 1.7 chunk's block array is. */
    static BlockPos at(BlockPos.MutableBlockPos at, ChunkAccess chunk, int i) {
        return at.set(chunk.getPos().getBlockX(i >> 12), i & 255, chunk.getPos().getBlockZ(i >> 8 & 15));
    }

    /** As Empyrean's, with Space's generator in vanilla's place: it places the structures and biome features itself. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
        if (isFace(chunk)) {
            space(level.getSeed(), level.getLevel().getChunkSource().randomState()).generator.applyBiomeDecoration(level, chunk, structures);
            SeamFeatures.decorated(level.getLevel(), chunk);
            placePillars(chunk);
        }
    }

    /** The biome that decides which of Space's structures a chunk may have. */
    public BodyStructures.Biome structureBiome(BodyStructures.Body of, long seed, RandomState random, int chunkX, int chunkZ) {
        return space(seed, random).terrain instanceof LayeredBodyTerrain17 layered
                ? of.biomeOfLegacyId(layered.biomeIdAt(chunkX * 16 + 8, chunkZ * 16 + 8)) : of.biomeOfLegacyId(0);
    }

    /** How deep craters cut a column: {@code barrier}, unused without aquifers, holds it. They are dug after the noise. */
    private int cut(int x, int z, RandomState random) {
        return (int) random.router().barrierNoise().compute(new DensityFunction.SinglePointContext(x, 0, z));
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        return Math.max(1, super.getBaseHeight(x, z, type, level, random) - cut(x, z, random));
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        NoiseColumn column = super.getBaseColumn(x, z, level, random);
        int top = level.getMaxBuildHeight() - 1;
        while (top > 1 && column.getBlock(top).isAir()) {
            top--;
        }
        for (int cut = cut(x, z, random); cut > 0 && top > 1; cut--, top--) {
            column.setBlock(top, Blocks.AIR.defaultBlockState());
        }
        return column;
    }
}
