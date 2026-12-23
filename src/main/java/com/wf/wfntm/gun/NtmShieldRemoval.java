package com.wf.wfntm.gun;

import com.hbm.capability.HbmLivingProps;
import com.hbm.lib.ModDamageSources;
import com.hbm.util.EntityDamageUtil;
import com.wf.mineassault.fire.ShotFired;
import com.wf.mineassault.gun.Guns;
import com.wf.mineassault.gun.Mount;
import com.wf.mineassault.pack.def.Slot;
import com.wf.mineassault.gun.GunItem;
import com.wf.wfntm.WfNtm;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/** The unshielded Panzerschreck burns its operator on each fired rocket, as in NTM. */
@EventBusSubscriber(modid = WfNtm.MOD_ID)
public final class NtmShieldRemoval {
    private static final ResourceLocation GUN = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "gun_panzerschreck");
    private static final ResourceLocation PART = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "panzerschreck_shield_removal");
    private static final Slot SHIELD = Slot.SKIN;

    private NtmShieldRemoval() { }

    @SubscribeEvent
    public static void fired(ShotFired event) {
        var player = event.player;
        var stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof GunItem gun) || !gun.def().id().equals(GUN)) return;
        Mount mount = Guns.state(stack).attachments().get(SHIELD);
        if (mount == null || !mount.def().id().equals(PART)) return;
        HbmLivingProps.getData(player).fire += 100;
        EntityDamageUtil.attackEntityFromIgnoreIFrame(player,
                ModDamageSources.bullet(player.serverLevel(), ModDamageSources.DamageClass.FIRE.type(), player, player), 4F);
    }
}
