package com.wf.wfntm.radar;

import com.hbm.api.entity.IRadarDetectableNT;
import com.hbm.api.entity.RadarEntry;
import com.hbm.tileentity.machine.TileEntityMachineRadarNT;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;

/**
 * CombinedAssault vehicles and UAVs on NTM's radar. They follow its "players" switch, and like everything else must
 * be more than NTM's radar buffer (30) above the dish, so in practice it is aircraft that show.
 */
public final class NtmRadarVehicles {
    private NtmRadarVehicles() {
    }

    public static void init() {
        TileEntityMachineRadarNT.classes.add(AbstractVehicle.class);
        TileEntityMachineRadarNT.converters.add(scan -> {
            if (!(scan.entity() instanceof AbstractVehicle v) || !scan.params().scanPlayers || v.isDestroyed()) {
                return null;
            }
            return new RadarEntry(v.getDisplayName().getString(), IRadarDetectableNT.PLAYER, v.getBlockX(),
                    v.getBlockY(), v.getBlockZ(), RadarEntry.dimOf(v), v.getId(), true);
        });
    }
}
