package com.wf.wfntm.mixin;

import com.hbm.entity.item.EntityDroneBase;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** NTM's rotor smoke falls straight across its own drone's lens, so the pilot does not get it. */
@Mixin(value = EntityDroneBase.class, remap = false)
public abstract class DroneSmokeMixin {
    @Redirect(method = "tick", at = @At(value = "INVOKE", remap = false, target =
            "Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private void wfntm$smoke(Level level, ParticleOptions particle, double x, double y, double z, double dx,
                             double dy, double dz) {
        if (Minecraft.getInstance().getCameraEntity() != (Object) this) {
            level.addParticle(particle, x, y, z, dx, dy, dz);
        }
    }
}
