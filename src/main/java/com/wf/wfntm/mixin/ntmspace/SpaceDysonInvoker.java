package com.wf.wfntm.mixin.ntmspace;

import com.ntmspace.client.DysonSky;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Where the members of a Dyson swarm are. */
@Mixin(value = DysonSky.class, remap = false)
public interface SpaceDysonInvoker {
    @Invoker("shader")
    static float[] wfntm$member(int id, float time, float x, float z) {
        throw new AssertionError();
    }
}
