package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.wf.wflib.round.api.RocketEntity;
import com.wf.wfntm.gun.NtmBlastDamage;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;

/** {@link RoundDamageMixin} for rockets. */
@Mixin(value = RocketEntity.class, remap = false)
public abstract class RocketDamageMixin {
    @WrapMethod(method = "detonate")
    private void wfntm$detonate(ServerLevel level, Vec3 at, Operation<Void> original) {
        NtmBlastDamage.during(this, () -> original.call(level, at));
    }
}
