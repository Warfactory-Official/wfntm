package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.satellite.Orbit;
import com.golem.spacemod.api.satellite.OrbitContext;
import com.golem.spacemod.api.satellite.OrbitType;
import com.golem.spacemod.api.satellite.OrbitalMechanics;
import com.golem.spacemod.planet.math.Vec3;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * Low over one place of the equator, held there by the station's own engines: Empyrean's space turns with the body, so
 * a station that went round at its true speed would pass a player there by hundreds of blocks a second.
 *
 * @param longitude radians east of the prime meridian
 * @param altitude  blocks over the ground
 */
public record StationOrbit(double longitude, double altitude) implements Orbit {
    static final OrbitType<StationOrbit> TYPE = new OrbitType<>(RecordCodecBuilder.<StationOrbit>mapCodec(orbit -> orbit.group(
            Codec.DOUBLE.fieldOf("longitude").forGetter(StationOrbit::longitude),
            Codec.DOUBLE.fieldOf("altitude").forGetter(StationOrbit::altitude)
    ).apply(orbit, StationOrbit::new)));

    @Override
    public OrbitType<?> type() {
        return TYPE;
    }

    /** In the body's own axes. */
    Vec3 direction() {
        return new Vec3(0, Math.cos(longitude), Math.sin(longitude));
    }

    @Override
    public Vec3 position(OrbitContext c) {
        return c.state().orientation().rotate(direction().scale(periapsis(c)));
    }

    @Override
    public Vec3 velocity(OrbitContext c) {
        return c.state().spin().cross(position(c));
    }

    @Override
    public double period(OrbitContext c) {
        return OrbitalMechanics.TAU / OrbitalMechanics.siderealRate(c.state());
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
