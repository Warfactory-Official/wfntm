package com.wf.wfntm.mixin;

import com.wf.gemrender.gltf.GemRenderGltfModel;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** What a vehicle is drawn with; null until loaded. */
@Mixin(targets = "com.wf.combinedassault.render.gem.GemRenderVehicleModel", remap = false)
public interface VehicleModelAccessor {
    @Nullable
    @Invoker("gltf")
    GemRenderGltfModel wfntm$gltf();
}
