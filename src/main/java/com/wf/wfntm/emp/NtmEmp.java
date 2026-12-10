package com.wf.wfntm.emp;

import com.hbm.api.energymk2.EnergyLocks;
import com.hbm.api.energymk2.IBatteryItem;
import com.hbm.api.energymk2.IEnergyHandlerMK2;
import com.hbm.entity.logic.EntityEMP;
import com.hbm.explosion.ExplosionNukeGeneric;
import com.hbm.inventory.NTMItemHandler;
import com.hbm.module.machine.ModuleMachineBase;
import com.hbm.tileentity.TileEntityInventoryBase;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.explosion.api.EMPTargets;
import com.wf.wflib.warhead.api.EMPWarhead;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

public final class NtmEmp {

    private static final int BLAST_LOCK_SECONDS = 10;

    private static final Map<ServerLevel, Long2LongOpenHashMap> LOCKS = new ConcurrentHashMap<>();

    private NtmEmp() {
    }

    public static void init() {
        EMPTargets.TARGETS.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm"), 0, NtmEmp::pulse);
        EnergyLocks.LOCKED.register(NtmEmp::locked);
        ExplosionNukeGeneric.EMP_BLAST.register((level, source, center, radius) -> {
            EMPWarhead.pulse(level, Vec3.atCenterOf(center), (int) Math.sqrt(radius * radius / 2D), BLAST_LOCK_SECONDS);
            return true;
        });
        EntityEMP.TAKEOVER.register((level, x, y, z, radius, lifeTicks) -> {
            EMPWarhead.pulse(level, new Vec3(x, y, z), radius, lifeTicks / 20);
            return true;
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> LOCKS.clear());
    }

    private static boolean pulse(ServerLevel level, BlockPos pos, BlockEntity blockEntity, EMPTargets.Pulse pulse) {
        boolean hit = false;
        if (blockEntity instanceof IEnergyHandlerMK2 handler) {
            hit = true;
            if (pulse.drainEnergy()) {
                handler.setPower(0L);
                if (blockEntity instanceof TileEntityInventoryBase machine) drainBatteries(machine.inventory);
            }
            if (pulse.lockTicks() > 0) lock(level, pos, pulse.lockTicks());
        }
        if (pulse.pauseWork() && blockEntity instanceof ModuleMachineBase.Holder holder) {
            hit = true;
            for (ModuleMachineBase module : holder.machineModules()) {
                module.recipe = "null";
                module.progress = 0D;
                module.didProcess = false;
            }
        }
        if (hit) blockEntity.setChanged();
        return hit;
    }

    private static void drainBatteries(NTMItemHandler inventory) {
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (stack.getItem() instanceof IBatteryItem battery) battery.setCharge(stack, 0L);
        }
    }

    private static void lock(ServerLevel level, BlockPos pos, int ticks) {
        long expiry = level.getGameTime() + ticks;
        Long2LongOpenHashMap locks = LOCKS.computeIfAbsent(level, l -> new Long2LongOpenHashMap());
        synchronized (locks) {
            long key = pos.asLong();
            if (locks.get(key) < expiry) locks.put(key, expiry);
        }
    }

    private static boolean locked(IEnergyHandlerMK2 handler) {
        if (LOCKS.isEmpty() || !(handler instanceof BlockEntity blockEntity)) return false;
        Level level = blockEntity.getLevel();
        if (!(level instanceof ServerLevel server)) return false;
        Long2LongOpenHashMap locks = LOCKS.get(server);
        if (locks == null) return false;
        synchronized (locks) {
            long key = blockEntity.getBlockPos().asLong();
            long expiry = locks.get(key);
            if (expiry == 0L) return false;
            if (server.getGameTime() < expiry) return true;
            locks.remove(key);
            return false;
        }
    }
}
