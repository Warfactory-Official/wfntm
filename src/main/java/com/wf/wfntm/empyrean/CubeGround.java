package com.wf.wfntm.empyrean;

import com.golem.spacemod.planet.world.FaceLayout;
import com.golem.spacemod.planet.world.PlanetGeometry;
import com.ntmspace.world.LayeredBodies;
import com.ntmspace.world.gen.legacy.Block17;
import com.ntmspace.world.gen.legacy.CelestialTerrain17;
import com.ntmspace.world.gen.legacy.CraterGeometry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** What NTM: Space's terrain for one planet asks its flat world for, answered from the cube planet instead. */
public final class CubeGround {
    private final PlanetGeometry planet;
    private final BiomeSource biomes;
    private final RandomState random;
    private final NoiseGeneratorSettings settings;
    private final Map<String, Integer> ids = new HashMap<>();
    private final SimplexNoise[] steps = new SimplexNoise[4];
    /** The chunk being built, whose noise terrain is there already. Set and read under the terrain's lock. */
    ChunkAccess chunk;

    CubeGround(PlanetGeometry planet, BiomeSource biomes, RandomState random, NoiseGeneratorSettings settings, String body, long seed) {
        this.planet = planet;
        this.biomes = biomes;
        this.random = random;
        this.settings = settings;
        LayeredBodies.Body layered = LayeredBodies.byName(body);
        if (layered != null) {
            layered.biomes().forEach((name, id) -> ids.put("ntmspace:" + body + "_" + name, id));
        }
        RandomSource source = RandomSource.create(seed);
        for (int i = 0; i < steps.length; i++) {
            steps[i] = new SimplexNoise(source);
        }
    }

    /** The planet's own noise terrain, in the terrain's blocks. */
    public void blocks(CelestialTerrain17 terrain, Block17[] blocks) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < blocks.length; i++) {
            BlockState state = chunk.getBlockState(PlanetGenerator.at(at, chunk, i));
            blocks[i] = state.isAir() ? null : state == settings.defaultBlock() ? terrain.stoneBlock() : terrain.seaBlock();
        }
    }

    /** NTM: Space's number for the biome of a column. */
    public int biome(int x, int z) {
        Holder<Biome> biome = biomes.getNoiseBiome(x >> 2, 0, z >> 2, random.sampler());
        Integer id = ids.get(biome.unwrapKey().orElseThrow().location().toString());
        if (id == null) {
            throw new IllegalStateException(biome + " is none of NTM: Space's biomes for this planet");
        }
        return id;
    }

    public int[] biomes(int chunkX, int chunkZ) {
        int[] all = new int[256];
        for (int x = 0; x < 16; x += 4) {
            for (int z = 0; z < 16; z += 4) {
                int id = biome(chunkX * 16 + x, chunkZ * 16 + z);
                for (int i = 0; i < 16; i++) {
                    all[x + (i & 3) + (z + (i >> 2)) * 16] = id;
                }
            }
        }
        return all;
    }

    /** NTM: Space's stepped noise (plateaus, cracks) on the sphere, so its steps meet over an edge. */
    public double steps(int x, int z, double scale) {
        double[] out = planet.direction(x, z);
        double sum = 0;
        for (int i = 0; i < steps.length; i++) {
            double size = planet.radius() * scale / (1 << i);
            sum += steps[i].getValue(out[0] * size, out[1] * size, out[2] * size) * (1 << i);
        }
        return sum;
    }

    /** Whether everything within {@code range} chunks of a chunk is on its own face. */
    public boolean clearOfEdges(int chunkX, int chunkZ, int range) {
        int reach = range * 16 + 16;
        int x = chunkX * 16;
        int z = chunkZ * 16;
        return planet.layout().onFace(x - reach, z - reach) && planet.layout().onFace(x + reach, z + reach);
    }

    /** Blocks from a column of a face to the nearest edge of it. */
    public int toEdge(int x, int z) {
        FaceLayout.Location at = planet.layout().locate(x, z);
        int last = planet.layout().faceSize() - 1;
        return Math.min(Math.min(at.si(), last - at.si()), Math.min(at.sj(), last - at.sj()));
    }

    /** NTM: Space's crater generator, with the craters of {@link SphereCraters}: dug from the top, then lined. */
    public void craters(int chance, int least, int most, Block17 floor, Block17 rock, Random random, int chunkX, int chunkZ, Block17[] blocks) {
        List<SphereCraters.Crater> near = SphereCraters.near(planet, SphereCraters.world(this.random), chance, least, most,
                SphereCraters.point(planet, chunkX * 16 + 8, chunkZ * 16 + 8), 16);
        if (near.isEmpty()) {
            return;
        }
        for (int column = 0; column < 256; column++) {
            Vec3 here = SphereCraters.point(planet, chunkX * 16 + (column >> 4), chunkZ * 16 + (column & 15));
            for (SphereCraters.Crater crater : near) {
                double distance = crater.centre().distanceTo(here);
                if (distance - random.nextInt(3) > crater.radius()) {
                    continue;
                }
                int top = column * 256 + 254;
                while (top > column * 256 && (blocks[top] == null || !blocks[top].isOpaqueCube() && !blocks[top].isLiquid())) {
                    top--;
                }
                int deepest = Math.max(0, (top & 255) - 5);
                int cut = (int) Math.clamp(CraterGeometry.depth(distance, crater.radius(), CraterGeometry.maximumDepth(crater.radius()), 4), 0, deepest);
                Block17 lining = distance + random.nextInt(3) <= crater.radius() / 3 ? floor : rock;
                for (int i = 0; i < cut + 3 && (top & 255) - i > 4; i++) {
                    blocks[top - i] = i < cut ? null : lining;
                }
            }
        }
    }
}
