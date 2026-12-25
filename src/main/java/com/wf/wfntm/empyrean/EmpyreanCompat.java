package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.planet.PlanetEvent;
import com.hbm.entity.mob.EntityUFO;
import com.hbm.entity.mob.EntityUFOBase;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.common.NeoForge;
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
        // where a flying mob is headed crosses an edge with it
        NeoForge.EVENT_BUS.addListener((PlanetEvent.EntityCrossed event) -> {
            if (event.entity() instanceof EntityUFOBase ufo) {
                double[] to = event.map().apply(ufo.getWaypointX(), ufo.getWaypointZ());
                ufo.setWaypoint(Mth.floor(to[0]), ufo.getWaypointY(), Mth.floor(to[1]));
            } else if (event.entity() instanceof EntityUFO ufo) {
                double[] to = event.map().apply(ufo.getWaypointX(), ufo.getWaypointZ());
                ufo.setWaypoint(Mth.floor(to[0]), ufo.getWaypointY(), Mth.floor(to[1]));
            }
        });
        if (ModList.get().isLoaded("ntmspace")) {
            PlanetCompat.init(modBus, FMLEnvironment.dist.isClient());
        }
    }
}
