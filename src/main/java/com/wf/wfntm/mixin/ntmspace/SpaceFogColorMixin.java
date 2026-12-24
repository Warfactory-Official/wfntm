package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.ntmspace.world.CelestialBodies;
import com.ntmspace.world.SpaceSkyColors;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The colour of a planet's air, asked for by {@code SpaceFog} where the sky is Empyrean's ({@link SpaceSkyMixin}). */
@Mixin(value = SpaceSkyColors.class, remap = false)
public abstract class SpaceFogColorMixin {
    @ModifyExpressionValue(method = "fogColor", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/world/SpaceSkies;airBody(Lnet/minecraft/world/level/Level;)Ljava/lang/String;"))
    private static String wfntm$air(String air, @Local(argsOnly = true) Level level) {
        CelestialBodies.Body body = air == null ? CelestialBodies.of(level) : null;
        return body == null ? air : body.name();
    }
}
