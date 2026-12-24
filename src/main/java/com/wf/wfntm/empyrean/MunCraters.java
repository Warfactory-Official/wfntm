package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.terrain.SphereDensity;
import com.golem.spacemod.planet.world.PlanetGeometry;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.ntmspace.world.gen.legacy.CraterGeometry;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.phys.Vec3;

/**
 * The Mun's craters as terrain: minus how deep they cut at a column, over 64, NTM: Space's sizes, shape and numbers. They
 * lie on the sphere, so they cross cube edges and show from space.
 *
 * @param noise only tells worlds apart: a density function is handed the world's noises, never its seed
 * @param planet null until Empyrean puts the function on a planet, where it is 0
 */
public record MunCraters(NoiseHolder noise, PlanetGeometry planet) implements DensityFunction.SimpleFunction {
    public static final KeyDispatchDataCodec<MunCraters> CODEC = KeyDispatchDataCodec.of(
            RecordCodecBuilder.<MunCraters>mapCodec(i -> i.group(
                    NoiseHolder.CODEC.fieldOf("noise").forGetter(MunCraters::noise)
            ).apply(i, noise -> new MunCraters(noise, null))));

    @Override
    public double compute(FunctionContext at) {
        if (planet == null) {
            return 0;
        }
        Vec3 here = SphereDensity.samplePoint(planet, at.blockX(), 0, at.blockZ(), 1, 0);
        long world = Double.doubleToLongBits(noise.getValue(1234.5, 67.8, 910.1));
        // Space rolls a small one in 36 chunks and a large one in 4096: one per 96 and per 1024 blocks squared
        return -(depth(here, world, 96, 8, 32) + depth(here, ~world, 1024, 96, 128)) / 64;
    }

    /** The deepest cut at a point by craters of these radii, one in each cell of the grid the sphere's surface passes through. */
    private double depth(Vec3 here, long world, int cell, int least, int most) {
        double deepest = 0;
        for (int x = floor(here.x - most, cell); x <= floor(here.x + most, cell); x++) {
            for (int y = floor(here.y - most, cell); y <= floor(here.y + most, cell); y++) {
                for (int z = floor(here.z - most, cell); z <= floor(here.z + most, cell); z++) {
                    RandomSource random = RandomSource.create(world ^ net.minecraft.util.Mth.getSeed(x, y, z));
                    Vec3 centre = new Vec3(x + random.nextDouble(), y + random.nextDouble(), z + random.nextDouble()).scale(cell);
                    double height = centre.length() - planet.radius();
                    if (Math.abs(height) > cell / 2.0) {
                        continue;
                    }
                    double distance = centre.scale(planet.radius() / centre.length()).distanceTo(here);
                    double radius = least + random.nextInt(most - least);
                    if (distance < radius) {
                        deepest = Math.max(deepest,
                                CraterGeometry.depth(distance, radius, CraterGeometry.maximumDepth(radius), 4));
                    }
                }
            }
        }
        return deepest;
    }

    private static int floor(double at, int cell) {
        return (int) Math.floor(at / cell);
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        return visitor.apply(new MunCraters(visitor.visitNoise(noise), planet));
    }

    @Override
    public double minValue() {
        return -(32 + 128) * 0.35 / 64;
    }

    @Override
    public double maxValue() {
        return 0;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
}
