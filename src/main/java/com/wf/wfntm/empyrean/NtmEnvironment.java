package com.wf.wfntm.empyrean;

import com.golem.spacemod.space.SpaceGravity;
import com.golem.spacemod.space.SpaceLevels;
import com.golem.spacemod.space.Universe;
import com.hbm.api.environment.Environment;
import com.hbm.api.environment.SkyOwnership;
import com.hbm.inventory.fluid.Fluids;
import dev.golem.core.hook.Verdict;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * Answers NTM's {@link Environment} for Empyrean's places: space is orbit and vacuum, a body without air is a vacuum
 * surface. A body with air is left to NTM's own Earth.
 */
final class NtmEnvironment {

    private NtmEnvironment() {
    }

    static void init() {
        SkyOwnership.OWNERS.register(level -> SpaceLevels.isSpace(level) || body(level) != null);
        Environment.ORBIT.register(level -> SpaceLevels.isSpace(level) ? Verdict.ALLOW : Verdict.PASS);
        Environment.SURFACE.register(level -> body(level) != null ? Verdict.ALLOW : Verdict.PASS);
        Environment.PRESSURE.register((level, pos) -> airless(level) ? 0 : Double.NaN);
        Environment.BREATHING.register((level, pos, amount) -> airless(level) ? Verdict.DENY : Verdict.PASS);
        Environment.COMPRESSION.register((level, pos, amount) -> airless(level) ? Verdict.DENY : Verdict.PASS);
        Environment.GROWTH.register((level, pos) -> airless(level) ? Verdict.DENY : Verdict.PASS);
        Environment.GROUNDWATER.register((level, pos) -> airless(level) ? Fluids.NONE : null);
        Environment.GRAVITY.register(entity -> {
            Level level = entity.level();
            return SpaceLevels.isSpace(level) || body(level) != null ? SpaceGravity.factor(level, entity.getY())
                    : Double.NaN;
        });
        Environment.DELIVERY_REFUSAL.register(level -> SpaceLevels.isSpace(level)
                ? Component.translatable("wfntm.empyrean.no_delivery") : null);
        Environment.SATELLITES.register((level, pos, launched) -> {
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

    private static boolean airless(Level level) {
        if (SpaceLevels.isSpace(level)) {
            return true;
        }
        Universe.Entry body = body(level);
        return body != null && body.body().atmosphere().isEmpty();
    }
}
