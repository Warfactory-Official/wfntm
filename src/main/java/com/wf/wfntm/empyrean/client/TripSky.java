package com.wf.wfntm.empyrean.client;

import com.golem.spacemod.api.satellite.Satellite;
import com.golem.spacemod.api.satellite.Satellites;
import com.golem.spacemod.api.satellite.TransferOrbit;
import com.golem.spacemod.api.satellite.client.SatelliteSightings;
import com.golem.spacemod.api.sky.client.Sky;
import com.golem.spacemod.api.sky.client.SkyVantage;
import com.golem.spacemod.api.space.Places;
import com.golem.spacemod.space.SpaceLevels;
import com.golem.spacemod.space.Universe;
import com.golem.spacemod.space.math.Quat;
import com.ntmspace.orbit.Orbit;
import com.wf.wfntm.empyrean.RocketFlight;
import com.wf.wfntm.empyrean.SpaceStations;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

/** Empyrean's sky aboard a station, at rest and under way; and what does not show in the sky of those aboard. */
public final class TripSky {
    private TripSky() {
    }

    public static void init() {
        Sky.vantage(Orbit.ORBIT, (level, camera, ticks, partial) -> {
            Satellite station = station(camera);
            Universe universe = Universe.client();
            var states = universe.ephemeris().states(ticks, partial);
            var fix = station == null ? null : station.fix(universe, states, ticks, partial);
            if (fix == null) {
                return null;
            }
            Quat turn = station.orbit() instanceof TransferOrbit trip ? trip.turn(universe, states, ticks, partial)
                    : fix.context().state().orientation().mul(TransferOrbit.End.space(fix.body(), fix.bodyFrame()).axes());
            return new SkyVantage.View(fix.position(), turn);
        });
        SatelliteSightings.register((satellite, fix, distance) -> {
            Level level = Minecraft.getInstance().level;
            net.minecraft.world.phys.Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            if (SpaceStations.TYPE.equals(satellite.typeId())) {
                return Orbit.inOrbit(level) && satellite == station(camera) ? 0 : 1;
            }
            // the rocket itself is there
            SpaceLevels.Frame frame = RocketFlight.TYPE.equals(satellite.typeId()) ? Places.frame(level, camera) : null;
            return frame != null && frame.trip() != null && frame.trip().satellite() == satellite ? 0 : 1;
        });
    }

    private static Satellite station(net.minecraft.world.phys.Vec3 camera) {
        for (Satellite satellite : Satellites.client().all()) {
            if (SpaceStations.shows(satellite, (int) Math.floor(camera.x), (int) Math.floor(camera.z))) {
                return satellite;
            }
        }
        return null;
    }
}
