package com.wf.wfntm.convert;

import com.hbm.items.weapon.sedna.ItemGunBaseNT;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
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
 * join. Converter: stack -> replacement, null = not its stack; what the replacement cannot hold goes to {@code rest}.
 * Mobs keep NTM guns: NTM's shooting AI knows no others. Dropped, they convert.
 */
public final class NtmConversions {
    static final int SCAN_TICKS = 20;
    private static final List<BiFunction<ItemStack, Consumer<ItemStack>, @Nullable ItemStack>> CONVERTERS = new CopyOnWriteArrayList<>();

    private NtmConversions() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(NtmConversions::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(NtmConversions::onJoin);
    }

    public static void register(Function<ItemStack, @Nullable ItemStack> converter) {
        register((stack, rest) -> converter.apply(stack));
    }

    public static void register(BiFunction<ItemStack, Consumer<ItemStack>, @Nullable ItemStack> converter) {
        CONVERTERS.add(converter);
    }

    @Nullable
    public static ItemStack convert(ItemStack stack) {
        return convert(stack, rest -> {
        });
    }

    @Nullable
    public static ItemStack convert(ItemStack stack, Consumer<ItemStack> rest) {
        if (stack.isEmpty()) {
            return null;
        }
        for (BiFunction<ItemStack, Consumer<ItemStack>, @Nullable ItemStack> c : CONVERTERS) {
            ItemStack out = c.apply(stack, rest);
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
        List<ItemStack> rest = new ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack converted = convert(inv.getItem(i), rest::add);
            if (converted != null) {
                inv.setItem(i, converted);
            }
        }
        rest.forEach(inv::placeItemBackInInventory);
    }

    private static void onJoin(EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide()) {
            return;
        }
        if (e.getEntity() instanceof ItemEntity item) {
            List<ItemStack> rest = new ArrayList<>();
            ItemStack converted = convert(item.getItem(), rest::add);
            if (converted != null) {
                item.setItem(converted);
            }
            if (!rest.isEmpty()) {
                // next tick: this one may be loading with its chunk
                MinecraftServer server = e.getLevel().getServer();
                server.tell(new TickTask(server.getTickCount() + 1, () -> {
                    // /give drops a display copy of what the player already has, a tick from despawning
                    if (item.getAge() < item.lifespan - 1) {
                        rest.forEach(item::spawnAtLocation);
                    }
                }));
            }
        } else if (e.getEntity() instanceof LivingEntity living && !(living instanceof Player)) {
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                if (living.getItemBySlot(slot).getItem() instanceof ItemGunBaseNT) {
                    continue;
                }
                ItemStack converted = convert(living.getItemBySlot(slot));
                if (converted != null) {
                    living.setItemSlot(slot, converted);
                }
            }
        }
    }
}
