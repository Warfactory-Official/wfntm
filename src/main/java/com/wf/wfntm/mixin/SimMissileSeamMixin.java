package com.wf.wfntm.mixin;

import com.wf.wflib.missile.api.SimMissile;
import com.wf.wflib.missile.api.SimMissileManager;
import com.wf.wflib.sim.api.SimTier;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** WFLib's off-world missile flight goes over a cube planet's edges. */
@Mixin(value = SimMissileManager.class, remap = false)
public abstract class SimMissileSeamMixin {
    @Inject(method = "resolve", at = @At("HEAD"))
    private void wfntm$cross(ServerLevel level, SimTier<SimMissile> tier, CallbackInfo ci) {
        for (SimMissile missile : tier.view()) {
            NtmSeams.Over over = NtmSeams.off(level, missile.pos);
            if (over == null) {
                continue;
            }
            missile.pos = over.place().apply(missile.pos);
            missile.target = over.place().apply(missile.target);
            if (missile.prevPos != null) {
                missile.prevPos = over.place().apply(missile.prevPos);
            }
            if (missile.attackApproachDir != null) {
                missile.attackApproachDir = over.turn().apply(missile.attackApproachDir);
            }
        }
    }
}
