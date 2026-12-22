package com.wf.wfntm.drone;

import com.wf.wflib.stream.api.DetachedBodyHost;

/** What the mixin adds to NTM's drones: a remote pilot's seat and the link quality shown to them. */
public interface NtmPilotable extends DetachedBodyHost {
    float wfntm$link();

    void wfntm$link(float link);
}
