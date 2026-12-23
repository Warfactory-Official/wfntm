package com.wf.wfntm.gametest;

import com.hbm.capability.HbmLivingProps;
import com.hbm.lib.ModDamageSources;
import com.hbm.util.EntityDamageUtil;
import com.mojang.authlib.GameProfile;
import com.wf.mineassault.fire.ShotFired;
import com.wf.mineassault.gun.Guns;
import com.wf.mineassault.gun.Mount;
import com.wf.mineassault.pack.def.Slot;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.gun.NtmShieldRemoval;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ShieldRemovalGameTests {
    private ShieldRemovalGameTests() { }

    @GameTest(template = "empty_80")
    public static void burnsOnlyWithoutShield(GameTestHelper helper) {
        var profile = new GameProfile(UUID.randomUUID(), "wfntm_shield");
        var player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), profile, ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(helper.getLevel().getServer(), new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(profile, false));
        helper.getLevel().addFreshEntity(player);
        var gun = item("gun_panzerschreck");
        var removal = item("panzerschreck_shield_removal");
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, gun);
        int fire = HbmLivingProps.getData(player).fire;
        float health = player.getHealth();
        NtmShieldRemoval.fired(new ShotFired(player, Vec3.ZERO));
        helper.assertTrue(HbmLivingProps.getData(player).fire == fire && player.getHealth() == health, "shielded shot");
        Guns.set(gun, Guns.state(gun).withAttachments(Map.of(Slot.SKIN, Mount.of(removal.getItemHolder(), 0))));
        NtmShieldRemoval.fired(new ShotFired(player, Vec3.ZERO));
        helper.assertTrue(HbmLivingProps.getData(player).fire == fire + 100, "unshielded fire");
        float actual = player.getHealth();
        player.setHealth(health);
        EntityDamageUtil.attackEntityFromIgnoreIFrame(player,
                ModDamageSources.bullet(helper.getLevel(), ModDamageSources.DamageClass.FIRE.type(), player, player), 4F);
        helper.assertTrue(player.getHealth() == actual, "unshielded damage matches NTM");
        player.discard();
        helper.succeed();
    }

    private static ItemStack item(String name) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, name)));
    }
}
