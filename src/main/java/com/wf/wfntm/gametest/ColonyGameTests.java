package com.wf.wfntm.gametest;

import com.hbm.config.RadiationConfig;
import com.hbm.entity.mob.glyphid.EntityGlyphid;
import com.hbm.handler.pollution.PollutionHandler;
import com.hbm.handler.pollution.PollutionType;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.colony.api.PollutionSources;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ColonyGameTests {

    private ColonyGameTests() {
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "colony_pollution")
    public static void ntmSootDrawsWflibGlyphids(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(40, 2, 40));
        helper.assertFalse(EntityGlyphid.spawns(level, pos), "NTM glyphid spawning still on");
        if (!RadiationConfig.enablePollution) {
            helper.succeed();
            return;
        }
        PollutionHandler.incrementPollution(level, pos, PollutionType.SOOT, 500F);
        try {
            helper.assertTrue(PollutionSources.at(level, pos.getX(), pos.getZ()) >= 1D, "NTM soot is no colony pressure");
            BlockPos spot = PollutionSources.hotspot(level, pos.getX() + 150, pos.getZ(), 256);
            helper.assertTrue(spot != null && Math.abs(spot.getX() - pos.getX()) <= 64
                    && Math.abs(spot.getZ() - pos.getZ()) <= 64, "scouts not pointed at the soot: " + spot);
        } finally {
            PollutionHandler.setPollution(level, pos, PollutionType.SOOT, 0F);
        }
        helper.succeed();
    }
}
