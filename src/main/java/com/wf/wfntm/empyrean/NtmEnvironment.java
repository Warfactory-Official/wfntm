package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.space.Air;
import com.golem.spacemod.space.SpaceGravity;
import com.golem.spacemod.space.SpaceLevels;
import com.golem.spacemod.space.Universe;
import com.hbm.api.environment.Environment;
import com.hbm.api.environment.SkyOwnership;
import com.hbm.inventory.fluid.Fluids;
import dev.golem.core.hook.Hook;
import dev.golem.core.hook.Verdict;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

/**
 * Answers NTM's {@link Environment} for Empyrean's places: space is orbit and vacuum, a body without air is a vacuum
 * surface. A body with air is left to NTM's own Earth.
 *
 * <p>NTM: Space answers the air questions itself, sealed rooms included, once {@code SpaceBodyMixin} tells it which
 * body a place is; so with it installed they are left to it.
 */
public final class NtmEnvironment {
    /** Runs before other addons' answers, whichever mod loads first: NTM: Space calls an unknown level Earth. */
    private static final String FIRST = "wfntm:empyrean";
    private static final String LAST = "wfntm:empyrean_last";

    private NtmEnvironment() {
    }

    static void init() {
        SkyOwnership.OWNERS.register(NtmEnvironment::owns);
        Environment.ORBIT.register(level -> SpaceLevels.isSpace(level) ? Verdict.ALLOW : Verdict.PASS);
        Environment.SURFACE.register(level -> body(level) != null ? Verdict.ALLOW : Verdict.PASS);
        if (!ModList.get().isLoaded("ntmspace")) {
            Environment.PRESSURE.register((level, pos) -> airless(level) ? 0 : Double.NaN);
            Environment.BREATHING.register((level, pos, amount) -> airless(level) ? Verdict.DENY : Verdict.PASS);
            Environment.COMPRESSION.register((level, pos, amount) -> airless(level) ? Verdict.DENY : Verdict.PASS);
            Environment.GROWTH.register((level, pos) -> airless(level) ? Verdict.DENY : Verdict.PASS);
            Environment.GROUNDWATER.register((level, pos) -> airless(level) ? Fluids.NONE : null);
        }
        Environment.GRAVITY.addPhaseOrdering(FIRST, Hook.DEFAULT_PHASE);
        Environment.GRAVITY.register(FIRST, entity -> {
            Level level = entity.level();
            return owns(level) ? SpaceGravity.factor(level, entity.getY())
                    : Double.NaN;
        });
        Environment.DELIVERY_REFUSAL.addPhaseOrdering(FIRST, Hook.DEFAULT_PHASE);
        Environment.DELIVERY_REFUSAL.register(FIRST, level -> SpaceLevels.isSpace(level)
                ? Component.translatable("wfntm.empyrean.no_delivery") : null);
        // last: NTM: Space sends relays and miners to other bodies wherever they are launched
        Environment.SATELLITES.addPhaseOrdering(Hook.DEFAULT_PHASE, LAST);
        Environment.SATELLITES.register(LAST, (level, pos, launched) -> {
            if (pos == null || !SpaceLevels.isSpace(level)) {
                return null;
            }
            SpaceLevels.Frame frame = SpaceLevels.frameAt(Universe.server(), pos.getX(), pos.getY(), pos.getZ());
            ServerLevel below = frame == null ? null
                    : frame.body().body().dimension().map(level.getServer()::getLevel).orElse(null);
            return below;
        });
    }

    /** The planet or moon whose surface {@code level} is, or null. */
    private static Universe.Entry body(Level level) {
        return (level.isClientSide() ? Universe.client() : Universe.server()).home(level.dimension());
    }

    /** Whether Empyrean draws {@code level}'s sky and weather: it is space or a body's surface. */
    public static boolean owns(Level level) {
        return SpaceLevels.isSpace(level) || body(level) != null;
    }

    /** Whether {@code level} is Empyrean's and has no air: space or an airless body. */
    public static boolean airless(Level level) {
        if (SpaceLevels.isSpace(level)) {
            return true;
        }
        Universe.Entry body = body(level);
        return body != null && Air.of(body).isEmpty();
    }
}
