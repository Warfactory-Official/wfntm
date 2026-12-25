package com.wf.wfntm.empyrean.client;

import com.golem.spacemod.api.sky.client.SkyRenderEvent;
import com.golem.spacemod.client.sky.Climb;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.ntmspace.client.WarSky;
import com.ntmspace.world.SkyMath;
import com.ntmspace.world.SpaceSkyColors;
import com.wf.wfntm.empyrean.NtmEnvironment;
import dev.golem.core.world.Skies;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * NTM: Space's lightning over Eve and its war's impacts, under Empyrean's sky: they add to the sky, the fog the ground
 * fades into and the daylight. Vanilla's option to hide lightning flashes hides them; the rumble stays.
 */
public final class SkyFlash {
    private SkyFlash() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(SkyRenderEvent.Post.class, SkyFlash::sky);
        // after Empyrean and SpaceFog have set the colour
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ViewportEvent.ComputeFogColor.class, SkyFlash::fog);
        Skies.MODIFIERS.register(new Skies.Modifier() {
            @Override
            public boolean active(Level level) {
                return level.isClientSide() && strength(level, 0) > 0;
            }

            @Override
            public float skyLight(Level level, float light) {
                return SkyMath.eveSunBrightness(light, strength(level, 0));
            }
        });
    }

    /** 0 to 1, less with the camera's height as the air thins; 0 away from Empyrean's planets. */
    private static float strength(Level level, float partialTick) {
        // Space's own war flash is 50 times white until its last moment; here it fades out with the shock wave
        float flash = Math.max(SpaceSkyColors.eveFlash(level, partialTick), Math.min(1, WarSky.skyFlash(level) / 50) / 2);
        Minecraft mc = Minecraft.getInstance();
        if (flash <= 0 || !NtmEnvironment.owns(level) || mc.options.hideLightningFlash().get()) {
            return 0;
        }
        return flash * (float) (1 - Climb.ballShown(mc.gameRenderer.getMainCamera().getPosition().y));
    }

    private static void sky(SkyRenderEvent.Post event) {
        var draw = event.draw();
        // the haze over the sky has the fog's colour, flash and all
        float flash = strength(draw.level(), draw.partialTick()) * (1 - SpaceFog.share(draw.level(), draw.camera()));
        if (flash > 0 && SpaceFog.airColored(draw.camera())) {
            RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE);
            SpaceFog.fill(flash, flash, flash, 1);
        }
    }

    private static void fog(ViewportEvent.ComputeFogColor event) {
        if (!SpaceFog.airColored(event.getCamera())) {
            return;
        }
        float flash = strength(event.getCamera().getEntity().level(), (float) event.getPartialTick());
        event.setRed(Math.min(1, event.getRed() + flash));
        event.setGreen(Math.min(1, event.getGreen() + flash));
        event.setBlue(Math.min(1, event.getBlue() + flash));
    }
}
