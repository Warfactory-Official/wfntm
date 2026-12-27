package com.wf.wfntm.mixin;

import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** One load of an aircraft's build. */
@Mixin(targets = "com.wf.combinedassault.render.gem.AircraftPlan$Part", remap = false)
public interface AircraftPartAccessor {
    @Accessor("hoisted")
    boolean wfntm$hoisted();

    @Accessor("grip")
    Vector3f wfntm$grip();
}
