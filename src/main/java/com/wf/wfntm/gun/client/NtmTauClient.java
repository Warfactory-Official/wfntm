package com.wf.wfntm.gun.client;

import com.hbm.sound.ModGunSounds;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.GunLogic;
import com.wf.mineassault.gun.client.LocalGun;
import com.wf.wfntm.WfNtm;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** The original Tau's rising loop while the alternate trigger is held. */
@EventBusSubscriber(modid = WfNtm.MOD_ID, value = Dist.CLIENT)
public final class NtmTauClient {
    private static final ResourceLocation TAU = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "gun_tau");
    private static ChargeLoop loop;

    private NtmTauClient() {
    }

    private static boolean charging(Minecraft mc) {
        if (mc.player == null || !mc.player.isAlive() || mc.screen != null || mc.player.isSpectator()
                || !LocalGun.altTriggerHeld()) return false;
        ItemStack stack = mc.player.getMainHandItem();
        return stack.getItem() instanceof GunItem gun && gun.def().id().equals(TAU)
                && GunLogic.roundsLeft(gun.def(), LocalGun.state(stack)) > 0;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (charging(mc)) {
            if (loop == null || loop.isStopped()) {
                loop = new ChargeLoop();
                mc.getSoundManager().play(loop);
            }
        } else if (loop != null) {
            loop.end();
            loop = null;
        }
    }

    private static final class ChargeLoop extends AbstractTickableSoundInstance {
        private int ticks;

        private ChargeLoop() {
            super(ModGunSounds.TAU_LOOP.get(), SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
            looping = true;
            volume = 1;
            var player = Minecraft.getInstance().player;
            if (player != null) {
                x = player.getX();
                y = player.getY();
                z = player.getZ();
            }
        }

        private void end() {
            stop();
        }

        @Override
        public void tick() {
            Minecraft mc = Minecraft.getInstance();
            if (!charging(mc)) {
                stop();
                return;
            }
            x = mc.player.getX();
            y = mc.player.getY();
            z = mc.player.getZ();
            pitch = 0.75F + ticks++ * 0.01F;
        }
    }
}
