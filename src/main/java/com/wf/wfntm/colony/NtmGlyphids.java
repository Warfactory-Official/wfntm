package com.wf.wfntm.colony;

import com.hbm.config.MobConfig;
import com.hbm.entity.mob.glyphid.EntityGlyphid;
import com.hbm.handler.pollution.PollutionHandler;
import com.hbm.handler.pollution.PollutionSavedData;
import com.hbm.handler.pollution.PollutionType;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.colony.api.PollutionSources;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/** WFLib colonies own glyphids: NTM glyphid spawns off; NTM soot provokes colonies and draws scouts. */
public final class NtmGlyphids {

    private static final int REGION = 1 << PollutionSavedData.REGION_BITS;

    private NtmGlyphids() {
    }

    public static void init() {
        EntityGlyphid.SPAWN.register((level, pos) -> false);
        PollutionHandler.SCOUT_SPAWN.register((level, pos) -> false);
        PollutionSources.SOURCES.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_soot"), 0,
                new PollutionSources.Source() {
                    @Override
                    public double at(ServerLevel level, int x, int z) {
                        return PollutionHandler.getPollution(level, new BlockPos(x, 0, z), PollutionType.SOOT)
                                / MobConfig.sootStep;
                    }

                    @Override
                    @Nullable
                    public BlockPos hotspot(ServerLevel level, int x, int z, int radius) {
                        return NtmGlyphids.hotspot(level, x, z, radius);
                    }
                });
    }

    /** Region centre with the most soot within {@code radius}; regions under one soot step ignored. */
    @Nullable
    private static BlockPos hotspot(ServerLevel level, int x, int z, int radius) {
        PollutionSavedData data = PollutionSavedData.getExisting(level);
        if (data == null) {
            return null;
        }
        long r2 = (long) radius * radius;
        BlockPos best = null;
        float bestSoot = MobConfig.sootStep;
        for (var e : data.pollution.entrySet()) {
            int cx = e.getKey().x * REGION + REGION / 2;
            int cz = e.getKey().z * REGION + REGION / 2;
            long dx = cx - x;
            long dz = cz - z;
            float soot = e.getValue().pollution[PollutionType.SOOT.ordinal()];
            if (dx * dx + dz * dz <= r2 && soot >= bestSoot) {
                best = new BlockPos(cx, 0, cz);
                bestSoot = soot;
            }
        }
        return best;
    }
}
