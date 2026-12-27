package com.wf.wfntm.mixin;

import com.hbm.entity.item.EntityDroneBase;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wfntm.drone.NtmCarried;
import com.wf.wfntm.drone.NtmDroneVehicle;
import com.wf.wfntm.empyrean.NtmSeams;
import dev.golem.core.world.SubLevels;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

/** NTM's drones carried in a vehicle: it moves them, and NTM's crates and waypoints find them there. */
@Mixin(value = EntityDroneBase.class, remap = false)
public abstract class DroneBaseMixin implements NtmCarried {
    @Unique
    private NtmDroneVehicle wfntm$carrier;

    @Shadow
    protected abstract void loadNeighboringChunks();

    @Override
    public void wfntm$carry(NtmDroneVehicle vehicle) {
        wfntm$carrier = vehicle;
    }

    @Override
    public @Nullable NtmDroneVehicle wfntm$carrier() {
        return wfntm$carrier;
    }

    /** The logistics drone runs its program after this, by where it is and how it moves: both set by the vehicle. */
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void wfntm$carried(CallbackInfo ci) {
        if (wfntm$carrier != null) {
            loadNeighboringChunks();
            ci.cancel();
        }
    }

    /** A waypoint by a cube planet's edge can have its hover point past it. */
    @ModifyVariable(method = "restingAt", at = @At("HEAD"), argsOnly = true)
    private static BlockPos wfntm$real(BlockPos pos, @Local(argsOnly = true) ServerLevel level) {
        double[] at = NtmSeams.real(level, pos.getX() + 0.5, pos.getZ() + 0.5);
        return BlockPos.containing(at[0], pos.getY(), at[1]);
    }

    @ModifyReturnValue(method = "restingAt", at = @At("RETURN"))
    private static <T extends EntityDroneBase> List<T> wfntm$resting(List<T> found, ServerLevel level, Class<T> type,
                                                                     BlockPos pos, double slack) {
        AABB block = SubLevels.toWorld(level, new AABB(pos));
        List<T> all = new ArrayList<>(found);
        for (NtmDroneVehicle vehicle : level.getEntitiesOfClass(NtmDroneVehicle.class, block.inflate(1),
                NtmDroneVehicle::onRoutine)) {
            EntityDroneBase drone = vehicle.brain();
            if (type.isInstance(drone) && drone.getBoundingBox().intersects(block)
                    && drone.relativeMotion().length() < slack) {
                all.add(type.cast(drone));
            }
        }
        return all;
    }
}
