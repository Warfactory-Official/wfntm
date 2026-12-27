package com.wf.wfntm.mixin;

import com.wf.combinedassault.render.gem.VehicleAssembly;
import com.wf.combinedassault.render.gem.shard.SkinTouch;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import java.util.Map;

/** The vehicle's skin, for the plant's arms to keep out of. */
@Mixin(value = VehicleAssembly.class, remap = false)
public interface VehicleAssemblyAccessor {
    @Accessor("touch")
    SkinTouch wfntm$touch();

    /** Vehicle model to the API's coordinates. */
    @Accessor("frame")
    Matrix4f wfntm$frame();

    /** Each a {@link VehicleAssemblyUnitAccessor}. */
    @Accessor("units")
    List<?> wfntm$units();

    /** From when to when of the build; stages the vehicle has nothing for are missing. */
    @Accessor("windows")
    Map<VehicleAssembly.Stage, float[]> wfntm$windows();
}
