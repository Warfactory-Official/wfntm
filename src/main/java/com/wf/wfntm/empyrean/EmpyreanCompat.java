package com.wf.wfntm.empyrean;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;


/** Only loaded when Empyrean is installed ({@link NtmCoverage#EMPYREAN}). */
public final class EmpyreanCompat {

    private EmpyreanCompat() {
    }

    public static void init(IEventBus modBus) {
        NtmEnvironment.init();
        NtmOrbits.init();
        if (ModList.get().isLoaded("ntmspace")) {
            PlanetCompat.init(modBus, FMLEnvironment.dist.isClient());
        }
    }
}
