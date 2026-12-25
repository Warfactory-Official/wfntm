package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wflib.round.api.Rounds;
import com.wf.wfntm.empyrean.PlanetPull;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Rounds fall and slow down as the planet they fly over has it. */
@Mixin(value = Rounds.class, remap = false)
public abstract class RoundPullMixin {
    @Unique
    private static final String STEP = "step(Lnet/minecraft/server/level/ServerLevel;Lcom/wf/wflib/round/api/RoundBatch;I)Z";

    @ModifyExpressionValue(method = STEP, at = @At(value = "INVOKE", target = "Lcom/wf/wflib/round/api/KineticPreset;gravity()F"))
    private static float wfntm$gravity(float gravity, @Local(argsOnly = true) ServerLevel level) {
        return (float) (gravity * PlanetPull.of(level).gravity());
    }

    @ModifyExpressionValue(method = STEP, at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/round/api/Ricochet;decay(Lcom/wf/wflib/round/api/KineticPreset;DZ)D"))
    private static double wfntm$air(double decay, @Local(argsOnly = true) ServerLevel level) {
        return PlanetPull.of(level).decay(decay);
    }
}
