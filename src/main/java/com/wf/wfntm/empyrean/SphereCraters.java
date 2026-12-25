package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.terrain.SphereDensity;
import com.golem.spacemod.planet.world.PlanetGeometry;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.ntmspace.world.gen.legacy.CraterGeometry;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * One size of a planet's craters: how deep they cut a column, NTM: Space's sizes, shape and numbers. They lie on the
 * sphere, so they cross cube edges and show from space.
 *
 * @param noise only tells worlds apart ({@code minecraft:continentalness}): a density function is never handed the seed
 * @param chance Space rolls one in this many chunks squared
 * @param planet null until Empyrean puts the function on a planet, where it is 0
 */
public record SphereCraters(NoiseHolder noise, int chance, int least, int most, PlanetGeometry planet)
        implements DensityFunction.SimpleFunction {
    public static final KeyDispatchDataCodec<SphereCraters> CODEC = KeyDispatchDataCodec.of(
            RecordCodecBuilder.<SphereCraters>mapCodec(i -> i.group(
                    NoiseHolder.CODEC.fieldOf("noise").forGetter(SphereCraters::noise),
                    Codec.intRange(1, 1024).fieldOf("chance").forGetter(SphereCraters::chance),
                    Codec.intRange(1, 1024).fieldOf("least").forGetter(SphereCraters::least),
                    Codec.intRange(2, 1024).fieldOf("most").forGetter(SphereCraters::most)
            ).apply(i, (noise, chance, least, most) -> new SphereCraters(noise, chance, least, most, null))));

    /** A crater's middle on the sphere at height 0, and its radius. */
    record Crater(Vec3 centre, double radius) {
    }

    static long world(RandomState random) {
        return Double.doubleToLongBits(random.getOrCreateNoise(Noises.CONTINENTALNESS).getValue(1234.5, 67.8, 910.1));
    }

    static Vec3 point(PlanetGeometry planet, int x, int z) {
        return SphereDensity.samplePoint(planet, x, 0, z, 1, 0);
    }

    /** The craters that reach within {@code reach} of a point: one in each cell of the grid the sphere passes through. */
    static List<Crater> near(PlanetGeometry planet, long world, int chance, int least, int most, Vec3 here, double reach) {
        int cell = chance * 16;
        // a crater is rolled up to half a cell over or under the ground it is then moved to
        double far = most + reach + cell / 2.0;
        // the large ones must not sit on the small ones' rolls
        long salt = most > 64 ? ~world : world;
        List<Crater> near = new ArrayList<>();
        for (int x = Mth.floor((here.x - far) / cell); x <= Mth.floor((here.x + far) / cell); x++) {
            for (int y = Mth.floor((here.y - far) / cell); y <= Mth.floor((here.y + far) / cell); y++) {
                for (int z = Mth.floor((here.z - far) / cell); z <= Mth.floor((here.z + far) / cell); z++) {
                    // too far from the ground whatever is rolled: a cell reaches less than 0.87 of its size from its middle
                    if (Math.abs(new Vec3(x + 0.5, y + 0.5, z + 0.5).length() * cell - planet.radius()) > 1.37 * cell) {
                        continue;
                    }
                    RandomSource random = RandomSource.create(salt ^ Mth.getSeed(x, y, z));
                    Vec3 centre = new Vec3(x + random.nextDouble(), y + random.nextDouble(), z + random.nextDouble()).scale(cell);
                    if (Math.abs(centre.length() - planet.radius()) > cell / 2.0) {
                        continue;
                    }
                    Crater crater = new Crater(centre.scale(planet.radius() / centre.length()), least + random.nextInt(most - least));
                    if (crater.centre.distanceTo(here) < crater.radius + reach) {
                        near.add(crater);
                    }
                }
            }
        }
        return near;
    }

    @Override
    public double compute(FunctionContext at) {
        if (planet == null) {
            return 0;
        }
        Vec3 here = point(planet, at.blockX(), at.blockZ());
        long world = Double.doubleToLongBits(noise.getValue(1234.5, 67.8, 910.1));
        double depth = 0;
        for (Crater crater : near(planet, world, chance, least, most, here, 0)) {
            depth += CraterGeometry.depth(crater.centre.distanceTo(here), crater.radius, CraterGeometry.maximumDepth(crater.radius), 4);
        }
        return depth;
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        return visitor.apply(new SphereCraters(visitor.visitNoise(noise), chance, least, most, planet));
    }

    @Override
    public double minValue() {
        return 0;
    }

    @Override
    public double maxValue() {
        return 320;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
}
