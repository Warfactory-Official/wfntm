package com.wf.wfntm.mixin.universalmodcore;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/** Mods may subscribe while the client tick runs through the subscribers, which crashes a plain set. */
@Mixin(targets = "cam72cam.mod.event.Event", remap = false)
abstract class EventListsMixin {
    @Shadow @Final @Mutable
    Set<Runnable> pre;
    @Shadow @Final @Mutable
    Set<Object> callbacks;
    @Shadow @Final @Mutable
    Set<Runnable> post;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void wfntm$safeLists(CallbackInfo ci) {
        pre = new CopyOnWriteArraySet<>();
        callbacks = new CopyOnWriteArraySet<>();
        post = new CopyOnWriteArraySet<>();
    }
}
