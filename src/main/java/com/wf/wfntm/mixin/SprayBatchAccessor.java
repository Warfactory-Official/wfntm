package com.wf.wfntm.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "com.wf.wflib.mist.spray.SprayBatch", remap = false)
public interface SprayBatchAccessor {
    @Accessor("x")
    double[] wfntm$x();

    @Accessor("y")
    double[] wfntm$y();

    @Accessor("z")
    double[] wfntm$z();

    @Accessor("vx")
    double[] wfntm$vx();

    @Accessor("vy")
    double[] wfntm$vy();

    @Accessor("vz")
    double[] wfntm$vz();
}
