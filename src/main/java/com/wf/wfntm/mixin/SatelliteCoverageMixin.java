package com.wf.wfntm.mixin;

import com.hbm.saveddata.satellites.Satellite;
import com.wf.wfntm.empyrean.NtmCoverage;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A ground command reaches a satellite only while it is over the target's horizon. */
@Mixin(value = Satellite.class, remap = false)
public abstract class SatelliteCoverageMixin {
    @Inject(method = "onCommand", cancellable = true, at = @At(value = "INVOKE", remap = false, target =
            "Lcom/hbm/saveddata/satellites/Satellite;onCommandImpl(Lnet/minecraft/world/level/Level;[Ljava/lang/String;)V"))
    private void wfntm$coverage(Level level, String[] cmd, CallbackInfo ci) {
        Satellite sat = (Satellite) (Object) this;
        if (cmd.length > 0 && NtmCoverage.blocks(sat, cmd[0], sat.targetX, sat.targetZ)) {
            sat.tx = NtmCoverage.NO_SIGNAL;
            ci.cancel();
        }
    }
}
