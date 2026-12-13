package com.wf.wfntm.player;

import com.hbm.handler.JetpackHandler;
import com.wf.ahf.hook.AhfHooks;

/** NTM's jetpacks and glider are powered flight to AHF: no walk gait or stance while airborne under them. */
public final class NtmFlight {
    private NtmFlight() {
    }

    public static void init() {
        AhfHooks.addFlying(p -> JetpackHandler.isJetpackActive(p) || JetpackHandler.isHovering(p));
    }
}
