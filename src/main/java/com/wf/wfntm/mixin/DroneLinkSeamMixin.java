package com.wf.wfntm.mixin;

import com.hbm.packet.DroneLinePayload;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;

/** The lines from drone crates and delivery nodes to their links point over a cube planet's edges. */
@Mixin(value = DroneLinePayload.class, remap = false)
public abstract class DroneLinkSeamMixin {
    @WrapMethod(method = "send(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;DI)V")
    private static void wfntm$line(ServerLevel level, BlockPos from, BlockPos to, double length, int color,
                                   Operation<Void> original) {
        Vec3 seen = NtmSeams.seen(level, Vec3.atCenterOf(from), Vec3.atCenterOf(to));
        original.call(level, from, BlockPos.containing(seen), length, color);
    }
}
