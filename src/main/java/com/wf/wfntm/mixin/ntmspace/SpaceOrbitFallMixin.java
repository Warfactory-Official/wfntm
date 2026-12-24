package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.ntmspace.orbit.Orbit;
import com.ntmspace.orbit.OrbitEnvironment;
import com.ntmspace.orbit.OrbitalStation;
import com.wf.wfntm.empyrean.PlanetCompat;
import com.wf.wfntm.empyrean.SpaceStations;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Who drifts off a station comes out beside it in Empyrean's space; off one that is not shown there, on a cube planet's
 * face, not in a gap between two.
 */
@Mixin(value = OrbitEnvironment.class, remap = false)
public abstract class SpaceOrbitFallMixin {
    @ModifyExpressionValue(method = "orbitFall", at = @At(value = "FIELD",
            target = "Lcom/ntmspace/config/SpaceConfig;maxProbeDistance:I"))
    private static int wfntm$fallOnFace(int range, @Local OrbitalStation station) {
        return PlanetCompat.reach(Orbit.levelOf(station.orbiting), range);
    }

    @WrapOperation(method = "orbitFall", at = @At(value = "INVOKE", target = "Lcom/ntmspace/orbit/SpaceTeleporter;teleport("
            + "Lnet/minecraft/world/entity/Entity;Lnet/minecraft/resources/ResourceKey;DDDZ)V"))
    private static void wfntm$besideStation(Entity player, ResourceKey<Level> level, double x, double y, double z, boolean grounded,
                                            Operation<Void> fall, @Local OrbitalStation station) {
        if (!SpaceStations.leave((ServerPlayer) player, station)) {
            fall.call(player, level, x, y, z, grounded);
        }
    }
}
