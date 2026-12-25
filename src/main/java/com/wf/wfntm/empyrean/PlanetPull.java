package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.space.Air;
import com.golem.spacemod.space.Altitudes;
import com.golem.spacemod.space.SpaceGravity;
import com.golem.spacemod.space.Universe;
import com.hbm.api.environment.Environment;
import com.ntmspace.world.Atmospheres;
import com.ntmspace.world.CelestialBodies;
import com.wf.combinedassault.indirect.RoundSpec;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * What bends a round's flight in a level, as shares of Earth's: the ground's gravity and its air's thickness.
 * shortcut: the same at every height, so that aiming can solve for it; make it fall off if rounds are fired into orbit
 */
public record PlanetPull(double gravity, double air) {
    public static final PlanetPull EARTH = new PlanetPull(1, 1);
    private static final PlanetPull ORBIT = new PlanetPull(0, 0);
    private static final boolean SPACE = ModList.get().isLoaded("ntmspace");
    private static final ThreadLocal<Level> AIMING = new ThreadLocal<>();

    /** Every round asks every tick; the last answer stands for a tick. */
    private record Last(Level level, long tick, PlanetPull pull) {
    }

    @Nullable
    private static volatile Last last;

    public static PlanetPull of(Level level) {
        Last known = last;
        long tick = level.getGameTime();
        if (known == null || known.level != level || known.tick != tick) {
            last = known = new Last(level, tick, find(level));
        }
        return known.pull;
    }

    private static PlanetPull find(Level level) {
        if (Environment.inOrbit(level)) {
            return ORBIT;
        }
        PlanetPull found = NtmCoverage.EMPYREAN ? Cube.find(level) : null;
        return found != null ? found : SPACE ? Flat.find(level) : EARTH;
    }

    /** Where the shot now being worked out is: aiming code is not told its level. */
    public static PlanetPull here() {
        Level level = AIMING.get();
        if (level == null && FMLEnvironment.dist.isClient()) {
            level = Client.level();
        }
        return level == null ? EARTH : of(level);
    }

    public static <T> T aiming(Level level, Supplier<T> aim) {
        AIMING.set(level);
        try {
            return aim.get();
        } finally {
            AIMING.remove();
        }
    }

    /** What is left of a round's speed after a tick in this air, {@code decay} being what is in Earth's. */
    public double decay(double decay) {
        return air == 1 ? decay : Math.max(0, 1 - (1 - decay) * air);
    }

    public RoundSpec on(RoundSpec round) {
        return equals(EARTH) ? round : new RoundSpec(round.muzzleSpeed(), round.drag() * air, round.gravity() * gravity,
                round.lifeTicks(), round.quadraticDrag() * air);
    }

    // apart so that the class loads without the mod each asks
    private static final class Cube {
        @Nullable
        private static PlanetPull find(Level level) {
            Universe.Entry body = (level.isClientSide() ? Universe.client() : Universe.server()).home(level.dimension());
            return body == null ? null : new PlanetPull(SpaceGravity.surface(level), Air.density(body, Altitudes.SEA_LEVEL));
        }
    }

    private static final class Flat {
        private static PlanetPull find(Level level) {
            CelestialBodies.Body body = CelestialBodies.of(level);
            return body == null || body == CelestialBodies.KERBIN ? EARTH
                    : new PlanetPull(body.playerGravity() / CelestialBodies.STANDARD_GRAVITY, Atmospheres.pressure(body.name(), level.isClientSide()));
        }
    }

    private static final class Client {
        @Nullable
        private static Level level() {
            Minecraft game = Minecraft.getInstance();
            return game != null && game.isSameThread() ? game.level : null;
        }
    }
}
