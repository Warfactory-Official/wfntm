package com.wf.wfntm.gun;

import com.hbm.api.energymk2.IBatteryItem;
import com.hbm.api.fluidmk2.IFillableItem;
import com.hbm.inventory.fluid.FluidType;
import com.hbm.inventory.fluid.Fluids;
import com.hbm.items.ModAmmoItems;
import com.hbm.items.machine.ItemFluidTank;
import com.wf.mineassault.gun.Cells;
import com.wf.wfntm.WfNtm;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.fluids.FluidStack;
import org.jetbrains.annotations.Nullable;

/**
 * NTM batteries ({@link IBatteryItem}) as MA energy cells: 1 HE = 1 unit. NTM fluid containers ({@link IFillableItem}
 * that provide their fluid) as MA fluid cells.
 */
public final class NtmCells {
    private NtmCells() {
    }

    public static void init() {
        Cells.ENERGY.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_battery"),
                new Cells.EnergySource() {
                    @Override
                    public long stored(ItemStack s) {
                        return s.getItem() instanceof IBatteryItem b ? b.getCharge(s) : -1;
                    }

                    @Override
                    public long capacity(ItemStack s) {
                        return ((IBatteryItem) s.getItem()).getMaxCharge(s);
                    }

                    @Override
                    public ItemStack drained(ItemStack s, long units) {
                        ItemStack out = s.copy();
                        ((IBatteryItem) out.getItem()).dischargeBattery(out, units);
                        return out;
                    }
                });
        // NTM belt guns (gluon, tau: tau uranium; laser missile launcher: redstone): a stack of rounds is the cell,
        // one item a unit (inventory feed: no reload).
        Cells.ENERGY.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "tau_rounds"),
                new Cells.EnergySource() {
                    @Override
                    public long stored(ItemStack s) {
                        return !s.is(ModAmmoItems.tau_uranium.get()) && !s.is(Items.REDSTONE) ? -1
                                : spent(s) ? 0 : s.getCount();
                    }

                    @Override
                    public long capacity(ItemStack s) {
                        return s.getMaxStackSize();
                    }

                    // A seated cell is never empty (MA CellRef): the last round leaves a spent single.
                    @Override
                    public ItemStack drained(ItemStack s, long units) {
                        long left = stored(s) - units;
                        if (left > 0) {
                            return s.copyWithCount((int) left);
                        }
                        ItemStack out = s.copyWithCount(1);
                        CustomData.update(DataComponents.CUSTOM_DATA, out, t -> t.putBoolean(SPENT, true));
                        return out;
                    }
                });
        Cells.FLUID.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_container"),
                new Cells.FluidSource() {
                    @Nullable
                    @Override
                    public FluidStack contents(ItemStack s) {
                        if (!(s.getItem() instanceof IFillableItem f)) {
                            return null;
                        }
                        FluidType type = f.getFirstFluidType(s);
                        if (type == null || type == Fluids.NONE) {
                            return s.getItem() instanceof ItemFluidTank ? FluidStack.EMPTY : null;
                        }
                        return f.providesFluid(type, s) ? new FluidStack(Fluids.toVanilla(type), f.getFill(s)) : null;
                    }

                    @Override
                    public int capacity(ItemStack s) {
                        return s.getItem() instanceof ItemFluidTank t ? t.capacity
                                : ((IFillableItem) s.getItem()).getFill(s);
                    }

                    @Override
                    public ItemStack drained(ItemStack s, int mb) {
                        ItemStack out = s.copy();
                        IFillableItem f = (IFillableItem) out.getItem();
                        f.tryEmpty(f.getFirstFluidType(out), mb, out);
                        return out;
                    }
                });
    }

    private static final String SPENT = "wfntm_spent";

    private static boolean spent(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        return d != null && d.copyTag().getBoolean(SPENT);
    }
}
