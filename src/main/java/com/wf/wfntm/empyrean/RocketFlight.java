package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.ApiMath;
import com.golem.spacemod.api.satellite.Satellite;
import com.golem.spacemod.api.satellite.SatelliteManager;
import com.golem.spacemod.api.satellite.SatelliteRegistries;
import com.golem.spacemod.api.satellite.Satellites;
import com.golem.spacemod.api.satellite.TransferOrbit;
import com.golem.spacemod.api.space.Places;
import com.golem.spacemod.api.space.SpaceTravel;
import com.golem.spacemod.planet.world.FaceLayout;
import com.golem.spacemod.space.SpaceLevels;
import com.golem.spacemod.space.Universe;
import com.ntmspace.entity.rocket.EntityRideableRocket;
import com.ntmspace.orbit.Orbit;
import com.ntmspace.orbit.OrbitalStation;
import com.ntmspace.rocket.DriveBody;
import com.ntmspace.rocket.ItemVOTVdrive.Destination;
import com.ntmspace.world.SolarSystem;
import com.wf.wfntm.WfNtm;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/**
 * A crewed rocket's way through Empyrean's space, from the place it leaves to the one it is going to: a trip
 * ({@link TransferOrbit}) whose cabin it stands still in while the planets go by. Space's timer runs it, on the
 * temporary station Space makes for every transfer.
 *
 * <p>What it needs is in the rocket's saved data, so a flight goes on after a restart.
 */
public final class RocketFlight {
    /** Climbing rockets leave here: just under Empyrean's own crossing at 1900. */
    public static final double LEAVE = 1880;
    /** Where one comes back to the ground's level, and how fast (a rocket moves four times its motion). */
    private static final double ARRIVE = 1700;
    private static final double FALL = -2;
    /** Below this Space's own landing slows it down. */
    private static final double SLOW = 850;
    private static final int SHORTEST = 600;
    /** Space ends a transfer at this share of its timer. */
    private static final double END = 0.99;
    private static final String DATA = "wfntm_flight";
    private static final String ROCKET = "rocket";
    public static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "rocket");

    private RocketFlight() {
    }

    /** Whether a trip from {@code from} to {@code to} goes through Empyrean's space: with a crew, between cube planets. */
    public static boolean flies(EntityRideableRocket rocket, SolarSystem.Body from, SolarSystem.Body to) {
        return !rocket.level().isClientSide() && rocket.isVehicle() && body(from) != null && body(to) != null;
    }

    static Universe.Entry body(SolarSystem.Body body) {
        if (body == Sun.BODY) {
            return Sun.entry();
        }
        // Space answers the overworld for a body without a level
        Universe.Entry entry = Orbit.isLandable(body) ? Universe.server().home(Orbit.levelOf(body)) : null;
        return entry == null || entry.geometry() == null || SpaceLevels.near(entry) == null ? null : entry;
    }

    public static int duration(int ticks) {
        return Math.max(ticks, SHORTEST);
    }

    /** Off into space, on the timer of the temporary station at block {@code x, z} of Space's orbit. */
    public static void depart(EntityRideableRocket rocket, SolarSystem.Body from, int x, int z) {
        MinecraftServer server = rocket.level().getServer();
        TransferOrbit.End start = Orbit.inOrbit(rocket.level())
                ? SpaceStations.end(OrbitalStation.getStationFromPosition(server, rocket.getBlockX(), rocket.getBlockZ()), Satellites.server(server).tick())
                : ground(body(from), rocket.position());
        CompoundTag data = new CompoundTag();
        data.putInt("x", x);
        data.putInt("z", z);
        data.putBoolean("undocked", Orbit.inOrbit(rocket.level()));
        data.put("from", TransferOrbit.End.CODEC.encodeStart(NbtOps.INSTANCE, start != null ? start : above(body(from))).getOrThrow());
        rocket.getPersistentData().put(DATA, data);
        Satellite trip = trip(rocket, OrbitalStation.getStationFromPosition(server, x, z));
        if (trip != null) {
            SpaceTravel.toSpace(rocket, Places.cabin(trip), Vec3.ZERO);
        }
    }

    /** The timer of a rocket in flight, or null for one that is not on its way through Empyrean's space. */
    public static OrbitalStation timer(EntityRideableRocket rocket) {
        CompoundTag data = rocket.getPersistentData().getCompound(DATA);
        return data.isEmpty() || rocket.getState() != EntityRideableRocket.RocketState.TRANSFER ? null
                : OrbitalStation.getStationFromPosition(rocket.level().getServer(), data.getInt("x"), data.getInt("z"));
    }

    /** The ground a rocket in Empyrean's space is going to, for what asks which body its level is; else {@code level}. */
    public static Level ground(EntityRideableRocket rocket, Level level) {
        OrbitalStation timer = SpaceLevels.isSpace(level) && !level.isClientSide() ? timer(rocket) : null;
        return timer == null ? level : level.getServer().getLevel(Orbit.levelOf(timer.target));
    }

    /** Whether it left a station for the body below: Space lets such a rocket keep its stage. */
    public static boolean undocked(EntityRideableRocket rocket) {
        return rocket.getPersistentData().getCompound(DATA).getBoolean("undocked");
    }

    /** Each server tick, after the rocket's own. Whether it is under way: Space's timer runs it. */
    public static boolean tick(EntityRideableRocket rocket) {
        if (rocket.getState() == EntityRideableRocket.RocketState.LANDING && rocket.getY() > SLOW
                && Universe.server().home(rocket.level().dimension()) != null) {
            rocket.setDeltaMovement(0, FALL, 0);
        }
        OrbitalStation timer = timer(rocket);
        if (timer == null) {
            // it leaves its cabin at the end of the tick it arrives in
            if (!SpaceLevels.isSpace(rocket.level()) && rocket.getPersistentData().contains(DATA)) {
                rocket.getPersistentData().remove(DATA);
                end(rocket.getServer(), rocket.getUUID());
            }
            return false;
        }
        Satellite trip = trip(rocket, timer);
        if (!SpaceLevels.isSpace(rocket.level()) || trip == null) {
            return true; // crosses at the end of this tick; one that is refused waits here for its timer and lands all the same
        }
        Vec3 cabin = Places.cabin(trip);
        if (rocket.position().distanceToSqr(cabin) > 1) {
            rocket.setPos(cabin);
        }
        return true;
    }

    /** The rocket's trip, kept to its timer; put under way if it is not there. Null if another mod refuses it. */
    private static Satellite trip(EntityRideableRocket rocket, OrbitalStation timer) {
        MinecraftServer server = rocket.level().getServer();
        SatelliteManager orbits = Satellites.server(server);
        for (Satellite shown : orbits.all()) {
            if (shown.data().hasUUID(ROCKET) && shown.data().getUUID(ROCKET).equals(rocket.getUUID())) {
                keep(server, shown, timer.stateTimer);
                return shown;
            }
        }
        Universe.Entry from = body(timer.orbiting);
        TransferOrbit.End start = TransferOrbit.End.CODEC.parse(NbtOps.INSTANCE, rocket.getPersistentData().getCompound(DATA).get("from"))
                .result().orElseGet(() -> above(from));
        CompoundTag data = new CompoundTag();
        data.putUUID(ROCKET, rocket.getUUID());
        Entity pilot = rocket.getFirstPassenger();
        long departed = orbits.tick() - timer.stateTimer;
        int duration = Math.max(1, (int) (timer.maxStateTimer * END));
        return orbits.launch(new SatelliteManager.Launch(SatelliteRegistries.SATELLITE_TYPE_REGISTRY.get(TYPE), from.key(),
                new TransferOrbit(start, target(rocket, body(timer.target), departed + duration), departed, duration))
                .name("Rocket" + (pilot == null ? "" : " of " + pilot.getName().getString())).data(data));
    }

    /**
     * Keeps a trip to a timer of Space's: Empyrean's clock is the time of day, which jumps when a night is slept through and
     * may stand still.
     */
    static void keep(MinecraftServer server, Satellite trip, int elapsed) {
        long tick = Satellites.server(server).tick();
        if (trip.orbit() instanceof TransferOrbit orbit && Math.abs(tick - orbit.start() - elapsed) > slack(server)) {
            trip.setOrbit(orbit.at(tick, elapsed));
        }
    }

    /** Ticks a trip may be off its timer. */
    static int slack(MinecraftServer server) {
        return server.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT) ? 2 : 0;
    }

    private static void end(MinecraftServer server, UUID rocket) {
        SatelliteManager orbits = Satellites.server(server);
        for (Satellite shown : List.copyOf(orbits.all())) {
            if (shown.data().hasUUID(ROCKET) && shown.data().getUUID(ROCKET).equals(rocket)) {
                orbits.remove(shown, Satellite.RemovalReason.OTHER);
            }
        }
    }

    /** Takes away the trips of rockets that are gone: neither there nor waiting for their crew. */
    static void sweep(MinecraftServer server) {
        ServerLevel space = server.getLevel(SpaceLevels.SPACE);
        for (Satellite shown : List.copyOf(Satellites.server(server).all())) {
            if (!shown.data().hasUUID(ROCKET) || !(shown.orbit() instanceof TransferOrbit orbit)
                    || orbit.done(Satellites.server(server).tick(), 0) < 1) {
                continue;
            }
            UUID rocket = shown.data().getUUID(ROCKET);
            if (space.getEntity(rocket) == null && RocketCrew.of(server).seats.values().stream().noneMatch(seat -> seat.rocket().equals(rocket))) {
                Satellites.server(server).remove(shown, Satellite.RemovalReason.OTHER);
            }
        }
    }

    private static TransferOrbit.End target(EntityRideableRocket rocket, Universe.Entry body, long arrival) {
        Destination to = rocket.getDestination();
        if (to != null && to.body != DriveBody.ORBIT) {
            return ground(body, new Vec3(to.x + 0.5, ARRIVE, to.z + 0.5));
        }
        TransferOrbit.End station = to == null ? null : SpaceStations.end(OrbitalStation.getStation(rocket.level().getServer(), to.x, to.z), arrival);
        return station != null && station.body().equals(body.key()) ? station : above(body);
    }

    /** Over a column of a body's level, or of the nearest face where that is in a gap between two. */
    private static TransferOrbit.End ground(Universe.Entry body, Vec3 at) {
        FaceLayout layout = body.geometry().layout();
        if (!layout.onFace(Mth.floor(at.x), Mth.floor(at.z))) {
            double[] inside = layout.clampInside(at.x, at.z, FaceLayout.APRON);
            at = new Vec3(inside[0], at.y, inside[1]);
        }
        return TransferOrbit.End.ground(body, at);
    }

    private static TransferOrbit.End above(Universe.Entry body) {
        if (body.isStar()) {
            return TransferOrbit.End.space(body, Sun.above(body));
        }
        return ground(body, new Vec3(0.5, LEAVE, 0.5));
    }

    static Vec3 centre(Universe.Entry body) {
        return ApiMath.toGame(SpaceLevels.near(body).centre());
    }

    /** Down from space to the ground's level, over the place it lands. False where Empyrean has no such ground. */
    public static boolean arrive(EntityRideableRocket rocket, ResourceKey<Level> level, double x, double z) {
        Universe.Entry body = Universe.server().home(level);
        if (!SpaceLevels.isSpace(rocket.level()) || body == null) {
            return false;
        }
        SpaceTravel.toSurface(rocket, body.key(), new Vec3(x, ARRIVE, z), new Vec3(0, FALL, 0));
        return true;
    }
}
