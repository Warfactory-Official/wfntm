package com.wf.wfntm.gun.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.hbm.client.anim.GunAnimations;
import com.hbm.client.anim.HbmAnimations;
import com.hbm.client.render.weapon.WeaponPose;
import com.hbm.client.render.weapon.WeaponRenderer;
import com.hbm.client.render.weapon.WeaponRenderers;
import com.hbm.items.weapon.sedna.GunAnimation;
import com.hbm.items.weapon.sedna.ItemGunBaseNT;
import com.hbm.items.weapon.sedna.Receiver;
import com.hbm.util.GameTime;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.golem.core.render.anim.BusAnimation;
import dev.golem.core.render.gem.Gem;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.LongSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;

/**
 * {@code -Dwfntm.gunAnimDump=<file>} (or env {@code WFNTM_GUN_ANIM_DUMP}): in world, every NTM cue of {@link #GUNS} sampled through the gun's own
 * {@link WeaponRenderer} tree ({@link Gem#walk}, held state) every {@link #STEP_MS}: drawn part -> gem-space matrix
 * (column-major), per magazine fill (0, 1, capacity). Input of {@code tools/ntm_gun_pack.py}. Clock: {@link GameTime}
 * suppliers pinned for the walk.
 */
public final class NtmGunDump {
    static final List<String> GUNS = List.of("gun_greasegun", "gun_uzi", "gun_stg77", "gun_g3", "gun_carbine");
    static final int STEP_MS = 10;
    private static boolean done;

    private NtmGunDump() {
    }

    public static void init() {
        String out = System.getProperty("wfntm.gunAnimDump", System.getenv("WFNTM_GUN_ANIM_DUMP"));
        if (out != null) {
            NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
                LocalPlayer p = Minecraft.getInstance().player;
                if (!done && p != null && p.tickCount > 40) {
                    done = true;
                    dump(p, Path.of(out));
                }
            });
        }
    }

    private static void dump(LocalPlayer p, Path out) {
        int slot = p.getInventory().selected;
        ItemStack held = p.getInventory().getItem(slot);
        LongSupplier millis = GameTime.CLIENT_MILLIS;
        LongSupplier now = GameTime.CLIENT_NOW;
        long[] clock = {0};
        GameTime.CLIENT_MILLIS = () -> 0L;
        GameTime.CLIENT_NOW = () -> clock[0];
        JsonObject root = new JsonObject();
        try {
            for (String id : GUNS) {
                ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("hbm", id)));
                p.getInventory().setItem(slot, stack);
                root.add(id, gun(stack, clock));
            }
        } finally {
            GameTime.CLIENT_MILLIS = millis;
            GameTime.CLIENT_NOW = now;
            HbmAnimations.clear();
            p.getInventory().setItem(slot, held);
        }
        try {
            Files.writeString(out, new GsonBuilder().create().toJson(root));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        com.mojang.logging.LogUtils.getLogger().info("wfntm gun animation dump -> {}", out);
    }

    private static JsonObject gun(ItemStack stack, long[] clock) {
        ItemGunBaseNT gun = (ItemGunBaseNT) stack.getItem();
        WeaponRenderer renderer = WeaponRenderers.forStack(stack);
        JsonObject o = new JsonObject();
        Receiver r = gun.getConfig(stack, 0).getReceivers(stack)[0];
        SoundEvent fire = r.getFireSound(stack);
        JsonObject sound = new JsonObject();
        sound.addProperty("event", fire.getLocation().toString());
        sound.addProperty("volume", r.getFireVolume(stack));
        sound.addProperty("pitch", r.getFirePitch(stack));
        o.add("fire", sound);
        o.add("rest", walk(renderer, stack));
        int capacity = gun.getPrimaryMagazine(stack, 0).getCapacity(stack);
        JsonObject cues = new JsonObject();
        for (GunAnimation cue : GunAnimation.values()) {
            JsonObject states = new JsonObject();
            for (int fill : new int[] {0, 1, capacity}) {
                gun.getPrimaryMagazine(stack, 0).setAmount(stack, fill);
                BusAnimation anim = GunAnimations.get(stack, cue, 0);
                if (anim == null) {
                    continue;
                }
                HbmAnimations.start(stack.getItem(), anim, InteractionHand.MAIN_HAND, 0);
                JsonObject s = new JsonObject();
                s.addProperty("duration", anim.getDuration());
                JsonArray frames = new JsonArray();
                for (int t = 0; t <= anim.getDuration(); t += STEP_MS) {
                    clock[0] = t;
                    frames.add(walk(renderer, stack));
                }
                s.add("frames", frames);
                states.add(Integer.toString(fill), s);
            }
            if (!states.isEmpty()) {
                cues.add(cue.name(), states);
            }
            HbmAnimations.clear();
        }
        o.add("cues", cues);
        return o;
    }

    /** Held tree as drawn: part -> matrix; parts drawn twice keep the first. */
    private static JsonObject walk(WeaponRenderer renderer, ItemStack stack) {
        WeaponPose state = new WeaponPose();
        state.stack = stack;
        state.animated = true;
        state.hand = InteractionHand.MAIN_HAND;
        JsonObject parts = new JsonObject();
        float[] m = new float[16];
        Gem.walk(renderer.gem(), state, new PoseStack(), (part, geometry, pose) -> {
            if (!parts.has(geometry.name())) {
                new Matrix4f(pose.last().pose()).get(m);
                JsonArray a = new JsonArray();
                for (float v : m) {
                    a.add(v);
                }
                parts.add(geometry.name(), a);
            }
        });
        return parts;
    }
}
