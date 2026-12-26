package com.wf.wfntm.mixin;

import com.wf.wflib.explosion.api.BlockProcessorEMP;
import com.wf.wflib.explosion.api.ExplosionAEF;
import com.wf.wflib.explosion.api.IBlockProcessor;
import com.wf.wflib.explosion.api.IEntityProcessor;
import com.wf.wfntm.volatility.NtmVolatile;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fuel and explosives in a WFLib blast's reach go off, also where it breaks no blocks (grenades, small HE rounds). */
@Mixin(ExplosionAEF.class)
public class BlastReachMixin {
    @Shadow @Final public Level level;
    @Shadow private IEntityProcessor entityProcessor;
    @Shadow private IBlockProcessor blockProcessor;

    @Inject(method = "run", at = @At("HEAD"))
    private void wfntm$setOff(CallbackInfo ci) {
        // no entity stage: digging and scenery, not a blast wave
        if (level instanceof ServerLevel server && entityProcessor != null && !(blockProcessor instanceof BlockProcessorEMP)) {
            NtmVolatile.reach((ExplosionAEF) (Object) this, server);
        }
    }
}
