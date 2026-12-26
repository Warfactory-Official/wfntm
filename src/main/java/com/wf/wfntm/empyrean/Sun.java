package com.wf.wfntm.empyrean;

import com.golem.spacemod.planet.math.Vec3;
import com.golem.spacemod.space.SpaceLevels;
import com.golem.spacemod.space.Universe;
import com.ntmspace.orbit.OrbitalStation;
import com.ntmspace.world.SolarSystem;

/** The sun as a place to go to: nobody lands on it, but a station can hang over it. */
public final class Sun {
    /** Space's name for it. */
    public static final SolarSystem.Body BODY = SolarSystem.KERBOL;
    /** Its innermost planet, by which Space reckons the light and the year of whatever is at the sun itself. */
    public static final SolarSystem.Body INNERMOST = SolarSystem.body("moho");
    /** Star radii over its face a station stays at: outside the burning heat, inside Empyrean's space about it. */
    static final double HEIGHT = 0.75;

    private Sun() {
    }

    /** Empyrean's sun on the server, or null where there is no flying to it. */
    static Universe.Entry entry() {
        Universe.Entry star = Universe.server().star();
        return star == null || SpaceLevels.near(star) == null ? null : star;
    }

    /** From its middle, straight up from its pole. */
    static Vec3 above(Universe.Entry star) {
        return new Vec3((1 + HEIGHT) * star.radius(), 0, 0);
    }

    /** Whether a station is at the sun, going there or coming from it: Space's eclipses are of a sun seen from a planet. */
    public static boolean near(OrbitalStation station) {
        return station.orbiting == BODY || station.target == BODY && station.state != OrbitalStation.StationState.ORBIT;
    }

    /** What a trip between a body and the sun takes of the engines, m/s: shedding the speed its planet goes round at, or gaining it. */
    public static double deltaV(SolarSystem.Body body) {
        double orbit = body.getPlanet().semiMajorAxisKm * 1000.0;
        double goal = (1 + HEIGHT) * BODY.radiusKm * 1000;
        double round = Math.sqrt(SolarSystem.G_FLOAT * BODY.massKg / orbit);
        return round * (1 - Math.sqrt(2 * goal / (orbit + goal)));
    }
}
