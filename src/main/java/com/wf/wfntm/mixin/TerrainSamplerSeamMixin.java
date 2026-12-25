package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.wf.wflib.drone.api.TerrainSampler;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;

/** The ground under a PDA drone just past a cube planet's edge is the next face's. */
@Mixin(value = TerrainSampler.class, remap = false)
public abstract class TerrainSamplerSeamMixin {
    @WrapMethod(method = "measure")
    private static double wfntm$real(ServerLevel level, double x, double z, Operation<Double> original) {
        double[] at = NtmSeams.real(level, x, z);
        return original.call(level, at[0], at[1]);
    }
}
