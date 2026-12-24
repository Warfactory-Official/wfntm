package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.satellite.Orbit;
import com.golem.spacemod.api.satellite.OrbitClass;
import com.golem.spacemod.api.satellite.OrbitContext;
import com.golem.spacemod.api.satellite.Orbits;
import com.golem.spacemod.api.satellite.SatelliteEvent;
import com.golem.spacemod.api.satellite.SatelliteFix;
import com.golem.spacemod.api.satellite.SatelliteManager;
import com.golem.spacemod.api.satellite.SatelliteRegistries;
import com.golem.spacemod.api.satellite.SatelliteType;
import com.golem.spacemod.api.satellite.Satellites;
import com.golem.spacemod.planet.math.Vec3;
import com.golem.spacemod.space.Universe;
import com.golem.spacemod.space.math.Ephemeris;
import com.hbm.saveddata.SatelliteSavedData;
import com.hbm.saveddata.satellites.Satellite;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;

/**
 * Gives every NTM satellite of a planet a real Empyrean orbit, and keeps the two lists the same: a satellite gone
 * from NTM (ASAT, descend) leaves orbit, one removed in Empyrean leaves NTM. NTM holds the link in
 * {@link Satellite#extra}, Empyrean holds the frequency in its satellite's data.
 */
public final class NtmOrbits {
    static final String LINK = "wfntm:orbit";
    static final String FREQ = "wfntm_freq";
    static final double MIN_ELEVATION = 10;
    private static final int PERIOD = 20;

    private NtmOrbits() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> {
            if (event.getServer().getTickCount() % PERIOD == 0) {
                sync(event.getServer());
            }
        });
        NeoForge.EVENT_BUS.addListener(SatelliteEvent.Removed.class, NtmOrbits::removed);
    }

    static void sync(MinecraftServer server) {
        Universe u = Universe.server();
        if (u.isEmpty()) {
            return;
        }
        SatelliteManager orbits = Satellites.server(server);
        for (Universe.Entry body : u.entries()) {
            ServerLevel level = level(server, body);
            if (level == null) {
                continue;
            }
            SatelliteSavedData data = SatelliteSavedData.get(level);
            data.sats.forEach((freq, sat) -> {
                UUID id = link(sat);
                if (id != null && orbits.get(id) != null) {
                    return;
                }
                com.golem.spacemod.api.satellite.Satellite launched = launch(orbits, u, body, freq, sat);
                if (launched != null) {
                    sat.extra.putUUID(LINK, launched.id());
                    data.setDirty();
                }
            });
            for (com.golem.spacemod.api.satellite.Satellite orbiting : new ArrayList<>(orbits.all())) {
                if (!orbiting.body().equals(body.key()) || !orbiting.data().contains(FREQ)) {
                    continue;
                }
                Satellite sat = data.getSatFromFreq(orbiting.data().getInt(FREQ));
                if (sat == null || !orbiting.id().equals(link(sat))) {
                    orbits.remove(orbiting, com.golem.spacemod.api.satellite.Satellite.RemovalReason.OTHER);
                }
            }
        }
    }

    private static void removed(SatelliteEvent.Removed event) {
        var gone = event.satellite();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        Universe.Entry body = Universe.server().entry(gone.body());
        ServerLevel level = server == null || body == null ? null : level(server, body);
        if (level == null || !gone.data().contains(FREQ)) {
            return;
        }
        SatelliteSavedData data = SatelliteSavedData.get(level);
        int freq = gone.data().getInt(FREQ);
        Satellite sat = data.getSatFromFreq(freq);
        if (sat != null && gone.id().equals(link(sat))) {
            data.descend(freq);
        }
    }

    static boolean inView(Satellite sat, int x, int z) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        UUID id = link(sat);
        if (server == null || id == null) {
            return true;
        }
        SatelliteManager orbits = Satellites.server(server);
        var orbiting = orbits.get(id);
        var now = orbiting == null ? null : orbits.context(orbiting);
        if (now == null || now.fix().body().geometry() == null) {
            return true;
        }
        double[] at = NtmSeams.real(level(server, now.fix().body()), x, z);
        // sea level: NTM targets have no height, and it hardly moves the elevation
        return now.fix().canSee(at[0], 63, at[1], MIN_ELEVATION);
    }

    static UUID link(Satellite sat) {
        return sat.extra.hasUUID(LINK) ? sat.extra.getUUID(LINK) : null;
    }

    private static ServerLevel level(MinecraftServer server, Universe.Entry body) {
        return body.geometry() == null ? null : body.body().dimension().map(server::getLevel).orElse(null);
    }

    private static com.golem.spacemod.api.satellite.Satellite launch(SatelliteManager orbits, Universe u,
                                                                    Universe.Entry body, int freq, Satellite sat) {
        String kind = sat.type().name();
        long tick = orbits.tick();
        Ephemeris.State state = u.ephemeris().states(tick, 0)[body.index()];
        OrbitContext context = OrbitContext.of(body, state, tick, 0);
        // NTM sets the first target to where the rocket left from
        Vec3 site = state.orientation().rotate(SatelliteFix.chart(body.geometry()).direction(sat.targetX, sat.targetZ));
        CompoundTag data = new CompoundTag();
        data.putInt(FREQ, freq);
        return orbits.launch(new SatelliteManager.Launch(look(kind), body.key(), orbit(kind, context, site))
                .name("NTM " + kind + " " + freq).data(data));
    }

    /**
     * Stations that serve one place are geostationary over it (always in view); weapons fly MEO, in view for long
     * stretches; the rest survey from LEO, in passes.
     */
    static Orbit orbit(String kind, OrbitContext context, Vec3 site) {
        OrbitClass.Bands bands = OrbitClass.bands(context.body(), context.state());
        OrbitClass orbit = switch (kind) {
            case "relay", "resonator", "miner", "lunar_miner", "science", "asat" -> OrbitClass.GEO;
            case "laser", "precision_laser", "horizons" -> OrbitClass.MEO;
            default -> OrbitClass.LEO;
        };
        if (orbit == OrbitClass.GEO) {
            Vec3 equator = new Vec3(site.x(), 0, site.z());
            try {
                return Orbits.geosynchronous(context, equator.length() < 1e-6 ? new Vec3(1, 0, 0) : equator.normalize(), 0)
                        .orbit();
            } catch (IllegalArgumentException slowBody) {
                orbit = OrbitClass.MEO;
            }
        }
        return Orbits.circular(context, site, orbit.defaultAltitude(bands), Orbits.minimumInclination(site)).orbit();
    }

    private static SatelliteType look(String kind) {
        String model = switch (kind) {
            case "radar", "detector" -> "radar";
            case "laser", "precision_laser" -> "laser";
            case "mapper" -> "mapper";
            case "scanner", "ray_scan" -> "scanner";
            case "resonator" -> "resonator";
            default -> "generic";
        };
        return SatelliteRegistries.SATELLITE_TYPE_REGISTRY.get(ResourceLocation.fromNamespaceAndPath("spacemod", model));
    }
}
