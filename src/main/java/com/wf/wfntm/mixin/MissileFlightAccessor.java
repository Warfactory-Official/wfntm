package com.wf.wfntm.mixin;

import com.wf.wflib.missile.api.MissileFlight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** WFLib sets a missile's cruise altitude only while it is built. */
@Mixin(value = MissileFlight.class, remap = false)
public interface MissileFlightAccessor {
    @Accessor("cruiseAltitude")
    void wfntm$cruiseAltitude(double altitude);
}
