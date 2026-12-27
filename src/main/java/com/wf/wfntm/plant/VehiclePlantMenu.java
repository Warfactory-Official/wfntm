package com.wf.wfntm.plant;

import com.hbm.inventory.container.Containers;
import com.hbm.items.machine.ItemBlueprints;
import com.hbm.items.machine.ItemMachineUpgrade;
import com.hbm.lib.Library;
import com.hbm.util.InventoryUtil;
import dev.golem.core.world.Compat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Slot places are painted by tools/vehicle_plant_gui.py. */
public final class VehiclePlantMenu extends AbstractContainerMenu {

    public final VehiclePlantTile plant;

    public VehiclePlantMenu(int id, Inventory inventory, BlockPos pos) {
        this(id, inventory, (VehiclePlantTile) inventory.player.level().getBlockEntity(pos));
    }

    VehiclePlantMenu(int id, Inventory inventory, VehiclePlantTile plant) {
        super(VehiclePlant.MENU.get(), id);
        this.plant = plant;
        add(VehiclePlantTile.SLOT_BATTERY, 232, 81);
        add(VehiclePlantTile.SLOT_BLUEPRINT, 35, 126);
        add(VehiclePlantTile.SLOT_UPGRADES, 232, 108);
        add(VehiclePlantTile.SLOT_UPGRADES + 1, 232, 126);
        for (int i = 0; i < 12; i++) {
            add(VehiclePlantTile.SLOT_INPUTS + i, 8 + i % 3 * 18, 18 + i / 3 * 18);
        }
        Compat.addPlayerInventory(this::addSlot, inventory, 48, 174);
    }

    private void add(int index, int x, int y) {
        addSlot(new Slot(plant, index, x, y) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return plant.canPlaceItem(index, stack);
            }
        });
    }

    @Override
    public boolean stillValid(Player player) {
        return Containers.stillValidMultiblock(ContainerLevelAccess.create(plant.getLevel(), plant.getBlockPos()), player,
                plant.kind().block().get());
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem(), before = stack.copy();
        boolean moved;
        if (index < VehiclePlantTile.SLOTS) {
            moved = moveItemStackTo(stack, VehiclePlantTile.SLOTS, slots.size(), true);
        } else if (Library.isBattery(stack)) {
            moved = moveItemStackTo(stack, 0, 1, false);
        } else if (stack.getItem() instanceof ItemBlueprints) {
            moved = moveItemStackTo(stack, 1, 2, false);
        } else if (stack.getItem() instanceof ItemMachineUpgrade) {
            moved = moveItemStackTo(stack, 2, 4, false);
        } else {
            moved = InventoryUtil.mergeItemStack(slots, stack, VehiclePlantTile.SLOT_INPUTS, VehiclePlantTile.SLOTS, false);
        }
        if (!moved) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return before;
    }
}
