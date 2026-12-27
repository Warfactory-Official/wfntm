package com.wf.wfntm.mixin;

import com.hbm.client.render.TorexRenderState;
import com.hbm.client.render.TorexRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.wfntm.balefire.client.NtmBalefireClient;
import dev.golem.core.render.CameraInfo;
import dev.golem.core.render.SubmitSink;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NTM's puffs write depth and cut square holes into the fireball: a balefire cloud is drawn together with it instead. */
@Mixin(value = TorexRenderer.class, remap = false)
public abstract class BalefireCloudMixin {
    @Inject(method = "submitUndeclared(Lcom/hbm/client/render/TorexRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;"
            + "Ldev/golem/core/render/SubmitSink;Ldev/golem/core/render/CameraInfo;)V", at = @At("HEAD"), cancellable = true)
    private void wfntm$balefire(TorexRenderState state, PoseStack pose, SubmitSink sink, CameraInfo camera, CallbackInfo ci) {
        if (state.torex != null && NtmBalefireClient.takeOver(state.torex)) {
            ci.cancel();
        }
    }
}
