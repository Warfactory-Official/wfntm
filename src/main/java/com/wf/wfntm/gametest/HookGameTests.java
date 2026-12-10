package com.wf.wfntm.gametest;

import com.hbm.explosion.vanillant.ExplosionVNT;
import com.hbm.explosion.vanillant.standard.BlockAllocatorStandard;
import com.hbm.explosion.vanillant.standard.BlockProcessorStandard;
import com.hbm.explosion.vanillant.standard.EntityProcessorCross;
import com.hbm.explosion.vanillant.standard.PlayerProcessorStandard;
import com.hbm.items.ModGunItems;
import com.hbm.items.weapon.sedna.ItemGunBaseNT;
import com.hbm.items.weapon.sedna.factory.ConfettiUtil;
import com.mojang.authlib.GameProfile;
import com.wf.ahf.stance.AhfStance;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.explosion.NtmBlasts;
import com.wf.wflib.core.api.WFSystems;
import com.wf.wflib.explosion.api.ExplosionAEF;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HookGameTests {

    private static final BlockPos BLAST = new BlockPos(40, 4, 40);

    private HookGameTests() {
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "hook_vnt")
    public static void vntBlastRunsAsAef(GameTestHelper helper) {
        BlockPos stone = BLAST.east();
        helper.setBlock(stone, Blocks.STONE);
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(BLAST));
        AtomicReference<ExplosionAEF> seen = new AtomicReference<>();
        NtmBlasts.Override capture = (vnt, aef) -> seen.set(aef);
        NtmBlasts.OVERRIDES.add(capture);
        try {
            new ExplosionVNT(helper.getLevel(), at.x, at.y, at.z, 6F)
                    .setBlockAllocator(new BlockAllocatorStandard(16))
                    .setBlockProcessor(new BlockProcessorStandard().setNoDrop())
                    .setEntityProcessor(new EntityProcessorCross(7.5D))
                    .setPlayerProcessor(new PlayerProcessorStandard())
                    .explode();
        } finally {
            NtmBlasts.OVERRIDES.remove(capture);
        }
        helper.assertTrue(seen.get() != null, "VNT blast did not reach AEF / overrides");
        helper.assertBlockNotPresent(Blocks.STONE, stone);
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "hook_player")
    public static void downedCannotFireNtmGuns(GameTestHelper helper) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "wfntm_downed"));
        ItemStack gun = new ItemStack(ModGunItems.gun_light_revolver.get());
        helper.assertTrue(ItemGunBaseNT.FIRE_PERMISSION.invoker().allowed(p, gun), "standing player refused");
        AhfStance.setDowned(p, true);
        helper.assertFalse(ItemGunBaseNT.FIRE_PERMISSION.invoker().allowed(p, gun), "downed player may fire");
        AhfStance.setDowned(p, false);
        helper.assertTrue(ConfettiUtil.CONFETTI.invoker().allow(p, ConfettiUtil.Kind.GIB) != WFSystems.enabled("ragdoll"),
                "player gib not vetoed by WFLib ragdolls");
        helper.succeed();
    }
}
