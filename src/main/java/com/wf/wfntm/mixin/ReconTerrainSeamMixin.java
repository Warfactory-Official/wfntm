package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wf.wflib.recon.api.ReconTerrain;
import com.wf.wflib.recon.snapshot.ReconTerrainCache;
import com.wf.wfntm.empyrean.NtmSeams;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiFunction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The ground a sensor looks over goes on past a cube planet's edges. */
@Mixin(value = ReconTerrainCache.class, remap = false)
public abstract class ReconTerrainSeamMixin {
    @Unique
    private static final int wfntm$SIDE = 16 / ReconTerrain.CELL;

    /** Of the build running (one at a time, on the server thread); null when no edge is in range. */
    @Unique
    private BiFunction<Double, Double, double[]> wfntm$ground;
    @Unique
    private final Map<Long, short[]> wfntm$beyond = new HashMap<>();

    @Inject(method = "build", at = @At("HEAD"))
    private void wfntm$frame(ServerLevel level, double x, double z, double radius,
                             CallbackInfoReturnable<ReconTerrain> cir) {
        wfntm$ground = NtmSeams.ground(level, x, z, radius);
        wfntm$beyond.clear();
    }

    /** A chunk of the sensor's frame, put together of the real cells: the next face may be turned. */
    @WrapOperation(method = "build", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/recon/snapshot/ReconTerrainCache;chunkCells(Lnet/minecraft/server/level/ServerLevel;II)[S"))
    private short[] wfntm$cells(ReconTerrainCache cache, ServerLevel level, int chunkX, int chunkZ,
                                Operation<short[]> original) {
        double midX = (chunkX << 4) + 8;
        double midZ = (chunkZ << 4) + 8;
        double[] mid = wfntm$ground == null ? null : wfntm$ground.apply(midX, midZ);
        if (mid == null || mid[0] == midX && mid[1] == midZ) {
            return original.call(cache, level, chunkX, chunkZ);
        }
        long key = ChunkPos.asLong(chunkX, chunkZ);
        if (wfntm$beyond.containsKey(key)) {
            return wfntm$beyond.get(key);
        }
        int cells = wfntm$SIDE * wfntm$SIDE;
        short[] out = new short[cells * 4];
        for (int i = 0; i < cells && out != null; i++) {
            double[] at = wfntm$ground.apply((chunkX << 4) + (i % wfntm$SIDE + 0.5) * ReconTerrain.CELL,
                    (chunkZ << 4) + (i / wfntm$SIDE + 0.5) * ReconTerrain.CELL);
            int x = Mth.floor(at[0] - 0.5);
            int z = Mth.floor(at[1] - 0.5);
            short[] real = original.call(cache, level, x >> 4, z >> 4);
            if (real == null) {
                out = null;
                break;
            }
            int from = (z & 15) / ReconTerrain.CELL * wfntm$SIDE + (x & 15) / ReconTerrain.CELL;
            for (int layer = 0; layer < 4; layer++) {
                out[cells * layer + i] = real[cells * layer + from];
            }
        }
        wfntm$beyond.put(key, out);
        return out;
    }
}
