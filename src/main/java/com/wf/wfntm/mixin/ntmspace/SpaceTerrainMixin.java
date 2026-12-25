package com.wf.wfntm.mixin.ntmspace;

import com.ntmspace.world.gen.legacy.Block17;
import com.ntmspace.world.gen.legacy.CelestialTerrain17;
import com.wf.wfntm.empyrean.CubeGround;
import com.wf.wfntm.empyrean.CubeTerrain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** On a cube planet Space's surfaces, caves and deposits go on the planet's ground, not on Space's own flat noise. */
@Mixin(value = CelestialTerrain17.class, remap = false)
public abstract class SpaceTerrainMixin implements CubeTerrain {
    @Unique
    private CubeGround wfntm$ground;

    @Override
    public void wfntm$setGround(CubeGround ground) {
        wfntm$ground = ground;
    }

    @Override
    public CubeGround wfntm$ground() {
        return wfntm$ground;
    }

    @Inject(method = "generateBlocks", at = @At("HEAD"), cancellable = true)
    private void wfntm$cubeGround(int x, int z, Block17[] blocks, CallbackInfo ci) {
        if (wfntm$ground != null) {
            wfntm$ground.blocks((CelestialTerrain17) (Object) this, x, z, blocks);
            ci.cancel();
        }
    }
}
