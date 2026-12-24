package com.wf.wfntm.turret;

import com.hbm.api.energymk2.IBatteryItem;
import com.hbm.items.ModMachineItems;
import com.hbm.items.machine.ItemTurretBiometry;
import com.hbm.tileentity.turret.TileEntityTurretBaseNT;
import com.wf.combinedassault.energy.VehicleBattery;
import com.wf.combinedassault.vehicleai.VehicleAI;
import com.wf.combinedassault.vehicleai.TargetClasses;
import com.wf.wfntm.WfNtm;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * NTM {@code ContainerTurretBase} layout (176 x 222): chip, 3 x 3 = hold 0-8 (Maxwell: upgrades), battery bay at the
 * NTM battery slot, player inventory at (8, 140). {@link #FILTER}: NTM mob filter screen, no slots.
 * Settings: server {@link #snapshot} -> client {@link #state} on change; client {@link #send} -> {@link #edit}.
 */
public final class NtmTurretMenu extends AbstractContainerMenu {

    public static final int CHIP_X = 98;
    public static final int CHIP_Y = 27;
    public static final int GRID_X = 80;
    public static final int GRID_Y = 63;
    public static final int BATTERY_X = 152;
    public static final int BATTERY_Y = 99;

    public static final int MAX_NAME = 25;

    /** Edit ops; {@code Value} = mode ordinal / whitelist index / blacklist 0-1, {@code Text} = class id / name / mob id. */
    public enum Op {
        MODE, CLASS, WHITELIST_ADD, WHITELIST_REMOVE, FILTER_ADD, FILTER_REMOVE, BLACKLIST
    }

    static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, WfNtm.MOD_ID);
    public static final DeferredHolder<MenuType<?>, MenuType<NtmTurretMenu>> TYPE = MENUS.register("turret",
            () -> IMenuTypeExtension.create((id, inventory, data) -> new NtmTurretMenu(id, inventory,
                    turret(inventory, data.readVarInt()), false)));
    public static final DeferredHolder<MenuType<?>, MenuType<NtmTurretMenu>> FILTER = MENUS.register("turret_mob_filter",
            () -> IMenuTypeExtension.create((id, inventory, data) -> new NtmTurretMenu(id, inventory,
                    turret(inventory, data.readVarInt()), true)));

    private static NtmTurret turret(Inventory inventory, int entity) {
        if (!(inventory.player.level().getEntity(entity) instanceof NtmTurret turret)) {
            throw new IllegalStateException("NTM turret menu: entity " + entity + " is not a turret");
        }
        return turret;
    }

    private final NtmTurret turret;
    private final Player player;
    private final int own;
    /** Server: last snapshot sent. */
    @Nullable
    private CompoundTag sent;
    /** Client: last snapshot received. */
    private CompoundTag state = new CompoundTag();

    NtmTurretMenu(int containerId, Inventory inventory, NtmTurret turret, boolean filter) {
        super((filter ? FILTER : TYPE).get(), containerId);
        this.turret = turret;
        this.player = inventory.player;
        if (filter) {
            own = 0;
            return;
        }
        addSlot(chip());
        boolean upgrades = turret.upgrades().getContainerSize() > 0;
        int grid = Math.min(9, upgrades ? turret.upgrades().getContainerSize() : turret.getContainerSize());
        for (int i = 0; i < grid; i++) {
            int x = GRID_X + i % 3 * 18;
            int y = GRID_Y + i / 3 * 18;
            addSlot(upgrades ? upgrade(i, x, y) : new Slot(turret, i, x, y));
        }
        if (turret.hasBatterySlot()) {
            addSlot(battery());
        }
        own = slots.size();
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, 140 + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inventory, col, 8 + col * 18, 198));
        }
    }

    public NtmTurret turret() {
        return turret;
    }

    /** Client: last snapshot; empty before the first. */
    public CompoundTag state() {
        return state;
    }

    /** Client. */
    public void send(Op op, int value, String text) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Op", op.name());
        tag.putInt("Value", value);
        tag.putString("Text", text);
        PacketDistributor.sendToServer(new NtmTurretPackets.Edit(containerId, tag));
    }

    void receive(CompoundTag state) {
        this.state = state;
    }

    /**
     * {@code Energy}, {@code Capacity}, {@code Kills}; spray pod: {@code Tank} = fluid id, {@code Amount},
     * {@code TankCapacity}; station: {@link VehicleAI#save} keys + {@code Modes},
     * {@code Whitelist} (chip), {@code Filter}, {@code Blacklist}.
     */
    private CompoundTag snapshot() {
        CompoundTag out = new CompoundTag();
        out.putFloat("Energy", turret.getEnergy());
        out.putFloat("Capacity", turret.energyInfo.capacityUnits());
        out.putInt("Kills", turret.kills());
        if (turret.fluids() != null && turret.fluids().getTanks() > 1) {
            FluidStack fluid = turret.fluids().getFluidInTank(1);
            out.putString("Tank", BuiltInRegistries.FLUID.getKey(fluid.getFluid()).toString());
            out.putInt("Amount", fluid.getAmount());
            out.putInt("TankCapacity", turret.fluids().getTankCapacity(1));
        }
        VehicleAI fc = turret.station();
        if (fc != null) {
            CompoundTag s = fc.save();
            ListTag modes = new ListTag();
            fc.modes().forEach(m -> modes.add(StringTag.valueOf(m.name())));
            s.put("Modes", modes);
            ListTag names = new ListTag();
            turret.chipNames().forEach(n -> names.add(StringTag.valueOf(n)));
            s.put("Whitelist", names);
            s.put("Filter", turret.filterTag());
            s.putBoolean("Blacklist", turret.blacklist());
            out.put("Station", s);
        }
        return out;
    }

    void edit(ServerPlayer sender, CompoundTag edit) {
        VehicleAI fc = turret.station();
        if (fc == null || !stillValid(sender) || !turret.mayCommand(sender)) {
            return;
        }
        int v = edit.getInt("Value");
        String text = edit.getString("Text").strip();
        switch (Op.valueOf(edit.getString("Op"))) {
            case MODE -> {
                if (v >= 0 && v < VehicleAI.Mode.values().length && fc.modes().contains(VehicleAI.Mode.values()[v])) {
                    fc.setMode(VehicleAI.Mode.values()[v]);
                }
            }
            case CLASS -> {
                ResourceLocation id = ResourceLocation.tryParse(text);
                if (id != null && TargetClasses.CLASSES.ids().contains(id)) {
                    fc.toggle(id);
                }
            }
            case WHITELIST_ADD -> {
                ItemStack chip = turret.chip().getItem(0);
                if (!chip.isEmpty() && !text.isEmpty() && !turret.chipNames().contains(text)
                        && text.length() <= MAX_NAME) {
                    ItemTurretBiometry.addName(chip, text);
                }
            }
            case WHITELIST_REMOVE -> {
                ItemStack chip = turret.chip().getItem(0);
                List<String> names = new ArrayList<>(turret.chipNames());
                if (!chip.isEmpty() && v >= 0 && v < names.size()) {
                    names.remove(v);
                    ItemTurretBiometry.clearNames(chip);
                    names.forEach(n -> ItemTurretBiometry.addName(chip, n));
                }
            }
            case FILTER_ADD -> {
                ResourceLocation id = ResourceLocation.tryParse(text);
                if (id != null && filterable(id) && !turret.filter().contains(id)) {
                    turret.filter().add(id);
                }
            }
            case FILTER_REMOVE -> {
                ResourceLocation id = ResourceLocation.tryParse(text);
                if (id != null) {
                    turret.filter().remove(id);
                }
            }
            case BLACKLIST -> turret.setBlacklist(v != 0);
        }
    }

    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (player instanceof ServerPlayer sp) {
            CompoundTag now = snapshot();
            if (!now.equals(sent)) {
                sent = now;
                PacketDistributor.sendToPlayer(sp, new NtmTurretPackets.State(containerId, now));
            }
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return turret.isAlive() && turret.stillValid(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        boolean moved = index < own ? moveItemStackTo(stack, own, slots.size(), true)
                : stack.is(ModMachineItems.turret_chip.get()) ? moveItemStackTo(stack, 0, 1, false)
                : turret.hasBatterySlot() && battery(stack) && moveItemStackTo(stack, own - 1, own, false)
                || moveItemStackTo(stack, 1, turret.hasBatterySlot() ? own - 1 : own, false);
        if (!moved) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return original;
    }

    /** NTM {@code isFilterableMob}: the mob filter screen lists these. */
    public static boolean filterable(ResourceLocation id) {
        return BuiltInRegistries.ENTITY_TYPE.containsKey(id)
                && TileEntityTurretBaseNT.isFilterableMob(id.toString(), BuiltInRegistries.ENTITY_TYPE.get(id));
    }

    private Slot chip() {
        return new Slot(turret.chip(), 0, CHIP_X, CHIP_Y) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return stack.is(ModMachineItems.turret_chip.get());
            }

            @Override
            public int getMaxStackSize() {
                return 1;
            }
        };
    }

    private static boolean battery(ItemStack stack) {
        return stack.getItem() instanceof IBatteryItem || VehicleBattery.isBattery(stack);
    }

    /** CA battery bay: FE / GT (CA drains) or NTM (turret drains). */
    private Slot battery() {
        return new Slot(new Adapter(1) {
            @Override
            public ItemStack getItem(int slot) {
                return turret.batteryItem();
            }

            @Override
            public void setItem(int slot, ItemStack stack) {
                turret.setBatteryItem(stack);
            }
        }, 0, BATTERY_X, BATTERY_Y) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return battery(stack);
            }

            @Override
            public int getMaxStackSize() {
                return 1;
            }
        };
    }

    private Slot upgrade(int index, int x, int y) {
        return new Slot(turret.upgrades(), index, x, y) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return NtmTurrets.upgrade(stack);
            }

            @Override
            public int getMaxStackSize() {
                return 1;
            }
        };
    }

    /** Container over one turret field. */
    private abstract class Adapter implements Container {
        private final int size;

        Adapter(int size) {
            this.size = size;
        }

        @Override
        public int getContainerSize() {
            return size;
        }

        @Override
        public boolean isEmpty() {
            for (int i = 0; i < size; i++) {
                if (!getItem(i).isEmpty()) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            ItemStack stack = getItem(slot);
            if (stack.isEmpty() || amount <= 0) {
                return ItemStack.EMPTY;
            }
            ItemStack taken = stack.split(amount);
            setItem(slot, stack.isEmpty() ? ItemStack.EMPTY : stack);
            return taken;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            ItemStack stack = getItem(slot);
            setItem(slot, ItemStack.EMPTY);
            return stack;
        }

        @Override
        public void setChanged() {
        }

        @Override
        public boolean stillValid(Player player) {
            return turret.isAlive();
        }

        @Override
        public void clearContent() {
            for (int i = 0; i < size; i++) {
                setItem(i, ItemStack.EMPTY);
            }
        }
    }

    /** Server: {@link #edit} without the packet (tests). */
    public void editAs(ServerPlayer sender, Op op, int value, String text) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Op", op.name());
        tag.putInt("Value", value);
        tag.putString("Text", text);
        edit(sender, tag);
    }
}
