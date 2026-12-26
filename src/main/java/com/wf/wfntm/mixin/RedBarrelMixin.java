package com.wf.wfntm.mixin;

import com.hbm.blocks.generic.RedBarrel;
import com.hbm.entity.explosive.EntityPrimedExplosive;
import com.wf.wfntm.volatility.NtmVolatile;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The fuel drums burst like every other fuel container, however NTM set them off. */
@Mixin(RedBarrel.class)
public class RedBarrelMixin {

    @Inject(method = "detonate", at = @At("HEAD"), cancellable = true)
    private void wfntm$burst(Level level, double x, double y, double z, EntityPrimedExplosive primed, CallbackInfo ci) {
        Block self = (Block) (Object) this;
        if (level instanceof ServerLevel server && RedBarrel.isFlammable(self)) {
            NtmVolatile.drum(server, new Vec3(x, y, z), self, primed == null ? null : primed.getOwnerEntity());
            ci.cancel();
        }
    }
}
