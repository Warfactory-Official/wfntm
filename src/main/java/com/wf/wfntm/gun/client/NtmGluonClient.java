package com.wf.wfntm.gun.client;

import com.hbm.items.weapon.sedna.impl.ItemGunEgon;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.fx.client.GunFx;
import com.wf.mineassault.fx.client.MuzzleFx;
import com.wf.wfntm.gun.NtmGluon;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** The MineAssault gluon gun is an NTM external gluon gun: NTM's client renders its beam, sounds and backpack. */
public final class NtmGluonClient {
    /** Beam starts this far down the bore from the muzzle: inside the barrel, which hides its start cap. */
    private static final double BEAM_SET_BACK = 0.3;

    private NtmGluonClient() {
    }

    public static void init() {
        ItemGunEgon.EXTERNAL.register(new ItemGunEgon.External() {
            @Override
            public boolean is(ItemStack stack) {
                return NtmGluon.is(stack);
            }

            @Override
            public boolean localFiring(Player player) {
                // MA's own decision (trigger, gates, ammo): NTM draws the beam only while the server burns with it
                return Minecraft.getInstance().screen == null && GunFx.isHeldFiring(player);
            }

            @Override
            public Vec3 muzzle(Player player, float partial) {
                return player.getMainHandItem().getItem() instanceof GunItem g
                        ? MuzzleFx.drawnMuzzle(player, g.def(), partial, BEAM_SET_BACK) : null;
            }
        });
    }
}
