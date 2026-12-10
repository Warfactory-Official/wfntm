package com.wf.wfntm.armor;

import com.hbm.handler.ArmorModHandler;
import com.wf.mineassault.pack.PackArmorItem;
import com.wf.wflib.armor.api.module.ModuleSlot;
import com.wf.wflib.armor.api.module.ModuleSlots;
import com.wf.wfntm.WfNtm;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * NTM armour modules in pack pieces' WFLib module slots: slot kind {@code wfntm:<NTM slot>} ({@link #NAMES}, NTM
 * index order). NTM's storage for those pieces ({@link ArmorModHandler#STORAGE}) => armour table, mod ticks, damage
 * hooks and attributes run on the same slots as the garment popup.
 */
public final class NtmModules {
    /** {@code ArmorModHandler} slot index order. */
    static final String[] NAMES = {"helmet_only", "plate_only", "legs_only", "boots_only", "servos", "cladding",
            "kevlar", "extra", "battery"};

    private NtmModules() {
    }

    public static void init() {
        ArmorModHandler.STORAGE.register(new ArmorModHandler.ModStorage() {
            @Override
            public boolean handles(ItemStack armor) {
                return armor.getItem() instanceof PackArmorItem && index(armor, 0) != -2;
            }

            @Override
            public List<ItemStack> read(ItemStack armor) {
                List<ItemStack> out = new ArrayList<>(NAMES.length);
                for (int i = 0; i < NAMES.length; i++) {
                    int flat = index(armor, i);
                    out.add(flat >= 0 ? ModuleSlots.get(armor, flat) : ItemStack.EMPTY);
                }
                return out;
            }

            @Override
            public void write(ItemStack armor, List<ItemStack> values) {
                for (int i = 0; i < NAMES.length; i++) {
                    int flat = index(armor, i);
                    if (flat >= 0 && !ItemStack.matches(ModuleSlots.get(armor, flat), values.get(i))) {
                        ModuleSlots.set(armor, flat, values.get(i));
                    }
                }
            }
        });
        ModuleSlots.FITS.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_mods"), 0,
                (host, kind, module) -> {
                    int slot = slot(kind);
                    return slot >= 0 && ArmorModHandler.getModuleSlot(module) == slot
                            && ArmorModHandler.isApplicable(host, module);
                });
    }

    static ResourceLocation kind(int ntmSlot) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, NAMES[ntmSlot]);
    }

    private static int slot(ResourceLocation kind) {
        if (!kind.getNamespace().equals(WfNtm.MOD_ID)) {
            return -1;
        }
        for (int i = 0; i < NAMES.length; i++) {
            if (NAMES[i].equals(kind.getPath())) {
                return i;
            }
        }
        return -1;
    }

    /** Flat WFLib slot index of NTM slot {@code ntmSlot}; -1 absent; -2 the piece has no NTM slot at all. */
    private static int index(ItemStack armor, int ntmSlot) {
        int flat = 0;
        boolean any = false;
        int found = -1;
        for (ModuleSlot s : ModuleSlots.of(armor)) {
            int ntm = slot(s.kind());
            any |= ntm >= 0;
            if (ntm == ntmSlot && found < 0) {
                found = flat;
            }
            flat += s.count();
        }
        return any ? found : -2;
    }
}
