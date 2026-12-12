package com.wf.wfntm.gun;

import com.hbm.api.energymk2.IBatteryItem;
import com.hbm.api.fluidmk2.IFillableItem;
import com.hbm.inventory.fluid.FluidType;
import com.hbm.inventory.fluid.Fluids;
import com.hbm.items.machine.ItemFluidTank;
import com.wf.mineassault.gun.Cells;
import com.wf.wfntm.WfNtm;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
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
}
