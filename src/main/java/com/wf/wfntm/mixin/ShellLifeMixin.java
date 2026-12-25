package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wflib.ammo.api.AmmoPresets;
import com.wf.wflib.ammo.api.AmmoVariant;
import com.wf.wflib.round.api.KineticPreset;
import com.wf.wfntm.ammo.NtmShells;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A 16" shell lives until it is down, however little the planet pulls ({@link NtmShells#LIFE}). */
@Mixin(value = AmmoPresets.class, remap = false)
public abstract class ShellLifeMixin {
    @ModifyExpressionValue(method = "preset", at = @At(value = "INVOKE",
            target = "Lcom/wf/wflib/round/api/KineticPreset;builder(Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/resources/ResourceLocation;)Lcom/wf/wflib/round/api/KineticPreset$Builder;"))
    private static KineticPreset.Builder wfntm$life(KineticPreset.Builder builder, @Local(argsOnly = true) AmmoVariant round) {
        return NtmShells.is(round) ? builder.life(NtmShells.LIFE) : builder;
    }
}
