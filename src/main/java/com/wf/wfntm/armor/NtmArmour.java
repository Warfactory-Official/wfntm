package com.wf.wfntm.armor;

import com.hbm.items.ModDataComponents;
import com.hbm.items.armor.ArmorFSB;
import com.mojang.serialization.Codec;
import com.wf.mineassault.pack.PackArmorItem;
import com.wf.mineassault.pack.api.feature.ArmorFeature;
import com.wf.mineassault.pack.api.feature.FeatureConfig;
import com.wf.mineassault.pack.api.feature.Features;
import com.wf.mineassault.pack.api.feature.PackFeature;
import com.wf.mineassault.pack.def.ArmorBonus;
import com.wf.wflib.armor.api.exo.ArmorBattery;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.armor.api.exo.ExoProfiles;
import com.wf.wflib.armor.api.exo.ExoSpec;
import com.wf.wflib.armor.api.exo.ExoStacks;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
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
 * Components carried over; NTM suit charge -> exo cell charge. Set feature {@link #NTM_SET} = hbm chestplate whose
 * {@link ArmorFSB} config a complete pack set stands in for ({@link ArmorFSB#SET_VIEW}: VATS, thermal, sounds, ...).
 */
public final class NtmArmour {
    static final int SCAN_TICKS = 20;
    public static final ResourceLocation NTM_SET = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_set");
    /** Set feature: {@code wf_ui} layout id of the suit HUD ({@code armor.client.NtmSuitHud}). */
    public static final ResourceLocation HUD = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "hud");
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET};
    @Nullable
    private static Map<Item, Item> replacements;

    private NtmArmour() {
    }

    public static void init(IEventBus modBus) {
        Features.REGISTRY.register(NTM_SET, new ArmorFeature<ResourceLocation>() {
            @Override
            public Codec<ResourceLocation> codec() {
                return ResourceLocation.CODEC;
            }

            @Override
            public Set<Target> targets() {
                return Set.of(PackFeature.Target.ARMOR);
            }
        });
        Features.REGISTRY.register(HUD, new ArmorFeature<ResourceLocation>() {
            @Override
            public Codec<ResourceLocation> codec() {
                return ResourceLocation.CODEC;
            }

            @Override
            public Set<Target> targets() {
                return Set.of(PackFeature.Target.ARMOR);
            }
        });
        ArmorFSB.SET_VIEW.register(NtmArmour::view);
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

    /** hbm chestplate of the complete pack set {@code entity} wears; {@code requireEnabled}: every member powered. */
    @Nullable
    static ArmorFSB view(LivingEntity entity, boolean requireEnabled) {
        ArmorBonus.Set declared = worn(entity, requireEnabled);
        FeatureConfig c = declared == null ? null : declared.features().get(NTM_SET);
        return c != null && BuiltInRegistries.ITEM.get((ResourceLocation) c.config()) instanceof ArmorFSB fsb ? fsb : null;
    }

    /** Complete, powered pack set worn: its declaring block. */
    @Nullable
    public static ArmorBonus.Set wornSet(LivingEntity entity) {
        return worn(entity, true);
    }

    /** Complete pack set worn; {@code requireEnabled}: every member powered. */
    @Nullable
    public static ArmorBonus.Set wornSet(LivingEntity entity, boolean requireEnabled) {
        return worn(entity, requireEnabled);
    }

    /** Complete pack set in the armour slots (its declaring block); {@code requireEnabled}: every member powered. */
    @Nullable
    static ArmorBonus.Set worn(LivingEntity entity, boolean requireEnabled) {
        if (!(entity.getItemBySlot(EquipmentSlot.CHEST).getItem() instanceof PackArmorItem)) {
            return null;
        }
        Map<ResourceLocation, Integer> count = new HashMap<>();
        ArmorBonus.Set declared = null;
        for (EquipmentSlot slot : ARMOR) {
            ItemStack s = entity.getItemBySlot(slot);
            if (!(s.getItem() instanceof PackArmorItem piece) || piece.def().set() == null
                    || requireEnabled && !powered(s)) {
                continue;
            }
            ArmorBonus.Set set = piece.def().set();
            count.merge(set.id(), 1, Integer::sum);
            if (set.declares()) {
                declared = set;
            }
        }
        return declared == null || count.get(declared.id()) < declared.pieces() ? null : declared;
    }

    private static boolean powered(ItemStack s) {
        ExoSpec exo = ExoProfiles.of(s);
        if (exo == null || !exo.draws()) {
            return true;
        }
        if (exo.cell() != null) {
            return ExoStacks.charge(s, exo.cell()) > 0;
        }
        ItemStack battery = ExoStacks.battery(s);
        return !battery.isEmpty() && ArmorBattery.stored(battery) > 0;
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
