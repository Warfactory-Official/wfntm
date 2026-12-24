package com.wf.wfntm.mixin;

import com.hbm.saveddata.satellites.Satellite;
import com.hbm.saveddata.satellites.SatelliteRadar;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The range around the target reaches over a cube planet's edges. */
@Mixin(value = SatelliteRadar.class, remap = false)
public abstract class SatelliteSeamRadarMixin {
    // the first getX/getZ only measure; later ones report the real place
    @Redirect(method = "onCommandImpl", at = @At(value = "INVOKE", ordinal = 0, remap = false,
            target = "Lnet/minecraft/world/entity/Entity;getX()D"))
    private double wfntm$x(Entity e) {
        Satellite sat = (Satellite) (Object) this;
        return NtmSeams.seen(e.level(), sat.targetX, sat.targetZ, e.getX(), e.getZ())[0];
    }

    @Redirect(method = "onCommandImpl", at = @At(value = "INVOKE", ordinal = 0, remap = false,
            target = "Lnet/minecraft/world/entity/Entity;getZ()D"))
    private double wfntm$z(Entity e) {
        Satellite sat = (Satellite) (Object) this;
        return NtmSeams.seen(e.level(), sat.targetX, sat.targetZ, e.getX(), e.getZ())[1];
    }
}
