package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.ntmspace.world.gen.legacy.EveTerrain17;
import com.ntmspace.world.gen.noise.Noise17Perlin;
import com.wf.wfntm.empyrean.CubeGround;
import com.wf.wfntm.empyrean.CubeTerrain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Eve's lava cracks run on over a cube planet's edges. */
@Mixin(value = EveTerrain17.class, remap = false)
public abstract class SpaceCracksMixin {
    @WrapOperation(method = "generateCracks", at = @At(value = "INVOKE", target = "Lcom/ntmspace/world/gen/noise/Noise17Perlin;value(DD)D"))
    private double wfntm$onSphere(Noise17Perlin noise, double x, double z, Operation<Double> flat) {
        CubeGround ground = CubeTerrain.of(this);
        return ground == null ? flat.call(noise, x, z) : ground.steps((int) Math.round(x / 0.3), (int) Math.round(z / 0.3), 0.3);
    }
}
