package com.wf.wfntm.gun;

import com.hbm.items.weapon.sedna.impl.ItemGunEgon;
import com.mojang.serialization.Codec;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.pack.api.feature.Features;
import com.wf.mineassault.pack.api.feature.GunFeature;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.wfntm.WfNtm;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Feature {@code wfntm:gluon}: the MineAssault gluon gun's held beam is NTM's own. Each firing tick runs
 * {@link ItemGunEgon#beamTick} (wobbling trace, burn) and raises NTM's firing flag on the stack, so NTM's client draws
 * its beam, burn trails, sounds and backpack ({@code NtmGluonClient} makes the gun an NTM external gluon gun).
 */
public final class NtmGluon {
    public static final ResourceLocation GUN = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "gun_egon");
    private static final Map<UUID, Long> LAST_TICK = new ConcurrentHashMap<>();

    private NtmGluon() {
    }

    public static boolean is(ItemStack stack) {
        return stack.getItem() instanceof GunItem g && g.def().id().equals(GUN);
    }

    public static void init() {
        Features.REGISTRY.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "gluon"), new GunFeature<Unit>() {
            @Override
            public Codec<Unit> codec() {
                return Codec.unit(Unit.INSTANCE);
            }

            @Override
            public Set<Target> targets() {
                return Set.of(Target.GUN);
            }

            @Override
            public boolean drawsHeld() {
                return true;
            }

            @Override
            public boolean held(ServerPlayer p, ItemStack gun, GunDef def, Unit config, Vec3 origin, Vec3 dir,
                                long viewTick) {
                if (!ItemGunEgon.getIsFiring(gun)) {
                    ItemGunEgon.setIsFiring(gun, true);
                }
                LAST_TICK.put(p.getUUID(), p.level().getGameTime());
                NtmLagComp.during(p, viewTick, () -> ItemGunEgon.beamTick(p.serverLevel(), p));
                return true;
            }
        });
        // MA only ticks a held delivery while it fires: the flag drops the first tick it did not.
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post e) -> {
            if (!(e.getEntity() instanceof ServerPlayer p)) {
                return;
            }
            ItemStack held = p.getMainHandItem();
            Long last = LAST_TICK.get(p.getUUID());
            if (is(held) && ItemGunEgon.getIsFiring(held) && (last == null || last < p.level().getGameTime() - 1)) {
                ItemGunEgon.setIsFiring(held, false);
                LAST_TICK.remove(p.getUUID());
            }
        });
    }
}
