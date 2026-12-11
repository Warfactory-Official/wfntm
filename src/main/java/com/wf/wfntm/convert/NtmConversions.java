package com.wf.wfntm.convert;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * hbm stacks -> wfntm replacements: player inventories every {@link #SCAN_TICKS}, mob equipment and item entities on
 * join. Converter: stack -> replacement, null = not its stack.
 */
public final class NtmConversions {
    static final int SCAN_TICKS = 20;
    private static final List<Function<ItemStack, @Nullable ItemStack>> CONVERTERS = new CopyOnWriteArrayList<>();

    private NtmConversions() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(NtmConversions::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(NtmConversions::onJoin);
    }

    public static void register(Function<ItemStack, @Nullable ItemStack> converter) {
        CONVERTERS.add(converter);
    }

    @Nullable
    public static ItemStack convert(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        for (Function<ItemStack, @Nullable ItemStack> c : CONVERTERS) {
            ItemStack out = c.apply(stack);
            if (out != null) {
                return out;
            }
        }
        return null;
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
}
