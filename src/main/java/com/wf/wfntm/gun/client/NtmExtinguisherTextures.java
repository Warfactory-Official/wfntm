package com.wf.wfntm.gun.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.wf.wfntm.WfNtm;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * The extinguisher's spray sprites, painted at start-up (no asset files): each parcel is a soft billboard, tinted by its look.
 * <ul>
 * <li>foam: a cluster of overlapping bubbles, each shaded round with a bright rim spot, a feathered edge so clumps merge;</li>
 * <li>water: a bright core inside a clear halo, with a streak of speckle trailing it;</li>
 * <li>sand: a scatter of hard grains of different shades.</li>
 * </ul>
 */
public final class NtmExtinguisherTextures {
    public static final ResourceLocation FOAM = rl("foam"), WATER = rl("water"), SAND = rl("sand");
    private static final int N = 64;

    private NtmExtinguisherTextures() {
    }

    private static ResourceLocation rl(String name) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "spray/" + name);
    }

    private static boolean ready;

    /** First use (render thread, texture manager up): paint and register the sprites. */
    public static void ensure() {
        if (ready) {
            return;
        }
        ready = true;
        Minecraft mc = Minecraft.getInstance();
        mc.getTextureManager().register(FOAM, new DynamicTexture(foam()));
        mc.getTextureManager().register(WATER, new DynamicTexture(water()));
        mc.getTextureManager().register(SAND, new DynamicTexture(sand()));
    }

    private static void px(NativeImage img, int x, int y, float r, float g, float b, float a) {
        if (x < 0 || y < 0 || x >= N || y >= N) {
            return;
        }
        int old = img.getPixelRGBA(x, y);
        float oa = (old >>> 24 & 255) / 255F;
        float na = a + oa * (1 - a);
        if (na <= 0) {
            return;
        }
        float or = (old & 255) / 255F, og = (old >> 8 & 255) / 255F, ob = (old >> 16 & 255) / 255F;
        float rr = (r * a + or * oa * (1 - a)) / na, gg = (g * a + og * oa * (1 - a)) / na, bb = (b * a + ob * oa * (1 - a)) / na;
        img.setPixelRGBA(x, y, ((int) (na * 255) << 24) | ((int) (bb * 255) << 16) | ((int) (gg * 255) << 8) | (int) (rr * 255));
    }

    private static NativeImage foam() {
        NativeImage img = new NativeImage(N, N, true);
        Random rnd = new Random(7);
        for (int k = 0; k < 11; k++) {
            double ang = rnd.nextDouble() * Math.PI * 2, dist = rnd.nextDouble() * 15;
            float cx = (float) (N / 2 + Math.cos(ang) * dist), cy = (float) (N / 2 + Math.sin(ang) * dist);
            float rad = 6 + rnd.nextFloat() * 8;
            for (int y = (int) (cy - rad - 1); y <= cy + rad + 1; y++) {
                for (int x = (int) (cx - rad - 1); x <= cx + rad + 1; x++) {
                    float dx = (x - cx) / rad, dy = (y - cy) / rad, d = (float) Math.sqrt(dx * dx + dy * dy);
                    if (d >= 1) {
                        continue;
                    }
                    float edge = 1 - Math.max(0, (d - 0.65F) / 0.35F);       // feathered rim so bubbles merge
                    float shade = 0.80F + 0.20F * (-(dx + dy) * 0.5F + 0.5F); // lit from the upper left
                    float spot = (float) Math.exp(-((dx + 0.35) * (dx + 0.35) + (dy + 0.35) * (dy + 0.35)) * 14);
                    float c = Math.min(1, shade + spot * 0.5F);
                    px(img, x, y, c, c, c, 0.55F * edge);
                }
            }
        }
        return img;
    }

    private static NativeImage water() {
        NativeImage img = new NativeImage(N, N, true);
        Random rnd = new Random(11);
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                float dx = (x - N / 2F) / (N / 2F), dy = (y - N / 2F) / (N / 2F), d = (float) Math.sqrt(dx * dx + dy * dy);
                float halo = Math.max(0, 1 - d) * 0.35F;
                float core = (float) Math.exp(-d * d * 18);
                px(img, x, y, 0.7F + core * 0.3F, 0.85F + core * 0.15F, 1F, Math.min(1, halo + core * 0.7F));
            }
        }
        for (int k = 0; k < 40; k++) {
            int x = N / 2 + (int) (rnd.nextGaussian() * 4), y = N / 2 + (int) (rnd.nextGaussian() * 12);
            px(img, x, y, 0.9F, 0.95F, 1F, 0.45F);
        }
        return img;
    }

    private static NativeImage sand() {
        NativeImage img = new NativeImage(N, N, true);
        Random rnd = new Random(13);
        for (int k = 0; k < 90; k++) {
            double ang = rnd.nextDouble() * Math.PI * 2, dist = Math.sqrt(rnd.nextDouble()) * 26;
            int cx = (int) (N / 2 + Math.cos(ang) * dist), cy = (int) (N / 2 + Math.sin(ang) * dist);
            float tone = 0.62F + rnd.nextFloat() * 0.38F;
            int s = rnd.nextInt(3) + 1;
            for (int y = 0; y < s; y++) {
                for (int x = 0; x < s; x++) {
                    px(img, cx + x, cy + y, tone, tone * 0.9F, tone * 0.66F, 1F);
                }
            }
        }
        return img;
    }
}
