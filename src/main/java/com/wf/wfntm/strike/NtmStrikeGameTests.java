package com.wf.wfntm.strike;

import com.hbm.entity.logic.EntityBomber;
import com.hbm.items.tool.ItemBombCaller;
import com.hbm.items.ModExplosivesItems;
import com.hbm.tileentity.machine.TileEntityMachineRadarNT;
import com.hbm.blocks.ModRadarUtilityBlocks;
import com.wf.combinedassault.CombinedAssault;
import com.wf.combinedassault.pack.CommonAssetsManager;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.pda.api.PdaContent;
import com.wf.wflib.pda.gametest.PdaUplinkGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The PDA's air strike, and CombinedAssault aircraft on NTM's radar. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NtmStrikeGameTests {
    private NtmStrikeGameTests() {
    }

    @GameTest(template = "empty_80", timeoutTicks = 40, batch = "pda_strike")
    public static void aStrikeSpendsOneDesignator(GameTestHelper helper) {
        BlockPos at = helper.absolutePos(new BlockPos(20, 2, 20));
        FakePlayer player = PdaUplinkGameTest.player(helper, 0x71, 1, at);
        player.getInventory().clearContent();
        ItemStack designator = new ItemStack(ModExplosivesItems.bomb_caller.get(ItemBombCaller.Type.CARPET));
        player.getInventory().setItem(3, designator);
        expect(helper, player, at.getX() + 10, at.getZ(), "no_pda");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PdaContent.PDA.get()));
        expect(helper, player, at.getX() + 600, at.getZ(), "range");
        helper.assertTrue(designator.getCount() == 1, "spent on a refusal");
        expect(helper, player, at.getX() + 10, at.getZ(), "called");
        helper.assertTrue(player.getInventory().getItem(3).isEmpty(), "designator not spent");
        expect(helper, player, at.getX() + 10, at.getZ(), "none");
        helper.runAfterDelay(2, () -> {
            // the bomber spawns well away from the target and flies in
            var bombers = helper.getLevel().getEntitiesOfClass(EntityBomber.class,
                    new AABB(at).inflate(600, 600, 600), b -> true);
            helper.assertTrue(bombers.size() == 1 && bombers.getFirst().payload().equals("carpet"),
                    "bombers: " + bombers);
            bombers.getFirst().discard(); // before it bombs the other tests
            helper.succeed();
        });
    }

    private static void expect(GameTestHelper helper, FakePlayer player, int x, int z, String outcome) {
        String got = NtmPdaStrikes.call(player, "carpet", x, z);
        helper.assertTrue(got.equals("wfntm.pda.strike." + outcome), "expected " + outcome + ", got " + got);
    }

    @GameTest(template = "empty_80", timeoutTicks = 60, batch = "radar_vehicles")
    public static void anAircraftShowsOnNtmRadar(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(30, 0, 30)).atY(100);
        level.setBlockAndUpdate(pos, ModRadarUtilityBlocks.machine_radar.get().defaultBlockState());
        TileEntityMachineRadarNT radar = (TileEntityMachineRadarNT) level.getBlockEntity(pos);
        radar.power = TileEntityMachineRadarNT.maxPower;
        ResourceLocation id = CombinedAssault.modLocation("mavic");
        Vec3 up = Vec3.atBottomCenterOf(pos.offset(10, 60, 10));
        AbstractVehicle aircraft = CommonAssetsManager.vehicleDataManager().getVehicleData(id).orElseThrow()
                .construct(level, up, 0, 0);
        aircraft.setDisplayId(id);
        aircraft.setNoGravity(true);
        level.addFreshEntity(aircraft);
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(radar.entries.stream().anyMatch(e -> e.entityID == aircraft.getId()),
                    "not on radar at " + aircraft.position() + ": " + radar.entries.size() + " entries");
            aircraft.discard();
            level.destroyBlock(pos, false);
            helper.succeed();
        });
    }
}
