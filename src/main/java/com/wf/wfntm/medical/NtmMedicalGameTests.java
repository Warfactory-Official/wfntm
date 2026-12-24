package com.wf.wfntm.medical;

import com.hbm.handler.ConsumableTreatments;
import com.wf.wfntm.gun.NtmAmmoFireGameTests;
import com.wf.wfmedical.body.MedicalProfile;
import com.wf.wfmedical.body.api.MedicalHealing;
import com.wf.wfmedical.body.attachment.MedicalAttachments;
import java.util.ArrayList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** NTM medicine on a wounded WFMedical body ({@code runGameTestServer -PwithWfmedical}). */
@GameTestHolder("wfntm_medical")
@PrefixGameTestTemplate(false)
public final class NtmMedicalGameTests {

    private NtmMedicalGameTests() {
    }

    @GameTest(template = "empty_80")
    public static void stimpakAndMedBagHealWounds(GameTestHelper helper) {
        for (String item : new String[] {"syringe_metal_stimpak", "med_bag"}) {
            ServerPlayer player = patient(helper);
            MedicalHealing.drain(player, 8);
            float before = player.getHealth();
            helper.assertTrue(before < player.getMaxHealth(), "not wounded");
            use(helper, player, item);
            float after = player.getHealth();
            player.discard();
            helper.assertTrue(after > before, item + " healed nothing: " + before + " -> " + after);
        }
        helper.succeed();
    }

    @GameTest(template = "empty_80")
    public static void bloodIvMovesRealBlood(GameTestHelper helper) {
        ServerPlayer player = patient(helper);
        MedicalProfile profile = MedicalAttachments.get(player).getProfile();
        double full = profile.getBloodMl();
        use(helper, player, "iv_empty");
        double drawn = full - profile.getBloodMl();
        use(helper, player, "iv_blood");
        double after = profile.getBloodMl();
        player.discard();
        helper.assertTrue(Math.abs(drawn - 500) < 1, "drawn: " + drawn);
        helper.assertTrue(Math.abs(full - after) < 1, "after transfusion: " + after + " of " + full);
        helper.succeed();
    }

    /** A real player: NTM's empty blood bag refuses fake ones. */
    private static ServerPlayer patient(GameTestHelper helper) {
        ServerPlayer player = NtmAmmoFireGameTests.player(helper, new ArrayList<>());
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static void use(GameTestHelper helper, ServerPlayer player, String item) {
        var found = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("hbm", item));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(found));
        // some items run their treatment from their own use(), the rest through NTM's click hook
        if (!ConsumableTreatments.clicked(player, InteractionHand.MAIN_HAND).consumesAction()) {
            player.getMainHandItem().use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        }
    }
}
