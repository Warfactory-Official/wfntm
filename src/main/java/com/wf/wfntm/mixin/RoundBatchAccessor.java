package com.wf.wfntm.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "com.wf.wflib.round.api.RoundBatch", remap = false)
public interface RoundBatchAccessor {
    @Accessor("size")
    int wfntm$size();

    @Accessor("key")
    long[] wfntm$key();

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

    @Accessor("life")
    int[] wfntm$life();

    @Accessor("rest")
    int[] wfntm$rest();

    @Accessor("lead")
    float[] wfntm$lead();
}
