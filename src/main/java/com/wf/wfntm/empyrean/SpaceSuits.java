package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.suit.Suit;
import com.golem.spacemod.api.suit.SuitEvent;
import com.ntmspace.breathing.Breathing;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * One suit for both mods: Empyrean's thrusters are part of the sealed armour that NTM: Space's oxygen needs. Whether its
 * wearer breathes is Space's to say, in Empyrean's space too.
 */
final class SpaceSuits {
    private SpaceSuits() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener((SuitEvent.Toggle event) -> {
            Player player = event.player();
            if (event.on() && !wears(player)) {
                event.setCanceled(true);
                if (player.level().isClientSide()) {
                    player.displayClientMessage(Component.translatable("wfntm.empyrean.no_suit"), true);
                }
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post event) -> {
            if (event.getEntity() instanceof ServerPlayer player && player.tickCount % 20 == 0 && Suit.isOn(player) && !wears(player)) {
                Suit.setOn(player, false);
            }
        });
    }

    static boolean wears(Player player) {
        if (player.isCreative() || player.isSpectator()) {
            return true;
        }
        for (var slot : Breathing.ARMOR_SLOTS) {
            if (!Breathing.canSeal(player.getItemBySlot(slot))) {
                return false;
            }
        }
        return true;
    }
}
