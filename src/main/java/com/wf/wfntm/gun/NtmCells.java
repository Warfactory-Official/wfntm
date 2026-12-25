package com.wf.wfntm.gun;

import com.hbm.api.energymk2.IBatteryItem;
import com.hbm.api.fluidmk2.IFillableItem;
import com.hbm.inventory.fluid.FluidType;
import com.hbm.inventory.fluid.Fluids;
import com.hbm.items.ModAmmoItems;
import com.hbm.items.machine.ItemFluidTank;
import com.wf.mineassault.gun.Cells;
import com.wf.wflib.ammo.api.AmmoItems;
import com.wf.wflib.ammo.api.CartridgeItem;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.ammo.NtmAmmo;
import java.util.ArrayList;
import java.util.List;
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
        // the ZOMG's canisters: the seated stack is one cell, its opened canister short by USED
        Cells.ENERGY.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "imfe_canister"),
                new Cells.EnergySource() {
                    @Override
                    public long stored(ItemStack s) {
                        return canister(s) ? s.getCount() * CANISTER - used(s) : -1;
                    }

                    @Override
                    public long capacity(ItemStack s) {
                        return 2 * CANISTER;
                    }

                    @Override
                    public ItemStack drained(ItemStack s, long units) {
                        long left = stored(s) - units;
                        int n = (int) Math.max(1, (left + CANISTER - 1) / CANISTER);
                        return canisters(n, (int) (n * CANISTER - left));
                    }

                    @Override
                    public List<ItemStack> returned(ItemStack s) {
                        int used = used(s), full = s.getCount() - (used > 0 ? 1 : 0);
                        List<ItemStack> out = new ArrayList<>();
                        if (full > 0) {
                            out.add(canisters(full, 0));
                        }
                        if (used > 0 && used < CANISTER) {  // an empty one is thrown away
                            ItemStack opened = canisters(1, used);
                            opened.set(DataComponents.MAX_STACK_SIZE, 1);  // a stack holds one USED
                            out.add(opened);
                        }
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

    /** Units in a full canister: gun_zomg takes 20 a charged shot and 20 a second of beam. */
    public static final int CANISTER = 100;
    private static final String SPENT = "wfntm_spent", USED = "wfntm_used";

    public static boolean canister(ItemStack s) {
        return s.getItem() instanceof CartridgeItem c && c.calibre().id().equals(NtmAmmo.rl("imfe"));
    }

    private static int used(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        return d == null ? 0 : d.copyTag().getInt(USED);
    }

    public static ItemStack canisters(int count, int used) {
        ItemStack s = AmmoItems.stack(NtmAmmo.rl("imfe/canister"), count);
        if (used > 0) {
            CustomData.update(DataComponents.CUSTOM_DATA, s, t -> t.putInt(USED, used));
        }
        return s;
    }

    /** Shots, or seconds of beam, left in a loose canister. */
    public static int canisterShots(ItemStack s) {
        return (CANISTER - used(s)) / 20;
    }

    private static boolean spent(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        return d != null && d.copyTag().getBoolean(SPENT);
    }
}
