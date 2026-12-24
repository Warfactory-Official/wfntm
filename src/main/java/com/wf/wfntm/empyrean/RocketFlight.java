package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.ApiMath;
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
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A crewed rocket's way through Empyrean's space. Space's timer runs it, on the temporary station Space makes for every
 * transfer. For the first half the rocket flies straight out from where it left; then it is put over the place it is
 * going to, as far out, and flies straight in.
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
    private static final double SPACE = 1900;
    /**
     * Blocks out for each tick of the whole transfer, and the most: both ends stay in a body's near frame, and the
     * server loads every chunk on the way.
     */
    private static final double OUT = 6;
    private static final double FARTHEST = 12_000;
    private static final String DATA = "wfntm_flight";

    private RocketFlight() {
    }

    /** Whether a trip from {@code from} to {@code to} goes through Empyrean's space: with a crew, between cube planets. */
    public static boolean flies(EntityRideableRocket rocket, SolarSystem.Body from, SolarSystem.Body to) {
        return !rocket.level().isClientSide() && rocket.isVehicle() && body(from) != null && body(to) != null;
    }

    static Universe.Entry body(SolarSystem.Body body) {
        // Space answers the overworld for a body without a level
        Universe.Entry entry = Orbit.isLandable(body) ? Universe.server().home(Orbit.levelOf(body)) : null;
        return entry == null || entry.geometry() == null || SpaceLevels.near(entry) == null ? null : entry;
    }

    public static int duration(int ticks) {
        return Math.max(ticks, SHORTEST);
    }

    /** Off into space, on the timer of the temporary station at block {@code x, z} of Space's orbit. */
    public static void depart(EntityRideableRocket rocket, SolarSystem.Body from, int x, int z) {
        Universe.Entry body = body(from);
        Vec3 start;
        if (Orbit.inOrbit(rocket.level())) {
            start = SpaceStations.place(OrbitalStation.getStationFromPosition(rocket.level().getServer(), rocket.getBlockX(), rocket.getBlockZ()));
        } else {
            FaceLayout layout = body.geometry().layout();
            double[] at = layout.onFace(rocket.getBlockX(), rocket.getBlockZ()) ? new double[]{rocket.getX(), rocket.getZ()}
                    : layout.clampInside(rocket.getX(), rocket.getZ(), FaceLayout.APRON);
            start = Places.toSpace(body, new Vec3(at[0], SPACE, at[1]));
        }
        Vec3 own = start == null ? new Vec3(0, body.radius() + SPACE, 0) : start.subtract(centre(body));
        CompoundTag data = new CompoundTag();
        data.putInt("x", x);
        data.putInt("z", z);
        data.putBoolean("undocked", Orbit.inOrbit(rocket.level()));
        data.putDouble("outX", own.x);
        data.putDouble("outY", own.y);
        data.putDouble("outZ", own.z);
        rocket.getPersistentData().put(DATA, data);
        SpaceTravel.toSpace(rocket, centre(body).add(own), Vec3.ZERO);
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

    /** Each server tick, after the rocket's own: puts it on its way. Returns where its nose points, or null. */
    public static Vec3 tick(EntityRideableRocket rocket) {
        if (rocket.getState() == EntityRideableRocket.RocketState.LANDING && rocket.getY() > SLOW
                && Universe.server().home(rocket.level().dimension()) != null) {
            rocket.setDeltaMovement(0, FALL, 0);
        }
        OrbitalStation timer = timer(rocket);
        if (timer == null) {
            rocket.getPersistentData().remove(DATA);
            return null;
        }
        if (!SpaceLevels.isSpace(rocket.level())) {
            return null; // crosses at the end of this tick; one that is refused waits here for its timer and lands all the same
        }
        CompoundTag data = rocket.getPersistentData().getCompound(DATA);
        double done = Math.min(1, timer.getUnscaledProgress(0) / 0.99);
        Universe.Entry body = body(done < 0.5 ? timer.orbiting : timer.target);
        Vec3 end = done < 0.5 ? new Vec3(data.getDouble("outX"), data.getDouble("outY"), data.getDouble("outZ"))
                : target(rocket, body);
        Vec3 up = end.normalize();
        double out = out(done, timer.maxStateTimer, body.radius() + FARTHEST - end.length());
        Vec3 at = centre(body).add(end).add(up.scale(out));
        if (done >= 0.5 && !data.getBoolean("arriving")) {
            data.putBoolean("arriving", true);
            SpaceTravel.toSpace(rocket, at, Vec3.ZERO);
        } else {
            rocket.setPos(at);
        }
        return up;
    }

    /** Blocks beyond either end: away and back in half the time each, slowest near the ends. */
    static double out(double done, int ticks, double most) {
        double part = 1 - Math.abs(2 * done - 1);
        return Math.max(0, Math.min(OUT * ticks, most)) * part * (0.6 + 0.4 * part);
    }

    private static Vec3 target(EntityRideableRocket rocket, Universe.Entry body) {
        Destination to = rocket.getDestination();
        Vec3 place = to == null ? null : to.body == DriveBody.ORBIT
                ? SpaceStations.place(OrbitalStation.getStation(rocket.level().getServer(), to.x, to.z))
                : Places.toSpace(body, new Vec3(to.x + 0.5, SPACE, to.z + 0.5));
        return place == null || Places.body(rocket.level(), place) != body ? new Vec3(0, body.radius() + SPACE, 0) : place.subtract(centre(body));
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
