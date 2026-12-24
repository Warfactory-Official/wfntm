package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.ntmspace.world.SolarSystem;
import com.ntmspace.world.SpaceDimensions;
import com.ntmspace.world.SpaceSkyColors;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Lightning still strikes on Eve, whose sky is Empyrean's ({@link SpaceSkyMixin}): its rumble goes by this too. */
@Mixin(value = SpaceSkyColors.class, remap = false)
public abstract class SpaceFlashMixin {
    @ModifyExpressionValue(method = "eveFlash", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/world/SpaceSkies;body(Lnet/minecraft/world/level/Level;)Lcom/ntmspace/world/SolarSystem$Body;"))
    private static SolarSystem.Body wfntm$eve(SolarSystem.Body body, @Local(argsOnly = true) Level level) {
        return level.dimension().equals(SpaceDimensions.EVE) ? SolarSystem.body("eve") : body;
    }
}
