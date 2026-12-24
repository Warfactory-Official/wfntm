package com.wf.wfntm.mixin;

import com.hbm.entity.logic.EntityPlaneBase;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NTM's aircraft stay ticking over a cube planet's edges, also when they spawn just past one. */
@Mixin(value = EntityPlaneBase.class, remap = false)
public abstract class PlaneSeamMixin {
    @Inject(method = {"tick", "forceSpawnChunk"}, at = @At("HEAD"))
    private void wfntm$load(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (self.level() instanceof ServerLevel level) {
            NtmSeams.load(level, self.getX(), self.getZ(), self.getDeltaMovement().x, self.getDeltaMovement().z);
        }
    }
}
