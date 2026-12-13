package com.wf.wfntm.gun;

import com.wf.ahf.lagcomp.EntityHistory;
import com.wf.ahf.lagcomp.RttProbe;
import com.wf.ahf.lagcomp.Snapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;

/**
 * NTM's own traces (tau beam, gluon beam) against targets where the shooter saw them, as MineAssault's rounds are:
 * for the trace, every living thing near the shooter wears its bounding box from AHF's history at the shooter's view
 * tick (clamped to their ping). NTM's candidate search, clip and hit point then all see the rewound box; positions,
 * damage and knockback stay live. Boxes are restored before returning.
 */
public final class NtmLagComp {
    /** Rewound boxes for things within this many blocks of the shooter (the gluon reaches 50). */
    private static final double REACH = 64;

    private NtmLagComp() {
    }

    public static <T> T during(ServerPlayer shooter, long viewTick, Supplier<T> trace) {
        long now = EntityHistory.broadcastTick(shooter.serverLevel());
        long tick = RttProbe.boundViewTick(shooter, viewTick, now);
        if (tick >= now) {
            return trace.get();
        }
        List<Entity> moved = new ArrayList<>();
        List<AABB> live = new ArrayList<>();
        // shortcut: entities stay in their live section; a rewind past a section edge (> 2 blocks) can drop a candidate
        for (Entity e : shooter.level().getEntities(shooter, shooter.getBoundingBox().inflate(REACH),
                e -> e instanceof LivingEntity && !shooter.isPassengerOfSameVehicle(e))) {
            Snapshot s = EntityHistory.snapshot(e, tick);
            if (s != null && !s.box().equals(e.getBoundingBox())) {
                moved.add(e);
                live.add(e.getBoundingBox());
                e.setBoundingBox(s.box());
            }
        }
        try {
            return trace.get();
        } finally {
            for (int i = 0; i < moved.size(); i++) {
                moved.get(i).setBoundingBox(live.get(i));
            }
        }
    }
}
