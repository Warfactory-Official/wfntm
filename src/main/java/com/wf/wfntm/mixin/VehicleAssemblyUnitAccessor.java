package com.wf.wfntm.mixin;

import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** Pieces of skin that go on together, and when. */
@Mixin(targets = "com.wf.combinedassault.render.gem.VehicleAssembly$Unit", remap = false)
public interface VehicleAssemblyUnitAccessor {
    @Accessor("shards")
    List<Integer> wfntm$shards();

    @Accessor("grip")
    Vector3f wfntm$grip();

    @Accessor("normal")
    Vector3f wfntm$normal();

    /** By the crane. */
    @Accessor("lifted")
    boolean wfntm$lifted();

    @Accessor("start")
    float wfntm$start();

    @Accessor("end")
    float wfntm$end();
}
