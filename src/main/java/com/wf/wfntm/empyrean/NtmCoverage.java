package com.wf.wfntm.empyrean;

import com.hbm.saveddata.satellites.Satellite;
import com.hbm.saveddata.satellites.SatelliteASAT;
import net.neoforged.fml.ModList;

import java.util.Set;

/**
 * Whether an NTM satellite can act on a spot: with Empyrean it must be over that spot's horizon. Always yes without
 * Empyrean; safe to call either way.
 */
public final class NtmCoverage {
    public static final boolean EMPYREAN = ModList.get().isLoaded("spacemod");
    /** What a satellite answers to a command it could not carry out. */
    public static final String NO_SIGNAL = "NO_SIGNAL";

    // the commands that act on or look at the ground; the rest is housekeeping or reads what already came down
    private static final Set<String> GROUND = Set.of("fire", "survey", "spotplayers", "findplayer", "getsmog",
            "targetloaded");

    private NtmCoverage() {
    }

    public static boolean blocks(Satellite sat, String verb, int x, int z) {
        // an ASAT fires at other satellites, not the ground
        return GROUND.contains(verb) && !(sat instanceof SatelliteASAT) && !inView(sat, x, z);
    }

    public static boolean inView(Satellite sat, int x, int z) {
        return !EMPYREAN || NtmOrbits.inView(sat, x, z);
    }
}
