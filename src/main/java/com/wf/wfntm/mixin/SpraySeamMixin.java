package com.wf.wfntm.mixin;

import com.wf.wflib.mist.spray.SprayParcels;
import com.wf.wfntm.empyrean.NtmSeams;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Flamethrower and spray parcels (Fritz) are no entities either: carried over a cube planet's edges here. */
@Mixin(value = SprayParcels.class, remap = false)
public abstract class SpraySeamMixin {
    @Inject(method = "step", at = @At("RETURN"))
    private static void wfntm$cross(ServerLevel level, @Coerce Object batch, int i, List<?> near,
                                    @Coerce Object ledger, long now, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ()) {
            return;
        }
        SprayBatchAccessor b = (SprayBatchAccessor) batch;
        Vec3 at = new Vec3(b.wfntm$x()[i], b.wfntm$y()[i], b.wfntm$z()[i]);
        NtmSeams.Over over = NtmSeams.off(level, at);
        if (over == null) {
            return;
        }
        Vec3 there = over.place().apply(at);
        Vec3 v = over.turn().apply(new Vec3(b.wfntm$vx()[i], b.wfntm$vy()[i], b.wfntm$vz()[i]));
        b.wfntm$x()[i] = there.x;
        b.wfntm$z()[i] = there.z;
        b.wfntm$vx()[i] = v.x;
        b.wfntm$vz()[i] = v.z;
    }
}
