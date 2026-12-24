package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.ntmspace.world.gen.legacy.Legacy17World;
import com.ntmspace.world.gen.legacy.MapGenPlateau17;
import com.ntmspace.world.gen.noise.Noise17Perlin;
import com.wf.wfntm.empyrean.CubeGround;
import com.wf.wfntm.empyrean.CubeTerrain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Plateaus keep their steps over a cube planet's edges. */
@Mixin(value = MapGenPlateau17.class, remap = false)
public abstract class SpacePlateauMixin {
    @Shadow
    public double noiseScale;

    @WrapOperation(method = "generate", at = @At(value = "INVOKE", target = "Lcom/ntmspace/world/gen/noise/Noise17Perlin;value(DD)D"))
    private double wfntm$onSphere(Noise17Perlin noise, double x, double z, Operation<Double> flat, @Local(argsOnly = true) Legacy17World world) {
        CubeGround ground = CubeTerrain.of(world);
        return ground == null ? flat.call(noise, x, z)
                : ground.steps((int) Math.round(x / noiseScale), (int) Math.round(z / noiseScale), noiseScale);
    }
}
