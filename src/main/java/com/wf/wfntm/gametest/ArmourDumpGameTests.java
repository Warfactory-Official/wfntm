package com.wf.wfntm.gametest;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.wf.wfntm.WfNtm;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** {@code -Dwfntm.armourDump=<file>}: every hbm armour item's runtime facts -> JSON (input of tools/ntm_armor_pack.py). */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ArmourDumpGameTests {

    private ArmourDumpGameTests() {
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "armour_dump")
    public static void dumpHbmArmour(GameTestHelper helper) {
        String out = System.getProperty("wfntm.armourDump");
        if (out == null) {
            helper.succeed();
            return;
        }
        JsonArray items = new JsonArray();
        for (Item item : BuiltInRegistries.ITEM) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            if (!id.getNamespace().equals("hbm") || !(item instanceof ArmorItem armor)) {
                continue;
            }
            JsonObject o = new JsonObject();
            o.addProperty("id", id.toString());
            o.addProperty("name", item.getDescription().getString());
            o.addProperty("type", armor.getType().getName());
            o.addProperty("durability", item.getDefaultInstance().getMaxDamage());
            o.addProperty("unbreakable", item.getDefaultInstance().has(net.minecraft.core.component.DataComponents.UNBREAKABLE));
            JsonArray layers = new JsonArray();
            for (net.minecraft.world.item.ArmorMaterial.Layer layer : armor.getMaterial().value().layers()) {
                layers.add(layer.texture(armor.getType() == ArmorItem.Type.LEGGINGS).toString());
            }
            o.add("layers", layers);
            JsonArray chain = new JsonArray();
            for (Class<?> c = item.getClass(); c != null && c != Item.class; c = c.getSuperclass()) {
                chain.add(c.getSimpleName());
            }
            o.add("classes", chain);
            JsonObject fields = new JsonObject();
            for (Class<?> c = item.getClass(); c != null && c.getName().startsWith("com.hbm"); c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) {
                        continue;
                    }
                    try {
                        f.setAccessible(true);
                        fields.addProperty(f.getName(), show(f.get(item)));
                    } catch (ReflectiveOperationException | RuntimeException e) {
                        fields.addProperty(f.getName(), "!" + e.getClass().getSimpleName());
                    }
                }
            }
            o.add("fields", fields);
            items.add(o);
        }
        try {
            Files.writeString(Path.of(out), new GsonBuilder().setPrettyPrinting().create().toJson(items));
        } catch (IOException e) {
            helper.fail("dump: " + e);
        }
        helper.succeed();
    }

    private static String show(Object v) {
        if (v instanceof Collection<?> c) {
            StringBuilder b = new StringBuilder("[");
            for (Object x : c) {
                b.append(b.length() > 1 ? ", " : "").append(show(x));
            }
            return b.append(']').toString();
        }
        if (v instanceof MobEffectInstance e) {
            return BuiltInRegistries.MOB_EFFECT.getKey(e.getEffect().value()) + "/" + e.getAmplifier() + "/" + e.getDuration();
        }
        if (v instanceof Supplier<?> s) {
            Object got = s.get();
            if (got instanceof net.minecraft.sounds.SoundEvent ev) {
                return ev.getLocation().toString();
            }
            return String.valueOf(got);
        }
        if (v instanceof Item i) {
            return BuiltInRegistries.ITEM.getKey(i).toString();
        }
        return String.valueOf(v);
    }
}
