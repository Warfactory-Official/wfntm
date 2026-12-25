package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.mineassault.attach.SightGeometry;
import com.wf.mineassault.fire.ServerFire;
import com.wf.mineassault.fire.Zeroing;
import com.wf.wflib.round.api.KineticPreset;
import com.wf.wfntm.empyrean.PlanetPull;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Tells {@link ZeroPullMixin} which planet the shooter is on; a client knows its own. */
@Mixin(value = ServerFire.class, remap = false)
public abstract class ServerFirePullMixin {
    @WrapOperation(method = "launchRounds", at = @At(value = "INVOKE",
            target = "Lcom/wf/mineassault/fire/Zeroing;sighted(Lcom/wf/mineassault/attach/SightGeometry;Lcom/wf/wflib/round/api/KineticPreset;Lnet/minecraft/world/phys/Vec3;DLnet/minecraft/world/phys/Vec3;FF)Lcom/wf/mineassault/fire/Zeroing$Solution;"))
    private static Zeroing.Solution wfntm$planet(SightGeometry sight, KineticPreset round, Vec3 aim, double speed, Vec3 from, float yaw,
                                                 float pitch, Operation<Zeroing.Solution> original, @Local(argsOnly = true) ServerPlayer shooter) {
        return PlanetPull.aiming(shooter.level(), () -> original.call(sight, round, aim, speed, from, yaw, pitch));
    }
}
