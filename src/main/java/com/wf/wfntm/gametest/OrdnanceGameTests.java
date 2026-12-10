package com.wf.wfntm.gametest;

import com.hbm.blocks.ModExplosivesBlocks;
import com.hbm.blocks.bomb.Landmine;
import com.hbm.interfaces.IBomb;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.mine.NtmMines;
import com.wf.wflib.demolition.api.DemolitionContent;
import com.wf.wflib.demolition.api.IDetonatable;
import com.wf.wflib.mine.api.MineEntity;
import com.wf.wflib.mine.api.MineModels;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class OrdnanceGameTests {

    private static final BlockPos MINE = new BlockPos(20, 1, 20);
    private static final BlockPos CHARGE = new BlockPos(50, 1, 50);

    private OrdnanceGameTests() {
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "ordnance_mine")
    public static void ntmMineBlockBecomesWflibMine(GameTestHelper helper) {
        helper.assertTrue(MineModels.size(NtmMines.preset(Landmine.Type.HE)).y > 0.1D,
                "NTM marelet model not read (cross-mod glTF bounds)");
        helper.setBlock(MINE, ModExplosivesBlocks.mine_he.get());
        helper.succeedWhen(() -> {
            helper.assertBlockNotPresent(ModExplosivesBlocks.mine_he.get(), MINE);
            List<MineEntity> mines = helper.getLevel().getEntitiesOfClass(MineEntity.class,
                    new AABB(helper.absolutePos(MINE)).inflate(1D));
            helper.assertTrue(mines.size() == 1
                            && NtmMines.preset(Landmine.Type.HE).equals(mines.get(0).getPresetId()),
                    "NTM mine block not converted: " + mines);
            mines.forEach(m -> m.discard());
        });
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "ordnance_detonators")
    public static void detonatorsCrossFire(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ntm = helper.absolutePos(CHARGE);
        helper.setBlock(CHARGE, ModExplosivesBlocks.det_charge.get());
        helper.assertTrue(IDetonatable.isExplosive(level.getBlockState(ntm)), "WFLib detonator cannot link NTM charge");
        helper.assertTrue(IDetonatable.tryDetonate(level, ntm, null), "WFLib detonator did not fire NTM charge");
        helper.assertBlockNotPresent(ModExplosivesBlocks.det_charge.get(), CHARGE);

        BlockPos wf = helper.absolutePos(CHARGE.east(10));
        helper.setBlock(CHARGE.east(10), DemolitionContent.MINING_CHARGE.get());
        IBomb bomb = IBomb.at(level, wf, level.getBlockState(wf));
        helper.assertTrue(bomb != null && bomb.explode(level, wf, null).wasSuccessful(),
                "NTM detonator did not fire WFLib charge");
        helper.succeed();
    }
}
