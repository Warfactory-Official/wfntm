package com.wf.wfntm.mixin;

import com.wf.combinedassault.render.gem.VehicleAssembly;
import com.wf.wfntm.plant.client.GripTilt;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Turns an arm's load about its grip while it is carried. */
@Mixin(value = VehicleAssembly.class, remap = false)
public abstract class VehicleAssemblyTiltMixin implements GripTilt {

    @Shadow
    @Final
    private static float FETCH;
    @Shadow
    @Final
    private static float PLACED;

    @Unique
    private boolean wfntm$tilts;

    @Override
    public void wfntm$tilt() {
        wfntm$tilts = true;
    }

    @Inject(method = "carried(Lcom/wf/combinedassault/render/gem/VehicleAssembly$Unit;FLorg/joml/Matrix4f;)Lorg/joml/Matrix4f;", at = @At("RETURN"))
    private void wfntm$tilt(@Coerce Object of, float t, Matrix4f out, CallbackInfoReturnable<Matrix4f> result) {
        VehicleAssemblyUnitAccessor unit = (VehicleAssemblyUnitAccessor) of;
        Vector3f faces = out.transformDirection(unit.wfntm$normal(), new Vector3f());
        if (!wfntm$tilts || unit.wfntm$lifted() || faces.lengthSquared() < 1.0E-10F) {
            return;
        }
        Vector3f grip = out.transformPosition(unit.wfntm$grip(), new Vector3f());
        faces.normalize();
        Quaternionf turn = new Quaternionf().rotationTo(faces, GripTilt.facing(faces, Mth.clamp((t - FETCH) / (PLACED - FETCH), 0, 1)));
        out.set(new Matrix4f().translation(grip).rotate(turn).translate(grip.negate()).mul(out));
    }
}
