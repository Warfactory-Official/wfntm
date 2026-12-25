package com.wf.wfntm.empyrean;

import com.golem.spacemod.planet.world.PlanetGeometry;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.wf.wfntm.empyrean.Geology.Channel;
import com.wf.wfntm.empyrean.Geology.Style;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One reading of a planet's {@link Geology} as a function of x and z.
 *
 * @param noise only tells worlds apart ({@code minecraft:continentalness}), as in {@link SphereCraters}
 * @param planet null until Empyrean puts the function on a planet, where it is 0
 */
public record GeologyDensity(NoiseHolder noise, Channel channel, Style style, PlanetGeometry planet)
        implements DensityFunction.SimpleFunction {
    private static final MapCodec<Style> STYLE = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.intRange(1, 64).fieldOf("plates").forGetter(Style::plates),
            Codec.doubleRange(0, 1).fieldOf("land").forGetter(Style::land),
            Codec.DOUBLE.optionalFieldOf("tilt", 0.0).forGetter(Style::tilt),
            Codec.DOUBLE.optionalFieldOf("rough", 1.0).forGetter(Style::rough),
            Codec.intRange(0, 64).optionalFieldOf("basins", 0).forGetter(Style::basins),
            Codec.DOUBLE.optionalFieldOf("basin_size", .5).forGetter(Style::basinSize),
            Codec.intRange(0, 64).optionalFieldOf("shields", 0).forGetter(Style::shields),
            Codec.DOUBLE.optionalFieldOf("shield_size", .1).forGetter(Style::shieldSize)
    ).apply(i, Style::new));
    private static final Codec<Channel> CHANNEL = Codec.stringResolver(channel -> channel.name().toLowerCase(Locale.ROOT),
            name -> Arrays.stream(Channel.values()).filter(channel -> channel.name().equalsIgnoreCase(name)).findFirst().orElse(null));
    public static final KeyDispatchDataCodec<GeologyDensity> CODEC = KeyDispatchDataCodec.of(
            RecordCodecBuilder.<GeologyDensity>mapCodec(i -> i.group(
                    NoiseHolder.CODEC.fieldOf("noise").forGetter(GeologyDensity::noise),
                    CHANNEL.fieldOf("channel").forGetter(GeologyDensity::channel),
                    STYLE.forGetter(GeologyDensity::style)
            ).apply(i, (noise, channel, style) -> new GeologyDensity(noise, channel, style, null))));

    private record Key(long world, Style style) {
    }

    /** shortcut: never emptied, a few kilobytes for each planet of each world opened */
    private static final Map<Key, Geology> MADE = new ConcurrentHashMap<>();

    @Override
    public double compute(FunctionContext at) {
        if (planet == null) {
            return 0;
        }
        long world = Double.doubleToLongBits(noise.getValue(1234.5, 67.8, 910.1));
        double[] out = planet.direction(at.blockX(), at.blockZ());
        return MADE.computeIfAbsent(new Key(world, style), key -> new Geology(key.world, key.style)).at(channel, out[0], out[1], out[2]);
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        return visitor.apply(new GeologyDensity(visitor.visitNoise(noise), channel, style, planet));
    }

    @Override
    public double minValue() {
        return 0;
    }

    @Override
    public double maxValue() {
        return 1.2;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
}
