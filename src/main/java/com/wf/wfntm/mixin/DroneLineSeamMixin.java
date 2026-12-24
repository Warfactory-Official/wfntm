package com.wf.wfntm.mixin;

import com.hbm.tileentity.network.TileEntityDroneWaypoint;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The line to a waypoint's next link points over a cube planet's edge. */
@Mixin(value = TileEntityDroneWaypoint.class, remap = false)
public abstract class DroneLineSeamMixin {
    @WrapOperation(method = "clientTick", at = @At(value = "INVOKE",
            target = "Lcom/hbm/client/DroneLineClient;show(Lnet/minecraft/world/level/Level;DDDDDDI)V"))
    private void wfntm$line(Level level, double x, double y, double z, double dx, double dy, double dz, int color,
                            Operation<Void> original) {
        double[] to = NtmSeams.seen(level, x, z, x + dx, z + dz);
        original.call(level, x, y, z, to[0] - x, dy, to[1] - z, color);
    }
}
