package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.ntmspace.world.gen.legacy.Block17;
import com.ntmspace.world.gen.legacy.Caves17;
import com.ntmspace.world.gen.legacy.Legacy17World;
import com.ntmspace.world.gen.legacy.MapGenGreg;
import com.wf.wfntm.empyrean.CubeGround;
import com.wf.wfntm.empyrean.CubeTerrain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** {@link SpaceFeatureEdgeMixin} for the generator that also cuts caves from noise, and has a loop of its own. */
@Mixin(value = MapGenGreg.class, remap = false)
public abstract class SpaceNoiseCavesMixin extends Caves17 {
    @Shadow
    protected double[] caveNoise;

    @WrapOperation(method = "generate", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/world/gen/legacy/MapGenGreg;recursiveGenerate(IIII[Lcom/ntmspace/world/gen/legacy/Block17;)V"))
    private void wfntm$fromThisFace(MapGenGreg self, int fromX, int fromZ, int chunkX, int chunkZ, Block17[] blocks, Operation<Void> build) {
        CubeGround ground = CubeTerrain.of(world);
        if (ground == null || ground.starts(fromX, fromZ)) {
            build.call(self, fromX, fromZ, chunkX, chunkZ, blocks);
        }
    }

    @Inject(method = "generate", at = @At("TAIL"))
    private void wfntm$fromTheNext(Legacy17World world, int chunkX, int chunkZ, Block17[] blocks, CallbackInfo ci) {
        CubeGround ground = CubeTerrain.of(world);
        if (ground != null) {
            ground.reachOver(this, world.seed(), chunkX, chunkZ, blocks);
        }
    }

    @WrapOperation(method = "generateNoiseCaves", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/world/gen/legacy/MapGenGreg;generateNoiseCavesNoise(II)V"))
    private void wfntm$sameAtEdges(MapGenGreg self, int chunkX, int chunkZ, Operation<Void> sample) {
        CubeGround ground = CubeTerrain.of(world);
        if (ground == null) {
            sample.call(self, chunkX, chunkZ);
        } else {
            ground.blendNoise(chunkX, chunkZ, () -> caveNoise, (x, z) -> sample.call(self, x, z));
        }
    }
}
