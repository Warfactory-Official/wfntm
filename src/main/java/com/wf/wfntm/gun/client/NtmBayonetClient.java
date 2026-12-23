package com.wf.wfntm.gun.client;

import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.Mount;
import com.wf.mineassault.gun.client.GunKeys;
import com.wf.mineassault.gun.client.LocalGun;
import com.wf.mineassault.pack.def.GunAction;
import com.wf.mineassault.pack.def.Slot;
import com.wf.wfntm.WfNtm;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid = WfNtm.MOD_ID, value = Dist.CLIENT)
public final class NtmBayonetClient {
    private static boolean wasDown;
    private static long next;

    private NtmBayonetClient() { }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        boolean down = mc.player != null && mc.player.isAlive() && mc.screen == null && GunKeys.ALT_FIRE.isDown();
        if (down && !wasDown && mc.level != null && mc.level.getGameTime() >= next) {
            var stack = mc.player.getMainHandItem();
            var animator = LocalGun.animator();
            if (stack.getItem() instanceof GunItem && animator != null && !animator.busy(LocalGun.now(0))) {
                Mount mount = LocalGun.state(stack).attachments().get(Slot.BARREL);
                if (mount != null && mount.def().id().getNamespace().equals(WfNtm.MOD_ID)
                        && (mount.def().id().getPath().equals("mas36_bayonet")
                        || mount.def().id().getPath().equals("carbine_bayonet"))) {
                    animator.play(GunAction.STAB, LocalGun.now(0));
                    next = mc.level.getGameTime() + 30;
                }
            }
        }
        wasDown = down;
        if (mc.level == null) next = 0;
    }
}
