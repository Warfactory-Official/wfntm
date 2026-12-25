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
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Caves and deposits go on over a cube planet's edges. Spires, volcanoes and hot craters stand clear of them, which would
 * cut them off as a cliff.
 */
@Mixin(value = MapGen17.class, remap = false)
public abstract class SpaceFeatureEdgeMixin {
    @Shadow
    protected int range;
    @Shadow
    protected Legacy17World world;

    @WrapOperation(method = "generate", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/world/gen/legacy/MapGen17;recursiveGenerate(IIII[Lcom/ntmspace/world/gen/legacy/Block17;)V"))
    private void wfntm$fromThisFace(MapGen17 self, int fromX, int fromZ, int chunkX, int chunkZ, Block17[] blocks, Operation<Void> build) {
        CubeGround ground = CubeTerrain.of(world);
        if (ground == null || (wfntm$standsClear() ? ground.clearOfEdges(fromX, fromZ, range) : ground.starts(fromX, fromZ))) {
            build.call(self, fromX, fromZ, chunkX, chunkZ, blocks);
        }
    }

    @Inject(method = "generate", at = @At("TAIL"))
    private void wfntm$fromTheNext(Legacy17World world, int chunkX, int chunkZ, Block17[] blocks, CallbackInfo ci) {
        CubeGround ground = CubeTerrain.of(world);
        if (ground != null && !wfntm$standsClear()) {
            ground.reachOver((MapGen17) (Object) this, world.seed(), chunkX, chunkZ, blocks);
        }
    }

    @Unique
    private boolean wfntm$standsClear() {
        Object self = this;
        return self instanceof MapGenTiltedSpires17 || self instanceof MapGenVolcano17 || self instanceof MapGenTerrainCrater17;
    }
}
