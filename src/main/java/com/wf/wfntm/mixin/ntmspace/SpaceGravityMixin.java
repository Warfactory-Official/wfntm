package com.wf.wfntm.mixin.ntmspace;

import com.ntmspace.world.SpaceEnvironment;
import com.wf.wfntm.empyrean.NtmEnvironment;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** On a planet both mods know the pull is Empyrean's, which fades with height; Space's softer falls stay. */
@Mixin(value = SpaceEnvironment.class, remap = false)
public abstract class SpaceGravityMixin {
    @Inject(method = "apply", at = @At("RETURN"))
    private static void wfntm$gravityOnce(LivingEntity living, float gravity, CallbackInfo ci) {
        AttributeInstance pull = living.getAttribute(Attributes.GRAVITY);
        if (pull != null && NtmEnvironment.owns(living.level())) {
            pull.removeModifier(SpaceEnvironment.BODY);
        }
    }
}
