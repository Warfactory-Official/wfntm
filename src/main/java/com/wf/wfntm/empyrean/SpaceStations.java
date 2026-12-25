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
import com.golem.spacemod.api.satellite.TransferOrbit;
import com.golem.spacemod.api.space.Places;
import com.golem.spacemod.api.space.SpaceTravel;
import com.golem.spacemod.space.SpaceLevels;
import com.golem.spacemod.space.Universe;
import com.ntmspace.orbit.Orbit;
import com.ntmspace.world.SolarSystem;
import com.ntmspace.orbit.OrbitalStation;
import com.ntmspace.orbit.OrbitalStation.StationState;
import com.ntmspace.orbit.SpaceTeleporter;
import com.ntmspace.orbit.StationData;
import com.wf.wfntm.WfNtm;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Shows each of Space's stations in Empyrean's space, as a satellite low over the body it orbits. The blocks stay in
 * Space's orbit dimension: whoever flies into the satellite is let in there, and whoever drifts off the station comes
 * out beside it.
 */
public final class SpaceStations {
    public static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "station");
    /** Which station it shows, for the clients too. */
    private static final String SQUARE = "wfntm_station";
    /** In its satellite's data: the longitude it rests at or is on its way to. */
    private static final String LONGITUDE = "longitude";
    /** What a station's computer is sent to move it: radians east of the prime meridian. */
    public static final String MOVE = "wfntm_longitude";
    /** What a station's computer is sent to go to the sun. */
    public static final String TO_SUN = "wfntm_sun";
    private static final double LEAST = 1e-4;
    private static final double HULL = 24;
    private static final TicketType<ChunkPos> UNDER_WAY = TicketType.create("wfntm_station", Comparator.comparingLong(ChunkPos::toLong), 100);
    private static final double BESIDE = 64;
    private static final int PERIOD = 20;

    private SpaceStations() {
    }

    static void init(IEventBus modBus) {
        modBus.addListener((RegisterEvent event) -> event.register(SatelliteRegistries.SATELLITE_TYPES, TYPE,
                () -> new SatelliteType(SatelliteType.Properties.of().size(40))));
        modBus.addListener((RegisterEvent event) -> event.register(SatelliteRegistries.SATELLITE_TYPES, RocketFlight.TYPE,
                () -> new SatelliteType(SatelliteType.Properties.of().size(20))));
        modBus.addListener((RegisterEvent event) -> event.register(SatelliteRegistries.ORBIT_TYPES, TYPE, () -> StationOrbit.TYPE));
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> {
            // on a clock that stands still a trip only moves when told to
            if (event.getServer().getTickCount() % PERIOD == 0 || !event.getServer().getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)) {
                sync(event.getServer());
                RocketFlight.sweep(event.getServer());
            }
            dock(event.getServer());
        });
    }

    private static String square(OrbitalStation station) {
        return station.dX + "," + station.dZ;
    }

    /** Whether a satellite shows the station at block {@code x, z} of Space's orbit. Either side. */
    public static boolean shows(Satellite satellite, int x, int z) {
        return satellite.syncData().getString(SQUARE).equals(OrbitalStation.gridOf(x) + "," + OrbitalStation.gridOf(z));
    }

    /** One satellite for every launched station: over its body, or on its way to the next. */
    static void sync(MinecraftServer server) {
        if (Universe.server().isEmpty()) {
            return;
        }
        Map<String, OrbitalStation> stations = new HashMap<>();
        for (OrbitalStation station : StationData.get(server).getStations()) {
            if (station.hasStation && RocketFlight.body(station.orbiting) != null) {
                stations.put(square(station), station);
                if (station.state != StationState.ORBIT) {
                    keepLoaded(server, station);
                }
            }
        }
        SatelliteManager orbits = Satellites.server(server);
        for (Satellite shown : new ArrayList<>(orbits.all())) {
            if (!shown.syncData().contains(SQUARE)) {
                continue;
            }
            OrbitalStation station = stations.get(shown.syncData().getString(SQUARE));
            if (station == null || !RocketFlight.body(station.orbiting).key().equals(shown.body())
                    || shown.orbit() instanceof TransferOrbit && !travels(station)) {
                // launched again before it goes, so that whoever is aboard has a sky
                if (station != null) {
                    launch(orbits, station);
                    stations.remove(square(station));
                }
                orbits.remove(shown, Satellite.RemovalReason.OTHER);
                continue;
            }
            stations.remove(square(station));
            if (travels(station)) {
                if (shown.orbit() instanceof StationOrbit) {
                    shown.setOrbit(new TransferOrbit(end(shown, orbits.tick()),
                            end(RocketFlight.body(station.target), over(orbits, station, station.target), 0),
                            orbits.tick() - station.stateTimer, station.maxStateTimer));
                } else {
                    RocketFlight.keep(server, shown, station.stateTimer);
                }
            } else if (shown.orbit() instanceof StationOrbit held) {
                if (moves(station)) {
                    double turn = held.moving() ? held.turn() : StationOrbit.turn(held.longitude(), longitude(station));
                    long start = orbits.tick() - station.stateTimer;
                    if (!held.moving() || Math.abs(start - held.start()) > RocketFlight.slack(server)) {
                        shown.setOrbit(held.moved(turn, start, Math.max(1, station.maxStateTimer)));
                    }
                } else if (held.moving()) {
                    shown.setOrbit(new StationOrbit(longitude(station), held.altitude()));
                }
            }
            if (!shown.name().equals(name(station))) {
                shown.setName(name(station));
            }
        }
        stations.values().forEach(station -> launch(orbits, station));
    }

    private static String name(OrbitalStation station) {
        return station.name.isEmpty() ? "Station " + station.identifier() : station.name;
    }

    private static boolean travels(OrbitalStation station) {
        return station.state == StationState.TRANSFER && station.maxStateTimer > 0 && station.target != station.orbiting
                && RocketFlight.body(station.target) != null;
    }

    /** Its core counts the journey, so one with nobody aboard would stand still half way. The engines near it stop burning in time, too. */
    private static void keepLoaded(MinecraftServer server, OrbitalStation station) {
        ServerLevel orbit = server.getLevel(Orbit.ORBIT);
        if (orbit != null) {
            ChunkPos core = new ChunkPos(SectionPos.blockToSectionCoord(station.dX * OrbitalStation.STATION_SIZE + OrbitalStation.STATION_SIZE / 2),
                    SectionPos.blockToSectionCoord(station.dZ * OrbitalStation.STATION_SIZE + OrbitalStation.STATION_SIZE / 2));
            orbit.getChunkSource().addRegionTicket(UNDER_WAY, core, 5, core);
            // a level with no player in it soon stops ticking, loaded or not
            orbit.resetEmptyTime();
        }
    }

    /** Whether it is on its way round the body it is over: to Space, a journey from there to there. */
    private static boolean moves(OrbitalStation station) {
        return station.state == StationState.TRANSFER && station.target == station.orbiting;
    }

    /** Where it rests or is going, radians: at first round the equator by its square, each at its own place on it. */
    private static double longitude(OrbitalStation station) {
        Satellite shown = shown(station);
        return shown != null && shown.data().contains(LONGITUDE) ? shown.data().getDouble(LONGITUDE)
                : square(station).hashCode() * 0.618034 % 1 * 2 * Math.PI;
    }

    /** Sends a station to another place over the body it is over. False if it cannot go: under way, or no engines or fuel. */
    public static boolean move(Level orbit, OrbitalStation station, double longitude) {
        Satellite shown = shown(station);
        if (!Double.isFinite(longitude) || station.state != StationState.ORBIT || shown == null
                || !(shown.orbit() instanceof StationOrbit held) || held.moving()
                || Math.abs(StationOrbit.turn(held.longitude(), longitude)) < LEAST) {
            return false;
        }
        shown.data().putDouble(LONGITUDE, StationOrbit.turn(0, longitude));
        station.travelTo(orbit, station.orbiting);
        if (station.state != StationState.LEAVING) {
            shown.data().putDouble(LONGITUDE, held.longitude());
        }
        shown.markDirty();
        return station.state == StationState.LEAVING;
    }

    /** Sends a station to the sun, which no navigation drive leads to. False if it cannot go. */
    public static boolean toSun(Level orbit, OrbitalStation station) {
        if (station.orbiting == Sun.BODY || station.state != StationState.ORBIT || RocketFlight.body(Sun.BODY) == null) {
            return false;
        }
        station.travelTo(orbit, Sun.BODY);
        return station.state == StationState.LEAVING;
    }

    /** What the move it is about to make takes of its engines, m/s. */
    public static double deltaV(OrbitalStation station) {
        Satellite shown = shown(station);
        return shown != null && shown.orbit() instanceof StationOrbit held
                ? held.deltaV(StationOrbit.turn(held.longitude(), longitude(station)), RocketFlight.body(station.orbiting).radius()) : 0;
    }

    /** Ticks that move takes. */
    public static int moveTicks(OrbitalStation station) {
        Satellite shown = shown(station);
        return shown != null && shown.orbit() instanceof StationOrbit held
                ? StationOrbit.ticks(StationOrbit.turn(held.longitude(), longitude(station))) : 1;
    }

    /** Where a station stays over a body. */
    private static StationOrbit over(SatelliteManager orbits, OrbitalStation station, SolarSystem.Body about) {
        Universe.Entry body = RocketFlight.body(about);
        if (body.isStar()) {
            return new StationOrbit(longitude(station), Sun.HEIGHT * body.radius());
        }
        long tick = orbits.tick();
        OrbitContext context = OrbitContext.of(body, orbits.universe().ephemeris().states(tick, 0)[body.index()], tick, 0);
        return new StationOrbit(longitude(station), OrbitClass.LEO.defaultAltitude(OrbitClass.bands(body, context.state())));
    }

    private static void launch(SatelliteManager orbits, OrbitalStation station) {
        CompoundTag data = new CompoundTag();
        data.putString(SQUARE, square(station));
        CompoundTag own = new CompoundTag();
        own.putDouble(LONGITUDE, longitude(station));
        orbits.launch(new SatelliteManager.Launch(SatelliteRegistries.SATELLITE_TYPE_REGISTRY.get(TYPE),
                RocketFlight.body(station.orbiting).key(), over(orbits, station, station.orbiting)).name(name(station)).data(own).syncData(data));
    }

    private static TransferOrbit.End end(Universe.Entry body, StationOrbit orbit, long tick) {
        return TransferOrbit.End.space(body, orbit.direction(tick).scale(body.radius() + orbit.altitude()));
    }

    private static TransferOrbit.End end(Satellite shown, long tick) {
        return end(Universe.server().entry(shown.body()), (StationOrbit) shown.orbit(), tick);
    }

    /**
     * Where a station will hang over its body at {@code tick} and how it stands there, or null for one that is under way to
     * another or not shown.
     * shortcut: by the move it is on now; one that sets out later is somewhere else, and the sky jumps for whoever docks then
     */
    static TransferOrbit.End end(OrbitalStation station, long tick) {
        Satellite shown = shown(station);
        return shown != null && shown.orbit() instanceof StationOrbit ? end(shown, tick) : null;
    }

    /** Where a station is in Empyrean's space now, or null if it is not shown there. */
    public static Vec3 place(OrbitalStation station) {
        Satellite shown = shown(station);
        return shown == null ? null : place(ServerLifecycleHooks.getCurrentServer(), shown);
    }

    static Satellite shown(OrbitalStation station) {
        for (Satellite shown : station == null ? List.<Satellite>of() : Satellites.server(ServerLifecycleHooks.getCurrentServer()).all()) {
            if (shown.syncData().getString(SQUARE).equals(square(station))) {
                return shown;
            }
        }
        return null;
    }

    private static Vec3 place(MinecraftServer server, Satellite shown) {
        if (shown.orbit() instanceof TransferOrbit) {
            return Places.cabin(shown);
        }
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
            // one that is moving goes past at hundreds of blocks a second
            if (!shown.syncData().contains(SQUARE) || shown.orbit() instanceof StationOrbit held && held.moving()) {
                continue;
            }
            Vec3 at = place(server, shown);
            for (ServerPlayer player : at == null ? List.<ServerPlayer>of() : List.copyOf(space.players())) {
                if (!player.isPassenger() && !player.isSpectator() && passes(player, at)) {
                    board(server, player, shown.syncData().getString(SQUARE).split(","));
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
        Vec3 out = end(station, 0) == null ? new Vec3(0, 1, 0) : at.subtract(RocketFlight.centre(RocketFlight.body(station.orbiting))).normalize();
        SpaceTravel.toSpace(player, at.add(out.scale(BESIDE)), Vec3.ZERO);
        return true;
    }
}
