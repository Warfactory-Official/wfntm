package com.wf.wfntm.mixin.ntmspace;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.golem.core.render.Sky;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** What NTM: Space draws its sky with; Golem Core makes one only for vanilla's sky. */
@Mixin(value = Sky.class, remap = false)
public interface GolemSkyInvoker {
    @Invoker("<init>")
    static Sky wfntm$create(ClientLevel level, PoseStack pose, float partialTick, float celestialAngle, int moonPhase) {
        throw new AssertionError();
    }
}
