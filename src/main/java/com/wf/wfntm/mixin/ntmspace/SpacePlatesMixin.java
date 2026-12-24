package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.ntmspace.world.gen.legacy.Legacy17World;
import com.ntmspace.world.gen.legacy.MapGenVNoise17;
import com.wf.wfntm.empyrean.CubeGround;
import com.wf.wfntm.empyrean.CubeTerrain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The rock plates on Moho's lava and Eve's mercury thin out towards a cube planet's edges, which would cut them off as a cliff. */
@Mixin(value = MapGenVNoise17.class, remap = false)
public abstract class SpacePlatesMixin {
    @WrapOperation(method = "generate", at = @At(value = "INVOKE", target = "Ljava/lang/Math;pow(DD)D"))
    private double wfntm$thinAtEdges(double alpha, double exponent, Operation<Double> flat, @Local(argsOnly = true) Legacy17World world,
                                     @Local(name = "gx") int x, @Local(name = "gz") int z) {
        CubeGround ground = CubeTerrain.of(world);
        return flat.call(alpha, exponent) * (ground == null ? 1 : Math.min(1, ground.toEdge(x, z) / 32.0));
    }
}
