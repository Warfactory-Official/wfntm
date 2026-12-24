package com.wf.wfntm.mixin;

import com.hbm.entity.missile.EntityMissileBaseNT;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ballistic missiles aim the short way round a cube planet and keep their aim over its edges. */
@Mixin(value = EntityMissileBaseNT.class, remap = false)
public abstract class MissileSeamMixin {
    @Shadow
    public int startX;
    @Shadow
    public int startZ;
    @Shadow
    public int targetX;
    @Shadow
    public int targetZ;
    @Shadow
    public double decelY;
    @Shadow
    public double accelXZ;

    @Unique
    private double wfntm$lastX = Double.NaN;
    @Unique
    private double wfntm$lastZ;

    @Inject(method = "<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/level/Level;FFFII)V",
            at = @At("TAIL"))
    private void wfntm$aim(EntityType<?> type, Level level, float x, float y, float z, int a, int b,
                           CallbackInfo ci) {
        double[] at = NtmSeams.seen(level, startX, startZ, a, b);
        if (at[0] == a && at[1] == b) {
            return;
        }
        targetX = (int) Math.floor(at[0]);
        targetZ = (int) Math.floor(at[1]);
        accelXZ = 1 / Math.hypot(targetX - startX, targetZ - startZ);
        decelY = 2 * accelXZ;
        ((Entity) (Object) this).setYRot((float) Math.toDegrees(Math.atan2(targetX - x, targetZ - z)));
    }

    // Empyrean moved the missile to the next face since the last tick: its launch point and aim go with it
    @Inject(method = "tick", at = @At("HEAD"))
    private void wfntm$carry(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (!(self.level() instanceof ServerLevel level)) {
            return;
        }
        NtmSeams.load(level, self.getX(), self.getZ(), self.getDeltaMovement().x, self.getDeltaMovement().z);
        if (!Double.isNaN(wfntm$lastX)) {
            double[] start = NtmSeams.carried(self.level(), wfntm$lastX, wfntm$lastZ, self.getX(), self.getZ(),
                    startX, startZ);
            if (start != null) {
                double[] target = NtmSeams.carried(self.level(), wfntm$lastX, wfntm$lastZ, self.getX(), self.getZ(),
                        targetX, targetZ);
                startX = (int) Math.floor(start[0]);
                startZ = (int) Math.floor(start[1]);
                targetX = (int) Math.floor(target[0]);
                targetZ = (int) Math.floor(target[1]);
            }
        }
        wfntm$lastX = self.getX();
        wfntm$lastZ = self.getZ();
    }
}
