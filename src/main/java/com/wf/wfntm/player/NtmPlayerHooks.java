package com.wf.wfntm.player;

import com.hbm.items.weapon.sedna.ItemGunBaseNT;
import com.hbm.items.weapon.sedna.factory.ConfettiUtil;
import com.wf.mineassault.gun.Gates;
import com.wf.wflib.core.api.WFSystems;
import net.minecraft.world.entity.player.Player;

/** NTM guns obey the WF fire gate (downed, hands out, exo lock); WFLib ragdolls replace NTM player gibs. */
public final class NtmPlayerHooks {

    private NtmPlayerHooks() {
    }

    public static void init() {
        ItemGunBaseNT.FIRE_PERMISSION.register((entity, stack) -> !(entity instanceof Player p) || !Gates.blocked(p));
        ConfettiUtil.CONFETTI.register((entity, kind) -> !(entity instanceof Player) || !WFSystems.enabled("ragdoll"));
    }
}
