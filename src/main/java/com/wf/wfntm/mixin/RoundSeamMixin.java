package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.wf.wflib.round.api.Rounds;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * WFLib rounds (shells, rockets, bullets) are no entities, so Empyrean does not carry them over a cube planet's edges.
 * A tick that goes over one is swept in two parts, up to the edge and on from it, and still counts as one: the
 * trajectory is the one the gun was laid for, and nothing by the edge is skipped.
 */
@Mixin(value = Rounds.class, remap = false)
public abstract class RoundSeamMixin {
    @WrapMethod(method = "step(Lnet/minecraft/server/level/ServerLevel;Lcom/wf/wflib/round/api/RoundBatch;I)Z")
    private static boolean wfntm$cross(ServerLevel level, @Coerce Object batch, int i, Operation<Boolean> original) {
        RoundBatchAccessor b = (RoundBatchAccessor) batch;
        if (b.wfntm$rest()[i] >= 0) {
            return original.call(level, batch, i);
        }
        long key = b.wfntm$key()[i];
        float lead = b.wfntm$lead()[i];
        Vec3 from = wfntm$at(b, i);
        Vec3 v = new Vec3(b.wfntm$vx()[i], b.wfntm$vy()[i], b.wfntm$vz()[i]);
        Vec3 to = from.add(v.scale(1 - lead));
        NtmSeams.Over over = NtmSeams.over(level, from, to);
        if (over == null) {
            // fired from past an edge, or its last step ended right on one
            NtmSeams.Over off = NtmSeams.off(level, from);
            if (off != null && NtmSeams.off(level, to) != null) {
                Rounds.deflect(level, key, off.place().apply(from), off.turn().apply(v));
            }
            return original.call(level, batch, i);
        }
        float home = 1 - (float) (over.t() * (1 - lead));
        if (home <= 0 || home >= 1) {
            return original.call(level, batch, i);
        }
        b.wfntm$lead()[i] = home;
        if (!original.call(level, batch, i)) {
            return false;
        }
        if (b.wfntm$lead()[i] == home) {
            // waits for terrain
            b.wfntm$lead()[i] = lead;
            return true;
        }
        if (b.wfntm$rest()[i] >= 0 || b.wfntm$vx()[i] != v.x || b.wfntm$vy()[i] != v.y || b.wfntm$vz()[i] != v.z
                || wfntm$at(b, i).distanceToSqr(from.lerp(to, over.t())) > 1.0E-4) {
            return true;
        }
        Vec3 start = over.place().apply(from);
        Vec3 turned = over.turn().apply(v);
        b.wfntm$x()[i] = start.x;
        b.wfntm$y()[i] = start.y;
        b.wfntm$z()[i] = start.z;
        b.wfntm$vx()[i] = turned.x;
        b.wfntm$vz()[i] = turned.z;
        b.wfntm$lead()[i] = lead;
        b.wfntm$life()[i]++;
        if (!original.call(level, batch, i)) {
            return false;
        }
        // to the clients
        Rounds.deflect(level, key, wfntm$at(b, i), new Vec3(b.wfntm$vx()[i], b.wfntm$vy()[i], b.wfntm$vz()[i]));
        return true;
    }

    @Unique
    private static Vec3 wfntm$at(RoundBatchAccessor b, int i) {
        return new Vec3(b.wfntm$x()[i], b.wfntm$y()[i], b.wfntm$z()[i]);
    }
}
