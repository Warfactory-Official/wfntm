package com.wf.wfntm.gun;

import com.hbm.api.energymk2.IBatteryItem;
import com.wf.mineassault.gun.Cells;
import com.wf.wfntm.WfNtm;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** NTM batteries ({@link IBatteryItem}) as MA energy cells: 1 HE = 1 unit. */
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
    }
}
