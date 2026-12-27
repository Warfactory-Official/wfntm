package com.wf.wfntm.drone;

import org.jetbrains.annotations.Nullable;

/** What the mixin adds to NTM's drones: the vehicle that carries one, which then does its flying. */
public interface NtmCarried {
    void wfntm$carry(NtmDroneVehicle vehicle);

    @Nullable
    NtmDroneVehicle wfntm$carrier();
}
