package com.wf.wfntm.empyrean;

import com.golem.spacemod.planet.math.FaceTopology;
import com.golem.spacemod.planet.math.FaceTopology.EdgeTransform;
import com.golem.spacemod.planet.math.FaceTopology.Side;
import com.golem.spacemod.planet.world.FaceLayout;
import com.golem.spacemod.planet.world.PlanetGeometry;
import com.ntmspace.world.LayeredBodies;
import com.ntmspace.world.gen.legacy.Block17;
import com.ntmspace.world.gen.legacy.CelestialTerrain17;
import com.ntmspace.world.gen.legacy.CraterGeometry;
import com.ntmspace.world.gen.legacy.MapGen17;
import com.wf.wfntm.mixin.ntmspace.SpaceFeatureAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.minecraft.world.phys.Vec3;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/** What NTM: Space's terrain for one planet asks its flat world for, answered from the cube planet instead. */
public final class CubeGround {
    /** Blocks from an edge over which caves cut from noise turn into the next face's. */
    private static final int BLEND = 32;

    /** A chunk near an edge as the face over it numbers it, that face running on flat past the edge. */
    private record Beyond(EdgeTransform edge, int chunkX, int chunkZ) {
    }

    private final PlanetGeometry planet;
    private final BiomeSource biomes;
    private final RandomState random;
    private final NoiseGeneratorSettings settings;
    private final Map<String, Integer> ids = new HashMap<>();
    private final SimplexNoise[] steps = new SimplexNoise[4];
    /**
     * The chunk being built, whose noise terrain is there already. Set and read under the terrain's lock. None when a ruin
     * asks how some other ground lies.
     */
    @Nullable
    ChunkAccess chunk;
    /** The noise terrain of a column, wherever there is no chunk to read it from. */
    private final BiFunction<Integer, Integer, NoiseColumn> columns;
    /** The face whose frame the terrain is working in while that is not the chunk's own. */
    private Beyond over;

    CubeGround(PlanetGeometry planet, BiomeSource biomes, RandomState random, NoiseGeneratorSettings settings, String body, long seed,
               BiFunction<Integer, Integer, NoiseColumn> columns) {
        this.columns = columns;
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
    public void blocks(CelestialTerrain17 terrain, int chunkX, int chunkZ, Block17[] blocks) {
        if (chunk == null && !starts(chunkX, chunkZ)) {
            return;
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        NoiseColumn column = null;
        for (int i = 0; i < blocks.length; i++) {
            if (chunk == null && (i & 255) == 0) {
                column = columns.apply(chunkX * 16 + (i >> 12), chunkZ * 16 + (i >> 8 & 15));
            }
            BlockState state = column != null ? column.getBlock(i & 255) : chunk.getBlockState(PlanetGenerator.at(at, chunk, i));
            blocks[i] = state.isAir() ? null : state == settings.defaultBlock() ? terrain.stoneBlock() : terrain.seaBlock();
        }
    }

    /** NTM: Space's number for the biome of a column. */
    public int biome(int x, int z) {
        if (over != null && !planet.layout().onFace(x, z)) {
            double[] back = across(FaceTopology.edge(over.edge.to(), over.edge.arrivalSide()), x + .5, z + .5);
            x = (int) Math.floor(back[0]);
            z = (int) Math.floor(back[1]);
        }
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

    /** Where a point of a face, or past the edge of it, is in the frame of the face over that edge. */
    private double[] across(EdgeTransform edge, double x, double z) {
        FaceLayout layout = planet.layout();
        double half = layout.faceSize() / 2.0;
        double[] at = layout.faceCoords(edge.from(), x, z);
        double[] there = edge.mapPoint(at[0] / half - 1, at[1] / half - 1);
        return layout.world(edge.to(), (there[0] + 1) * half, (there[1] + 1) * half);
    }

    private double toEdge(EdgeTransform edge, double x, double z) {
        double[] at = planet.layout().faceCoords(edge.from(), x, z);
        int size = planet.layout().faceSize();
        return switch (edge.side()) {
            case POS_U -> size - at[0];
            case NEG_U -> at[0];
            case POS_V -> size - at[1];
            case NEG_V -> at[1];
        };
    }

    /** A chunk in the frames of the faces whose edge is within {@code range} chunks of it. */
    private List<Beyond> beyond(int chunkX, int chunkZ, int range) {
        List<Beyond> all = new ArrayList<>();
        double x = chunkX * 16 + 8, z = chunkZ * 16 + 8;
        for (Side side : Side.values()) {
            EdgeTransform edge = FaceTopology.edge(planet.layout().regionOf((int) x, (int) z), side);
            if (toEdge(edge, x, z) < range * 16) {
                double[] there = across(edge, x, z);
                all.add(new Beyond(edge, (int) Math.floor(there[0] / 16), (int) Math.floor(there[1] / 16)));
            }
        }
        return all;
    }

    /** Whether a cave or deposit may start in a chunk: past an edge {@link #reachOver} starts the next face's instead. */
    public boolean starts(int chunkX, int chunkZ) {
        return planet.layout().onFace(chunkX * 16, chunkZ * 16);
    }

    /**
     * What starts on the faces over the near edges and reaches this chunk, built as those faces build it.
     * shortcut: over one edge, so round a cube corner a cave still ends at the second
     */
    public void reachOver(MapGen17 feature, long seed, int chunkX, int chunkZ, Block17[] blocks) {
        SpaceFeatureAccessor open = (SpaceFeatureAccessor) feature;
        int range = open.wfntm$range();
        byte[] metas = open.wfntm$metas();
        for (Beyond next : beyond(chunkX, chunkZ, range)) {
            int[] columns = new int[256];
            for (int i = 0; i < 256; i++) {
                double[] there = across(next.edge, chunkX * 16 + (i >> 4) + .5, chunkZ * 16 + (i & 15) + .5);
                columns[i] = ((int) Math.floor(there[0]) & 15) << 4 | (int) Math.floor(there[1]) & 15;
            }
            Block17[] turned = new Block17[blocks.length];
            byte[] turnedMetas = metas == null ? null : new byte[metas.length];
            for (int i = 0; i < 256; i++) {
                System.arraycopy(blocks, i << 8, turned, columns[i] << 8, 256);
                if (metas != null) {
                    System.arraycopy(metas, i << 8, turnedMetas, columns[i] << 8, 256);
                }
            }
            over = next;
            open.wfntm$setMetas(turnedMetas);
            Random random = open.wfntm$rand();
            random.setSeed(seed);
            long byX = random.nextLong(), byZ = random.nextLong();
            for (int x = next.chunkX - range; x <= next.chunkX + range; x++) {
                for (int z = next.chunkZ - range; z <= next.chunkZ + range; z++) {
                    if (starts(x, z)) {
                        random.setSeed(x * byX ^ z * byZ ^ seed);
                        open.wfntm$build(x, z, next.chunkX, next.chunkZ, turned);
                    }
                }
            }
            open.wfntm$setMetas(metas);
            over = null;
            for (int i = 0; i < 256; i++) {
                System.arraycopy(turned, columns[i] << 8, blocks, i << 8, 256);
                if (metas != null) {
                    System.arraycopy(turnedMetas, columns[i] << 8, metas, i << 8, 256);
                }
            }
        }
    }

    /**
     * The noise Space cuts caves by, 5 x 5 columns of 33: at an edge half this face's and half the next one's, so that
     * both sides cut the same.
     */
    public void blendNoise(int chunkX, int chunkZ, Supplier<double[]> noise, BiConsumer<Integer, Integer> sample) {
        List<Beyond> near = beyond(chunkX, chunkZ, BLEND / 16);
        List<double[]> theirs = new ArrayList<>();
        for (Beyond next : near) {
            over = next;
            sample.accept(next.chunkX, next.chunkZ);
            over = null;
            theirs.add(noise.get().clone());
        }
        sample.accept(chunkX, chunkZ);
        double[] own = noise.get();
        for (int i = 0; i < near.size(); i++) {
            Beyond next = near.get(i);
            for (int column = 0; column < 25; column++) {
                double x = chunkX * 16 + column / 5 * 4, z = chunkZ * 16 + column % 5 * 4;
                double share = Math.max(0, 1 - toEdge(next.edge, x, z) / BLEND) / 2;
                double[] there = across(next.edge, x, z);
                int from = ((int) Math.round(there[0] - next.chunkX * 16) / 4 * 5 + (int) Math.round(there[1] - next.chunkZ * 16) / 4) * 33;
                for (int y = 0; y < 33; y++) {
                    own[column * 33 + y] += (theirs.get(i)[from + y] - own[column * 33 + y]) * share;
                }
            }
        }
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
