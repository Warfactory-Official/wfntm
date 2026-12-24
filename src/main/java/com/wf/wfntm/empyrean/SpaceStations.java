package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.ApiMath;
import com.golem.spacemod.api.satellite.OrbitClass;
import com.golem.spacemod.api.satellite.OrbitContext;
import com.golem.spacemod.api.satellite.Satellite;
import com.golem.spacemod.api.satellite.SatelliteContext;
import com.golem.spacemod.api.satellite.SatelliteManager;
import com.golem.spacemod.api.satellite.SatelliteRegistries;
import com.golem.spacemod.api.satellite.SatelliteType;
import com.golem.spacemod.api.satellite.Satellites;
import com.golem.spacemod.api.space.Places;
import com.golem.spacemod.api.space.SpaceTravel;
import com.golem.spacemod.space.SpaceLevels;
import com.golem.spacemod.space.Universe;
import com.ntmspace.orbit.Orbit;
import com.ntmspace.orbit.OrbitalStation;
import com.ntmspace.orbit.OrbitalStation.StationState;
import com.ntmspace.orbit.SpaceTeleporter;
import com.ntmspace.orbit.StationData;
import com.wf.wfntm.WfNtm;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Shows each of Space's stations in Empyrean's space, as a satellite low over the body it orbits. The blocks stay in
 * Space's orbit dimension: whoever flies into the satellite is let in there, and whoever drifts off the station comes
 * out beside it.
 */
public final class SpaceStations {
    private static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "station");
    private static final String SQUARE = "wfntm_station";
    private static final double HULL = 24;
    private static final double BESIDE = 64;
    private static final int PERIOD = 20;

    private SpaceStations() {
    }

    static void init(IEventBus modBus) {
        modBus.addListener((RegisterEvent event) -> event.register(SatelliteRegistries.SATELLITE_TYPES, TYPE,
                () -> new SatelliteType(SatelliteType.Properties.of().size(40))));
        modBus.addListener((RegisterEvent event) -> event.register(SatelliteRegistries.ORBIT_TYPES, TYPE, () -> StationOrbit.TYPE));
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> {
            if (event.getServer().getTickCount() % PERIOD == 0) {
                sync(event.getServer());
            }
            dock(event.getServer());
        });
    }

    private static String square(OrbitalStation station) {
        return station.dX + "," + station.dZ;
    }

    /** One satellite for every launched station that is not between two bodies. */
    static void sync(MinecraftServer server) {
        if (Universe.server().isEmpty()) {
            return;
        }
        Map<String, OrbitalStation> stations = new HashMap<>();
        for (OrbitalStation station : StationData.get(server).getStations()) {
            if (station.hasStation && station.state != StationState.TRANSFER && RocketFlight.body(station.orbiting) != null) {
                stations.put(square(station), station);
            }
        }
        SatelliteManager orbits = Satellites.server(server);
        for (Satellite shown : new ArrayList<>(orbits.all())) {
            if (!shown.data().contains(SQUARE)) {
                continue;
            }
            OrbitalStation station = stations.get(shown.data().getString(SQUARE));
            if (station == null || !RocketFlight.body(station.orbiting).key().equals(shown.body())) {
                orbits.remove(shown, Satellite.RemovalReason.OTHER);
                continue;
            }
            stations.remove(square(station));
            if (!shown.name().equals(name(station))) {
                shown.setName(name(station));
            }
        }
        stations.values().forEach(station -> launch(orbits, station));
    }

    private static String name(OrbitalStation station) {
        return station.name.isEmpty() ? "Station " + station.identifier() : station.name;
    }

    private static void launch(SatelliteManager orbits, OrbitalStation station) {
        Universe.Entry body = RocketFlight.body(station.orbiting);
        long tick = orbits.tick();
        OrbitContext context = OrbitContext.of(body, orbits.universe().ephemeris().states(tick, 0)[body.index()], tick, 0);
        // round the equator, each station at its own place on it
        double along = square(station).hashCode() * 0.618034 % 1 * 2 * Math.PI;
        CompoundTag data = new CompoundTag();
        data.putString(SQUARE, square(station));
        orbits.launch(new SatelliteManager.Launch(SatelliteRegistries.SATELLITE_TYPE_REGISTRY.get(TYPE), body.key(),
                new StationOrbit(along, OrbitClass.LEO.defaultAltitude(OrbitClass.bands(body, context.state()))))
                .name(name(station)).data(data));
    }

    /** Where a station is in Empyrean's space now, or null if it is not shown there. */
    public static Vec3 place(OrbitalStation station) {
        MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        for (Satellite shown : Satellites.server(server).all()) {
            if (shown.data().getString(SQUARE).equals(square(station))) {
                return place(server, shown);
            }
        }
        return null;
    }

    private static Vec3 place(MinecraftServer server, Satellite shown) {
        SatelliteContext now = Satellites.server(server).context(shown);
        ServerLevel space = server.getLevel(SpaceLevels.SPACE);
        return now == null || space == null ? null : Places.toSpace(space, ApiMath.toGame(now.fix().position()));
    }

    /** Lets in the players who fly into a station. */
    private static void dock(MinecraftServer server) {
        ServerLevel space = server.getLevel(SpaceLevels.SPACE);
        if (space == null || space.players().isEmpty()) {
            return;
        }
        for (Satellite shown : Satellites.server(server).all()) {
            if (!shown.data().contains(SQUARE)) {
                continue;
            }
            Vec3 at = place(server, shown);
            for (ServerPlayer player : at == null ? List.<ServerPlayer>of() : List.copyOf(space.players())) {
                if (!player.isPassenger() && !player.isSpectator() && passes(player, at)) {
                    board(server, player, shown.data().getString(SQUARE).split(","));
                }
            }
        }
    }

    /** Whether the player's last step went through the hull. */
    private static boolean passes(ServerPlayer player, Vec3 hull) {
        Vec3 to = player.position();
        Vec3 step = to.subtract(player.xOld, player.yOld, player.zOld);
        // a longer one is no flight but a jump between frames
        double back = step.lengthSqr() < 1 || step.length() > 3000 ? 0
                : Math.clamp(to.subtract(hull).dot(step) / step.lengthSqr(), 0, 1);
        return to.subtract(step.scale(back)).distanceToSqr(hull) < HULL * HULL;
    }

    private static void board(MinecraftServer server, ServerPlayer player, String[] square) {
        int x = middle(Integer.parseInt(square[0]));
        int z = middle(Integer.parseInt(square[1]));
        OrbitalStation.spawn(server.getLevel(Orbit.ORBIT), x, z);
        player.setDeltaMovement(Vec3.ZERO);
        SpaceTeleporter.teleport(player, Orbit.ORBIT, x + 0.5, 130, z + 0.5, false);
    }

    private static int middle(int square) {
        return square * OrbitalStation.STATION_SIZE + OrbitalStation.STATION_SIZE / 2;
    }

    /** Puts who drifted off a station into Empyrean's space beside it. False if it is not shown there. */
    public static boolean leave(ServerPlayer player, OrbitalStation station) {
        Vec3 at = place(station);
        if (at == null) {
            return false;
        }
        Vec3 out = at.subtract(RocketFlight.centre(RocketFlight.body(station.orbiting))).normalize();
        SpaceTravel.toSpace(player, at.add(out.scale(BESIDE)), Vec3.ZERO);
        return true;
    }
}
