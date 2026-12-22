package com.wf.wfntm.grenade.client;

import com.hbm.items.ModDataComponents;
import com.hbm.items.ModEntityItems;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/** Fuze and extra of a converted NTM grenade, by NTM's part names. */
public final class NtmGrenadeTooltip {
    private NtmGrenadeTooltip() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ItemTooltipEvent.class, e -> ModDataComponents.GRENADE.get(e.getItemStack())
                .ifPresent(data -> {
                    if (e.getItemStack().is(ModEntityItems.grenade_universal.get())) {
                        return;
                    }
                    e.getToolTip().add(Component.translatable(ModEntityItems.grenade_fuze.get(data.fuze()).getDescriptionId())
                            .withStyle(ChatFormatting.YELLOW));
                    if (data.extra() != null) {
                        e.getToolTip().add(Component.translatable(
                                ModEntityItems.grenade_extra.get(data.extra()).getDescriptionId()).withStyle(ChatFormatting.RED));
                    }
                }));
    }
}
