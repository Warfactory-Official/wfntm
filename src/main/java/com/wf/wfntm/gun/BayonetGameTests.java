package com.wf.wfntm.gun;

import com.mojang.authlib.GameProfile;
import com.wf.mineassault.fire.ServerFire;
import com.wf.mineassault.gun.Guns;
import com.wf.mineassault.gun.Gates;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.Mount;
import com.wf.mineassault.pack.def.Slot;
import com.wf.mineassault.pack.def.GunAction;
import com.wf.wfntm.WfNtm;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BayonetGameTests {
    private BayonetGameTests() { }

    @GameTest(template = "empty_80", timeoutTicks = 80)
    public static void stabsOnceAfterDelay(GameTestHelper h) {
        var profile = new GameProfile(UUID.randomUUID(), "wfntm_bayonet");
        var player = new ServerPlayer(h.getLevel().getServer(), h.getLevel(), profile, ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(h.getLevel().getServer(), new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(Packet<?> packet, PacketSendListener listener) { }
            @Override public boolean hasChannel(ResourceLocation id) { return true; }
        };
        BlockPos pos = h.absolutePos(new BlockPos(3, 2, 3));
        player.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
        player.setYRot(0);
        player.setXRot(0);
        h.getLevel().addFreshEntity(player);
        var target = EntityType.HUSK.create(h.getLevel());
        target.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + 2.5);
        target.setNoAi(true);
        h.getLevel().addFreshEntity(target);
        ItemStack gun = item("gun_carbine"), bayonet = item("carbine_bayonet");
        h.assertTrue(((GunItem) gun.getItem()).def().animations().containsKey(GunAction.STAB), "stab motion loads");
        Guns.set(gun, Guns.state(gun).withAttachments(Map.of(Slot.BARREL, Mount.of(bayonet.getItemHolder(), 0))));
        player.setItemInHand(InteractionHand.MAIN_HAND, gun);
        float health = target.getHealth();
        ServerFire.altFeature(player);
        h.assertTrue(Gates.refusal(player, Gates.Activity.FIRE) != null, "stab blocks firing");
        ServerFire.altFeature(player);
        h.runAfterDelay(14, () -> {
            NtmBayonet.tickPlayer(player);
            h.assertTrue(target.getHealth() == health, "stab must wait");
        });
        h.runAfterDelay(16, () -> {
            NtmBayonet.tickPlayer(player);
            h.assertTrue(target.getHealth() < health, "bayonet should hit");
            float after = target.getHealth();
            NtmBayonet.tickPlayer(player);
            h.assertTrue(target.getHealth() == after, "bayonet must hit only once");
        });
        h.runAfterDelay(31, () -> {
            NtmBayonet.tickPlayer(player);
            h.assertTrue(Gates.refusal(player, Gates.Activity.FIRE) == null, "stab releases firing");
            ServerFire.forget(player);
            player.discard();
            target.discard();
            h.succeed();
        });
    }

    private static ItemStack item(String name) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, name)));
    }
}
