package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.wf.wflib.drone.nav.TerrainCache;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;

/** The ground a PDA drone plans over goes on past a cube planet's edges. */
@Mixin(value = TerrainCache.class, remap = false)
public abstract class DroneTerrainSeamMixin {
    @WrapMethod(method = "cellTop")
    private short wfntm$real(ServerLevel level, int x, int z, Operation<Short> original) {
        // by the cell's middle: the next face may be turned
        double midX = Math.floorDiv(x, TerrainCache.CELL) * TerrainCache.CELL + TerrainCache.CELL / 2;
        double midZ = Math.floorDiv(z, TerrainCache.CELL) * TerrainCache.CELL + TerrainCache.CELL / 2;
        double[] at = NtmSeams.real(level, midX, midZ);
        return at[0] == midX && at[1] == midZ ? original.call(level, x, z)
                : original.call(level, Mth.floor(at[0] - 0.5), Mth.floor(at[1] - 0.5));
    }
}
