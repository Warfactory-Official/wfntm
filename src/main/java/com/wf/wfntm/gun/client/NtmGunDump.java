package com.wf.wfntm.gun.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.hbm.client.anim.GunAnimations;
import com.hbm.client.anim.HbmAnimations;
import com.hbm.client.render.weapon.WeaponPose;
import com.hbm.client.render.weapon.WeaponRenderer;
import com.hbm.client.render.weapon.WeaponRenderers;
import com.hbm.inventory.fluid.FluidType;
import com.hbm.items.weapon.sedna.BulletConfig;
import com.hbm.items.weapon.sedna.GunAnimation;
import com.hbm.items.weapon.sedna.GunConfig;
import com.hbm.items.weapon.sedna.ItemGunBaseNT;
import com.hbm.items.weapon.sedna.Receiver;
import com.hbm.items.weapon.sedna.mags.IMagazine;
import com.hbm.items.weapon.sedna.mags.MagazineBelt;
import com.hbm.items.weapon.sedna.mags.MagazineFluid;
import com.hbm.items.weapon.sedna.mags.MagazineInfinite;
import com.hbm.items.weapon.sedna.mags.MagazineSingleTypeBase;
import com.hbm.util.GameTime;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.wf.wfntm.ammo.NtmAmmo;
import com.wf.wflib.ammo.api.Ammo;
import dev.golem.core.render.anim.BusAnimation;
import dev.golem.core.render.gem.Gem;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;

/**
 * {@code -Dwfntm.gunAnimDump=<file>} (or env {@code WFNTM_GUN_ANIM_DUMP}; {@code wfntm.gunAnimDump.guns} /
 * {@code WFNTM_GUN_ANIM_DUMP_GUNS} = comma list, default every hbm {@link ItemGunBaseNT}): in world, per gun
 * <ul>
 * <li>{@code cues}: every NTM cue sampled through the gun's own {@link WeaponRenderer} tree ({@link Gem#walk}, held
 * state) every {@link #STEP_MS}: drawn part -> gem-space matrix (column-major), per magazine fill (0, 1, capacity);</li>
 * <li>{@code rest}: held tree at rest, {@code textures} its parts' surfaces; {@code aim} / {@code hip}: held tree in view space (eye at origin, -Z forward)
 * after {@link WeaponRenderer#setupFirstPerson} at aim progress 1 / 0;</li>
 * <li>{@code configs}: per gun config, receiver 0 timing / spread / magazine (accepted NTM configs -> wfntm variant
 * and calibre).</li>
 * </ul>
 * A gun that throws => {@code error}, others continue. Input of {@code tools/ntm_gun_pack.py}. Clock: {@link GameTime}
 * suppliers pinned for the walk.
 */
public final class NtmGunDump {
    static final int STEP_MS = 10;
    private static boolean done;

    private NtmGunDump() {
    }

    public static void init() {
        loadDumpFile();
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

    /** {@code <game dir>/wfntm-gun-anim-dump.properties}: the same two properties, for a launcher whose JVM args are fixed. */
    private static void loadDumpFile() {
        Path file = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("wfntm-gun-anim-dump.properties");
        if (!java.nio.file.Files.isRegularFile(file)) {
            return;
        }
        java.util.Properties props = new java.util.Properties();
        try (var in = java.nio.file.Files.newBufferedReader(file)) {
            props.load(in);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        props.forEach((k, v) -> System.getProperties().putIfAbsent(k, v));
    }

    private static List<ResourceLocation> guns() {
        String only = System.getProperty("wfntm.gunAnimDump.guns", System.getenv("WFNTM_GUN_ANIM_DUMP_GUNS"));
        if (only != null && !only.isBlank()) {
            return Arrays.stream(only.split(",")).map(s -> ResourceLocation.fromNamespaceAndPath("hbm", s.trim())).toList();
        }
        return BuiltInRegistries.ITEM.keySet().stream()
                .filter(id -> id.getNamespace().equals("hbm") && BuiltInRegistries.ITEM.get(id) instanceof ItemGunBaseNT)
                .sorted().toList();
    }

    private static void dump(LocalPlayer p, Path out) {
        int slot = p.getInventory().selected;
        ItemStack held = p.getInventory().getItem(slot);
        LongSupplier millis = GameTime.CLIENT_MILLIS;
        LongSupplier now = GameTime.CLIENT_NOW;
        float aim = ItemGunBaseNT.aimingProgress;
        float prevAim = ItemGunBaseNT.prevAimingProgress;
        long[] clock = {0};
        GameTime.CLIENT_MILLIS = () -> 0L;
        GameTime.CLIENT_NOW = () -> clock[0];
        Map<ResourceLocation, ResourceLocation> variants = new HashMap<>();
        NtmAmmo.configs().forEach((variant, config) -> variants.put(config, variant));
        JsonObject root = new JsonObject();
        try {
            for (ResourceLocation id : guns()) {
                ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(id));
                p.getInventory().setItem(slot, stack);
                try {
                    root.add(id.getPath(), gun(stack, clock, variants));
                } catch (RuntimeException ex) {
                    com.mojang.logging.LogUtils.getLogger().warn("wfntm gun dump: {} failed", id, ex);
                    JsonObject err = new JsonObject();
                    err.addProperty("error", ex.toString());
                    root.add(id.getPath(), err);
                } finally {
                    HbmAnimations.clear();
                }
            }
        } finally {
            GameTime.CLIENT_MILLIS = millis;
            GameTime.CLIENT_NOW = now;
            ItemGunBaseNT.aimingProgress = aim;
            ItemGunBaseNT.prevAimingProgress = prevAim;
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

    private static JsonObject gun(ItemStack stack, long[] clock, Map<ResourceLocation, ResourceLocation> variants) {
        ItemGunBaseNT gun = (ItemGunBaseNT) stack.getItem();
        WeaponRenderer renderer = WeaponRenderers.forStack(stack);
        JsonObject o = new JsonObject();
        Receiver r = gun.getConfig(stack, 0).getReceivers(stack)[0];
        SoundEvent fire = r.getFireSound(stack);
        JsonObject sound = new JsonObject();
        if (fire != null) {
            sound.addProperty("event", fire.getLocation().toString());
        }
        sound.addProperty("volume", r.getFireVolume(stack));
        sound.addProperty("pitch", r.getFirePitch(stack));
        o.add("fire", sound);
        JsonArray configs = new JsonArray();
        for (int i = 0; i < gun.getConfigCount(); i++) {
            configs.add(config(stack, gun.getConfig(stack, i), variants));
        }
        o.add("configs", configs);
        if (renderer == null) {
            o.addProperty("error", "no WeaponRenderer");
            return o;
        }
        o.add("rest", walk(renderer, stack, new PoseStack()));
        o.add("textures", textures(renderer, stack));
        o.add("aim", view(renderer, stack, true));
        o.add("hip", view(renderer, stack, false));
        IMagazine<?> mag = gun.getPrimaryMagazine(stack, 0);
        int capacity = mag.getCapacity(stack);
        JsonObject cues = new JsonObject();
        for (GunAnimation cue : GunAnimation.values()) {
            JsonObject states = new JsonObject();
            for (int fill : new int[] {0, 1, capacity}) {
                mag.setAmount(stack, fill);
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
                    frames.add(walk(renderer, stack, new PoseStack()));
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

    private static JsonObject config(ItemStack stack, GunConfig c, Map<ResourceLocation, ResourceLocation> variants) {
        JsonObject o = new JsonObject();
        o.addProperty("draw", c.getDrawDuration(stack));
        o.addProperty("inspect", c.getInspectDuration(stack));
        o.addProperty("sequential", c.getReloadAnimSequential(stack));
        if (c.getScopeTexture(stack) != null) {
            o.addProperty("scope", c.getScopeTexture(stack).toString());
        }
        Receiver r = c.getReceivers(stack)[0];
        o.addProperty("receivers", c.getReceivers(stack).length);
        o.addProperty("damage", r.getBaseDamage(stack));
        o.addProperty("delay", r.getDelayAfterFire(stack));
        o.addProperty("auto", r.getRefireOnHold(stack));
        o.addProperty("roundsPerCycle", r.getRoundsPerCycle(stack));
        o.addProperty("split", r.getSplitProjectiles(stack));
        o.addProperty("spread", r.getInnateSpread(stack));
        o.addProperty("spreadHip", r.getHipfireSpread(stack));
        o.addProperty("reload", r.getReloadBeginDuration(stack));
        o.addProperty("reloadCycle", r.getReloadCycleDuration(stack));
        o.addProperty("reloadEnd", r.getReloadEndDuration(stack));
        o.addProperty("jam", r.getJamDuration(stack));
        Vec3 off = r.getProjectileOffset(stack);
        JsonArray offset = new JsonArray();
        offset.add(off.x);
        offset.add(off.y);
        offset.add(off.z);
        o.add("offset", offset);
        IMagazine<?> mag = r.getMagazine(stack);
        JsonObject m = new JsonObject();
        m.addProperty("class", mag.getClass().getSimpleName());
        m.addProperty("capacity", mag.getCapacity(stack));
        List<BulletConfig> bullets = mag instanceof MagazineSingleTypeBase s ? s.acceptedBullets
                : mag instanceof MagazineBelt b ? b.acceptedBullets
                : mag instanceof MagazineInfinite inf ? List.of(inf.type) : List.of();
        JsonArray accepts = new JsonArray();
        for (BulletConfig b : bullets) {
            JsonObject a = new JsonObject();
            a.addProperty("config", b.id == null ? "?" : b.id.toString());
            Item item = b.ammoItem();
            if (item != null) {
                a.addProperty("item", BuiltInRegistries.ITEM.getKey(item).toString());
            }
            ResourceLocation v = b.id == null ? null : variants.get(ResourceLocation.parse(b.id.toString()));
            if (v != null) {
                a.addProperty("variant", v.toString());
                a.addProperty("calibre", Ammo.variant(v).calibre().toString());
            }
            accepts.add(a);
        }
        m.add("accepts", accepts);
        if (mag instanceof MagazineFluid f) {
            JsonArray fluids = new JsonArray();
            for (FluidType t : f.acceptedTypes) {
                fluids.add(t.getName());
            }
            m.add("fluids", fluids);
        }
        o.add("mag", m);
        return o;
    }

    /** Held tree in view space: {@code setupTransformsAndSubmit}'s half turn + {@code setupFirstPerson}, no sway. */
    private static JsonObject view(WeaponRenderer renderer, ItemStack stack, boolean aimed) {
        boolean wasAiming = ItemGunBaseNT.getIsAiming(stack);
        ItemGunBaseNT.setIsAiming(stack, aimed);
        ItemGunBaseNT.aimingProgress = ItemGunBaseNT.prevAimingProgress = aimed ? 1F : 0F;
        try {
            PoseStack pose = new PoseStack();
            pose.mulPose(Axis.YP.rotationDegrees(180));
            renderer.setupFirstPerson(stack, pose);
            return walk(renderer, stack, pose);
        } finally {
            ItemGunBaseNT.setIsAiming(stack, wasAiming);
        }
    }

    /** Held tree at rest: part -> its surface's texture. */
    private static JsonObject textures(WeaponRenderer renderer, ItemStack stack) {
        WeaponPose state = new WeaponPose();
        state.stack = stack;
        state.animated = true;
        state.hand = InteractionHand.MAIN_HAND;
        JsonObject out = new JsonObject();
        Gem.walk(renderer.gem(), state, new PoseStack(), (part, geometry, pose) -> {
            var surface = part.surfaceOf(state);
            if (surface != null && !out.has(geometry.name())) {
                out.addProperty(geometry.name(), surface.texture());
            }
        });
        return out;
    }

    /** Held tree as drawn: part -> matrix; parts drawn twice keep the first. */
    private static JsonObject walk(WeaponRenderer renderer, ItemStack stack, PoseStack base) {
        WeaponPose state = new WeaponPose();
        state.stack = stack;
        state.animated = true;
        state.hand = InteractionHand.MAIN_HAND;
        JsonObject parts = new JsonObject();
        float[] m = new float[16];
        Gem.walk(renderer.gem(), state, base, (part, geometry, pose) -> {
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
