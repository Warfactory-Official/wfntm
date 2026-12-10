package com.wf.wfntm.armor;

import com.hbm.items.ModDataComponents;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.armor.api.exo.ExoProfiles;
import com.wf.wflib.armor.api.exo.ExoSpec;
import com.wf.wflib.armor.api.exo.ExoStacks;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * hbm armour with a {@code wfntm} pack piece (pack {@code wfntm_armor}, tools/ntm_armor_pack.py) is replaced by it:
 * player inventories (every {@link #SCAN_TICKS}), mob equipment and item entities on join; hidden from creative tabs.
 * Components carried over; NTM suit charge -> exo cell charge.
 */
public final class NtmArmour {
    static final int SCAN_TICKS = 20;
    @Nullable
    private static Map<Item, Item> replacements;

    private NtmArmour() {
    }

    public static void init(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(NtmArmour::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(NtmArmour::onJoin);
        modBus.addListener(NtmArmour::onTabs);
    }

    /** hbm item -> its wfntm pack piece, same path. */
    public static Map<Item, Item> replacements() {
        Map<Item, Item> r = replacements;
        if (r == null) {
            r = new HashMap<>();
            for (Item item : BuiltInRegistries.ITEM) {
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
                if (id.getNamespace().equals("hbm")) {
                    Item ours = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, id.getPath()));
                    if (ours != Items.AIR) {
                        r.put(item, ours);
                    }
                }
            }
            replacements = r;
        }
        return r;
    }

    /** Replacement of {@code stack}, or null when it has none. */
    @Nullable
    public static ItemStack convert(ItemStack stack) {
        Item ours = stack.isEmpty() ? null : replacements().get(stack.getItem());
        if (ours == null) {
            return null;
        }
        ItemStack out = stack.transmuteCopy(ours, stack.getCount());
        Long charge = ModDataComponents.ARMOR_CHARGE.remove(out).orElse(null);
        ExoSpec spec = ExoProfiles.of(out);
        if (charge != null && spec != null && spec.cell() != null) {
            ExoStacks.setCharge(out, spec.cell(), charge);
        }
        return out;
    }

    private static void onPlayerTick(PlayerTickEvent.Post e) {
        Player p = e.getEntity();
        if (p.level().isClientSide() || p.tickCount % SCAN_TICKS != 0) {
            return;
        }
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack converted = convert(inv.getItem(i));
            if (converted != null) {
                inv.setItem(i, converted);
            }
        }
    }

    private static void onJoin(EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide()) {
            return;
        }
        if (e.getEntity() instanceof ItemEntity item) {
            ItemStack converted = convert(item.getItem());
            if (converted != null) {
                item.setItem(converted);
            }
        } else if (e.getEntity() instanceof LivingEntity living && !(living instanceof Player)) {
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                ItemStack converted = convert(living.getItemBySlot(slot));
                if (converted != null) {
                    living.setItemSlot(slot, converted);
                }
            }
        }
    }

    private static void onTabs(BuildCreativeModeTabContentsEvent e) {
        for (Item hbm : replacements().keySet()) {
            ItemStack stack = new ItemStack(hbm);
            if (e.getParentEntries().contains(stack) || e.getSearchEntries().contains(stack)) {
                e.remove(stack, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
            }
        }
    }
}
