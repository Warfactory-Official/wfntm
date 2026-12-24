package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.ntmspace.world.gen.legacy.Block17;
import com.ntmspace.world.gen.legacy.Legacy17World;
import com.ntmspace.world.gen.legacy.MapGen17;
import com.ntmspace.world.gen.legacy.MapGenTerrainCrater17;
import com.ntmspace.world.gen.legacy.MapGenTiltedSpires17;
import com.ntmspace.world.gen.legacy.MapGenVolcano17;
import com.wf.wfntm.empyrean.CubeGround;
import com.wf.wfntm.empyrean.CubeTerrain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Spires, volcanoes and hot craters stand clear of a cube planet's edges, which would cut them off as a cliff. */
@Mixin(value = MapGen17.class, remap = false)
public abstract class SpaceFeatureEdgeMixin {
    @Shadow
    protected int range;
    @Shadow
    protected Legacy17World world;

    @WrapOperation(method = "generate", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/world/gen/legacy/MapGen17;recursiveGenerate(IIII[Lcom/ntmspace/world/gen/legacy/Block17;)V"))
    private void wfntm$clearOfEdges(MapGen17 self, int fromX, int fromZ, int chunkX, int chunkZ, Block17[] blocks, Operation<Void> build) {
        CubeGround ground = CubeTerrain.of(world);
        if (ground == null || !(self instanceof MapGenTiltedSpires17 || self instanceof MapGenVolcano17 || self instanceof MapGenTerrainCrater17)
                || ground.clearOfEdges(fromX, fromZ, range)) {
            build.call(self, fromX, fromZ, chunkX, chunkZ, blocks);
        }
    }
}
