package com.wf.wfntm.mixin;

import com.hbm.entity.projectile.EntityArtilleryShell;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NTM's own shell entity (cargo rounds) keeps its target over a cube planet's edges, and its arc over the top of an
 * Empyrean sky: a lob peaks above where Empyrean, after each tick, stops what is not bound for space.
 */
@Mixin(value = EntityArtilleryShell.class, remap = false)
public abstract class CargoShellSeamMixin {
    @Shadow
    private double targetX;
    @Shadow
    private double targetZ;

    @Unique
    private double wfntm$lastX = Double.NaN;
    @Unique
    private double wfntm$lastZ;
    @Unique
    private double wfntm$lastY;
    @Unique
    private double wfntm$climb;

    @Inject(method = "tick", at = @At("HEAD"))
    private void wfntm$carry(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (!(self.level() instanceof ServerLevel level)) {
            return;
        }
        if (!Double.isNaN(wfntm$lastX) && NtmSeams.stoppedAtSky(self.getY(), wfntm$lastY)) {
            self.setPos(self.getX(), wfntm$lastY, self.getZ());
            self.setDeltaMovement(self.getDeltaMovement().x, wfntm$climb, self.getDeltaMovement().z);
        }
        NtmSeams.load(level, self.getX(), self.getZ(), self.getDeltaMovement().x, self.getDeltaMovement().z);
        double[] target = Double.isNaN(wfntm$lastX) ? null : NtmSeams.carried(level, wfntm$lastX, wfntm$lastZ,
                self.getX(), self.getZ(), targetX, targetZ);
        if (target != null) {
            targetX = target[0];
            targetZ = target[1];
        }
        wfntm$lastX = self.getX();
        wfntm$lastZ = self.getZ();
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void wfntm$height(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        wfntm$lastY = self.getY();
        wfntm$climb = self.getDeltaMovement().y;
    }
}
