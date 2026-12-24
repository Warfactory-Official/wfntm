package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.ntmspace.rocket.ItemVOTVdrive;
import com.wf.wfntm.empyrean.PlanetCompat;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Rockets land on a cube planet's faces, not in the gaps between them. */
@Mixin(value = ItemVOTVdrive.class, remap = false)
public abstract class SpaceDriveMixin {
    @ModifyExpressionValue(method = "getApproximateDestination", at = @At(value = "FIELD",
            target = "Lcom/ntmspace/config/SpaceConfig;maxProbeDistance:I"))
    private static int wfntm$rollOnFace(int range, @Local(argsOnly = true) ItemStack drive) {
        return PlanetCompat.reach(ItemVOTVdrive.getBody(drive).level(), range);
    }

    /** Whatever set them: a drive from before the planet was a cube, or one steered off a face by another rocket. */
    @ModifyReturnValue(method = "getDestination", at = @At("RETURN"))
    private static ItemVOTVdrive.Destination wfntm$landOnFace(ItemVOTVdrive.Destination to) {
        double[] face = to == null ? null : PlanetCompat.onFace(to.body.level(), to.x, to.z);
        if (face != null) {
            to.x = (int) face[0];
            to.z = (int) face[1];
        }
        return to;
    }
}
