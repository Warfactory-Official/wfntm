package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.satellite.Orbit;
import com.golem.spacemod.api.satellite.OrbitContext;
import com.golem.spacemod.api.satellite.OrbitType;
import com.golem.spacemod.api.satellite.OrbitalMechanics;
import com.golem.spacemod.planet.math.Vec3;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * Low over one place of the equator, held there and moved to another by the station's own engines: Empyrean's space turns with the body, so
 * a station that went round at its true speed would pass a player there by hundreds of blocks a second.
 *
 * @param longitude radians east of the prime meridian, where it rests or sets out from
 * @param altitude  blocks over the ground
 * @param turn      radians it goes round to the east, 0 at rest
 * @param start     the tick it sets out
 * @param duration  ticks it takes, 0 at rest
 */
public record StationOrbit(double longitude, double altitude, double turn, long start, int duration) implements Orbit {
    /** Ticks to the other side of any planet. */
    private static final int HALF_ROUND = 12000;
    static final OrbitType<StationOrbit> TYPE = new OrbitType<>(RecordCodecBuilder.<StationOrbit>mapCodec(orbit -> orbit.group(
            Codec.DOUBLE.fieldOf("longitude").forGetter(StationOrbit::longitude),
            Codec.DOUBLE.fieldOf("altitude").forGetter(StationOrbit::altitude),
            Codec.DOUBLE.optionalFieldOf("turn", 0.0).forGetter(StationOrbit::turn),
            Codec.LONG.optionalFieldOf("start", 0L).forGetter(StationOrbit::start),
            Codec.intRange(0, Integer.MAX_VALUE).optionalFieldOf("duration", 0).forGetter(StationOrbit::duration)
    ).apply(orbit, StationOrbit::new)));

    StationOrbit(double longitude, double altitude) {
        this(longitude, altitude, 0, 0, 0);
    }

    @Override
    public OrbitType<?> type() {
        return TYPE;
    }

    /** The short way round, radians east. */
    public static double turn(double from, double to) {
        return Math.IEEEremainder(to - from, OrbitalMechanics.TAU);
    }

    /** Ticks a move takes: engines that push evenly need the root of the distance. */
    public static int ticks(double turn) {
        return Math.max(1, (int) (HALF_ROUND * Math.sqrt(Math.abs(turn) / Math.PI)));
    }

    /** What the engines must change its speed by to get going and to stop again, m/s. */
    public double deltaV(double turn, double radius) {
        // smoothstep is at its fastest at half time, 1.5 times the mean
        return 2 * 1.5 * Math.abs(turn) * (radius + altitude) / (ticks(turn) / 20.0);
    }

    public boolean moving() {
        return duration > 0;
    }

    StationOrbit moved(double turn, long start, int duration) {
        return new StationOrbit(longitude, altitude, turn, start, duration);
    }

    private double done(double tick) {
        return duration == 0 ? 0 : Math.clamp((tick - start) / duration, 0, 1);
    }

    /** Where it is, radians east of the prime meridian. */
    public double longitude(double tick) {
        double t = done(tick);
        return longitude + turn * t * t * (3 - 2 * t);
    }

    /** In the body's own axes. */
    Vec3 direction(double tick) {
        double at = longitude(tick);
        return new Vec3(0, Math.cos(at), Math.sin(at));
    }

    @Override
    public Vec3 position(OrbitContext c) {
        return c.state().orientation().rotate(direction(c.tick() + c.partial()).scale(periapsis(c)));
    }

    @Override
    public Vec3 velocity(OrbitContext c) {
        Vec3 held = c.state().spin().cross(position(c));
        if (!moving()) {
            return held;
        }
        double tick = c.tick() + c.partial(), t = done(tick), at = longitude(tick);
        return held.add(c.state().orientation().rotate(new Vec3(0, -Math.sin(at), Math.cos(at)))
                .scale(periapsis(c) * turn * 6 * t * (1 - t) / duration));
    }

    @Override
    public double period(OrbitContext c) {
        double rate = OrbitalMechanics.siderealRate(c.state());
        // a star does not turn
        return rate == 0 ? c.body().body().day().length() : OrbitalMechanics.TAU / rate;
    }

    @Override
    public double periapsis(OrbitContext c) {
        return c.body().radius() + altitude;
    }

    @Override
    public double apoapsis(OrbitContext c) {
        return periapsis(c);
    }
}
