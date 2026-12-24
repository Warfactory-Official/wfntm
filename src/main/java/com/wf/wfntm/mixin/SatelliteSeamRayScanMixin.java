package com.wf.wfntm.mixin;

import com.hbm.saveddata.satellites.Satellite;
import com.hbm.saveddata.satellites.SatelliteRayScan;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The range around the target reaches over a cube planet's edges. */
@Mixin(value = SatelliteRayScan.class, remap = false)
public abstract class SatelliteSeamRayScanMixin {
    @Redirect(method = "onCommandImpl", at = @At(value = "INVOKE",
            target = "Lcom/hbm/saveddata/satellites/SatelliteRayScan$DimPos;x()I"))
    private int wfntm$x(SatelliteRayScan.DimPos pos, Level level, String[] cmd) {
        Satellite sat = (Satellite) (Object) this;
        return (int) Math.floor(NtmSeams.seen(level, sat.targetX, sat.targetZ, pos.x(), pos.z())[0]);
    }

    @Redirect(method = "onCommandImpl", at = @At(value = "INVOKE",
            target = "Lcom/hbm/saveddata/satellites/SatelliteRayScan$DimPos;z()I"))
    private int wfntm$z(SatelliteRayScan.DimPos pos, Level level, String[] cmd) {
        Satellite sat = (Satellite) (Object) this;
        return (int) Math.floor(NtmSeams.seen(level, sat.targetX, sat.targetZ, pos.x(), pos.z())[1]);
    }
}
