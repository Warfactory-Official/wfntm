package com.wf.wfntm.player.client;

import com.hbm.client.HbmKeybindsClient;
import com.hbm.client.render.armor.ArmorRenderer;
import dev.golem.core.world.ArmorSlot;
import com.wf.ahf.client.body.FirstPersonBody;
import com.wf.mineassault.gun.GunItem;

/** Held MA gun owns attack/use; NTM helmet, mask and head pieces hidden on the AHF first-person body. */
public final class NtmPlayerClientHooks {

    private NtmPlayerClientHooks() {
    }

    public static void init() {
        HbmKeybindsClient.GUN_INPUT_VETO.register(player -> player.getMainHandItem().getItem() instanceof GunItem
                || player.getOffhandItem().getItem() instanceof GunItem);
        ArmorRenderer.PART_FILTER.register((wearer, slot, part) -> wearer == null || !FirstPersonBody.drawing(wearer)
                || slot != ArmorSlot.HELMET && !"HEAD".equals(part));
    }
}
