package com.wf.wfntm.gun.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.wf.mineassault.gun.GunState;
import com.wf.mineassault.gun.client.LocalGun;
import com.wf.mineassault.pack.RigRole;
import com.wf.mineassault.pack.def.GunAction;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.mineassault.view.GunDrawObservers;
import com.wf.wfntm.WfNtm;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4fc;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.function.Function;

/** The laser rifle's scope screen: its charge bar (the sight's {@code mask}, drawn full) dimmed past the shots left. */
@EventBusSubscriber(modid = WfNtm.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class NtmLaserSight implements GunDrawObservers {
    private static final ResourceLocation GUN = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "gun_lasrifle");
    private static final ResourceLocation BAR = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "textures/reticle/lasrifle_charge.png");
    /** The bar's ends in the image, px. */
    private static final int FROM = 83, TO = 172;
    private static final float SPENT = 0.25F;
    @Nullable
    private static NativeImage full;
    @Nullable
    private static DynamicTexture texture;
    private static int shown = -1;

    private NtmLaserSight() {
    }

    @SubscribeEvent
    static void setup(FMLClientSetupEvent event) {
        GunDrawObservers.OBSERVERS.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "laser_sight"), 0, new NtmLaserSight());
    }

    @Override
    public void drawn(Entity holder, GunDef def, boolean inHand, Matrix4fc at, Function<RigRole, Matrix4fc> node,
                      @Nullable GunAction action, float actionS) {
        if (!inHand || !def.id().equals(GUN) || !(holder instanceof LocalPlayer player)
                || !(def.feed() instanceof GunDef.Feed.Internal feed)
                || !NtmGunScreens.holds(player, GUN)) { // a gun being put away is drawn after the hand has the next item
            return;
        }
        GunState gun = LocalGun.state(player.getMainHandItem());
        int shots = gun.internal().total() + (gun.chamber().isPresent() ? 1 : 0);
        int edge = FROM + Math.round((TO - FROM) * Math.min(1, shots / (float) feed.capacity()));
        if (edge != shown) {
            paint(edge);
            shown = edge;
        }
    }

    private static void paint(int edge) {
        if (texture == null) {
            Minecraft mc = Minecraft.getInstance();
            try (InputStream in = mc.getResourceManager().open(BAR)) {
                full = NativeImage.read(in);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            texture = new DynamicTexture(full.getWidth(), full.getHeight(), true);
            mc.getTextureManager().register(BAR, texture);
            texture.setFilter(true, false);
        }
        NativeImage out = texture.getPixels();
        for (int y = 0; y < full.getHeight(); y++) {
            for (int x = 0; x < full.getWidth(); x++) {
                int c = full.getPixelRGBA(x, y);
                out.setPixelRGBA(x, y, x < edge ? c : (int) ((c >>> 24) * SPENT) << 24 | c & 0xFFFFFF);
            }
        }
        texture.upload();
    }
}
