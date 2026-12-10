package com.wf.wfntm.gametest;

import com.hbm.capability.HbmLivingProps;
import com.mojang.authlib.GameProfile;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.hazard.api.ContaminationUtil;
import com.wf.wflib.hazard.api.LivingHazardProps;
import com.wf.wflib.radiation.RadiationSystem;
import com.wf.wflib.radiation.api.RadiationField;
import com.wf.wflib.respiration.api.AirThreats;
import com.wf.wflib.respiration.api.Respiration;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HazardGameTests {

    private static final BlockPos SPOT = new BlockPos(20, 2, 20);

    private HazardGameTests() {
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "hazard_radiation")
    public static void wflibRadiationIsNtms(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(SPOT);
        helper.assertFalse(RadiationSystem.active(), "WFLib field sim still owns radiation");

        double before = com.hbm.handler.radiation.RadiationSystemNT.getRadForCoord(level, pos);
        RadiationField.source(level, pos, 50D, 1000D);
        double after = com.hbm.handler.radiation.RadiationSystemNT.getRadForCoord(level, pos);
        helper.assertTrue(after > before, "WFLib source did not land in NTM's field: " + before + " -> " + after);
        helper.assertTrue(RadiationField.at(level, pos) == after, "WFLib field read is not NTM's");

        Cow cow = helper.spawn(EntityType.COW, SPOT);
        LivingHazardProps.incrementRadiation(cow, 40D);
        helper.assertTrue(HbmLivingProps.getRadiation(cow) == 40D, "WFLib dose write missed NTM's store");
        ContaminationUtil.contaminate(cow, ContaminationUtil.HazardType.RADIATION,
                ContaminationUtil.ContaminationType.RAD_BYPASS, 10D);
        helper.assertTrue(HbmLivingProps.getRadiation(cow) == 50D
                        && LivingHazardProps.getRadiation(cow) == 50D,
                "WFLib contaminate not routed through NTM: " + HbmLivingProps.getRadiation(cow));
        cow.discard();
        RadiationField.source(level, pos, 0D, 0D);
        com.hbm.handler.radiation.RadiationSystemNT.setRadForCoord(level, pos, 0D);
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "hazard_masks")
    public static void ntmMaskProtectsInWflib(GameTestHelper helper) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "wfntm_mask"));
        helper.assertTrue(Respiration.pass(p, AirThreats.GAS) == 1D, "bare face filters gas");
        p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(
                BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("hbm", "ajr_helmet"))));
        helper.assertTrue(Respiration.pass(p, AirThreats.GAS) == 0D, "NTM sealed helmet does not filter WFLib gas");
        helper.assertTrue(Respiration.pass(p, AirThreats.NERVE) == 1D, "AJR helmet is not rated for nerve agent");
        p.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
        helper.succeed();
    }
}
