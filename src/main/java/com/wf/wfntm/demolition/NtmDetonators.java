package com.wf.wfntm.demolition;

import com.hbm.api.event.HbmEvents;
import com.hbm.interfaces.IBomb;
import com.hbm.interfaces.IBomb.BombReturnCode;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.demolition.api.IDetonatable;
import com.wf.wflib.demolition.api.IDetonatableEntity;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

/** WFLib detonators fire NTM bombs; NTM detonators fire WFLib charges and the WFLib mines on the bound block. */
public final class NtmDetonators {

    private NtmDetonators() {
    }

    public static void init() {
        IDetonatable.RESOLVERS.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_bombs"), 0,
                state -> state.getBlock() instanceof IBomb bomb
                        ? (level, pos, s, detonator) -> HbmEvents.detonate(bomb, level, pos, detonator) : null);
        IBomb.RESOLVE.register((level, pos, state) -> {
            if (!(level instanceof ServerLevel server)) {
                return null;
            }
            IDetonatable charge = IDetonatable.of(state);
            if (charge != null) {
                return (l, p, detonator) -> {
                    charge.detonate(server, p, l.getBlockState(p), detonator instanceof Player player ? player : null);
                    return BombReturnCode.DETONATED;
                };
            }
            List<Entity> mines = server.getEntities((Entity) null, new AABB(pos).expandTowards(0D, 1D, 0D),
                    e -> e instanceof IDetonatableEntity);
            if (mines.isEmpty()) {
                return null;
            }
            return (l, p, detonator) -> {
                boolean fired = false;
                for (Entity mine : mines) {
                    fired |= IDetonatableEntity.tryDetonate(server, mine.getUUID(),
                            detonator instanceof Player player ? player : null);
                }
                return fired ? BombReturnCode.DETONATED : BombReturnCode.ERROR_NO_BOMB;
            };
        });
    }
}
