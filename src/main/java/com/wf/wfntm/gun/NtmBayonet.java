package com.wf.wfntm.gun;

import com.hbm.items.weapon.sedna.factory.XFactory762mm;
import com.hbm.sound.ModSounds;
import com.hbm.util.EntityDamageUtil;
import com.mojang.serialization.Codec;
import com.wf.mineassault.gun.Guns;
import com.wf.mineassault.gun.Gates;
import com.wf.mineassault.gun.Mount;
import com.wf.mineassault.pack.api.feature.Features;
import com.wf.mineassault.pack.api.feature.GunFeature;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.mineassault.pack.def.Slot;
import com.wf.wfntm.WfNtm;
import dev.golem.core.world.Compat;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** NTM's bayonet stabs halfway through a 30-tick alternate-fire action. */
public final class NtmBayonet {
    private static final Map<ServerPlayer, Pending> PENDING = new WeakHashMap<>();
    private record Pending(ItemStack gun, ResourceLocation part, long hitAt, long endsAt, boolean hit) { }

    private NtmBayonet() { }

    public static void init() {
        Gates.OTHERS.register(id("bayonet"), 0, p -> p instanceof ServerPlayer server && busy(server));
        Features.REGISTRY.register(id("bayonet"), new GunFeature<Unit>() {
            @Override public Codec<Unit> codec() { return Codec.unit(Unit.INSTANCE); }
            @Override public Set<Target> targets() { return Set.of(Target.GUN); }
            @Override public void alt(ServerPlayer p, ItemStack gun, GunDef def, Unit config) {
                ResourceLocation part = part(gun);
                long now = p.level().getGameTime();
                Pending old = PENDING.get(p);
                if (part == null || old != null && now < old.endsAt()) return;
                PENDING.put(p, new Pending(gun, part, now + 15, now + 30, false));
                p.swing(InteractionHand.MAIN_HAND, true);
            }
        });
        NeoForge.EVENT_BUS.addListener(NtmBayonet::tick);
    }

    private static boolean busy(ServerPlayer player) {
        Pending pending = PENDING.get(player);
        return pending != null && player.level().getGameTime() < pending.endsAt();
    }

    private static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        tickPlayer(p);
    }

    static void tickPlayer(ServerPlayer p) {
        Pending action = PENDING.get(p);
        if (action == null) return;
        long now = p.level().getGameTime();
        if (!p.isAlive() || p.getMainHandItem() != action.gun() || !action.part().equals(part(action.gun()))
                || now >= action.endsAt()) {
            PENDING.remove(p);
            return;
        }
        if (!action.hit() && now >= action.hitAt()) {
            PENDING.put(p, new Pending(action.gun(), action.part(), action.hitAt(), action.endsAt(), true));
            stab(p, action.part());
        }
    }

    private static ResourceLocation part(ItemStack gun) {
        Mount mount = Guns.state(gun).attachments().get(Slot.BARREL);
        if (mount == null) return null;
        ResourceLocation id = mount.def().id();
        return id.equals(id("mas36_bayonet")) || id.equals(id("carbine_bayonet")) ? id : null;
    }

    private static void stab(ServerPlayer player, ResourceLocation part) {
        var hit = EntityDamageUtil.getMouseOver(player, 3D, 0.3D);
        if (hit instanceof EntityHitResult entityHit) {
            var victim = entityHit.getEntity();
            float damage = part.equals(id("mas36_bayonet")) ? XFactory762mm.GUN_SOUTH_STAR_BAYONET_DAMAGE.get()
                    : XFactory762mm.GUN_CARBINE_BAYONET_DAMAGE.get();
            Compat.hurt(victim, player.serverLevel(), player.damageSources().playerAttack(player), damage);
            victim.setDeltaMovement(victim.getDeltaMovement().multiply(2D, 1D, 2D));
            player.level().playSound(null, victim.getX(), victim.getY(), victim.getZ(), ModSounds.GUN_STAB.get(),
                    SoundSource.PLAYERS, 1F, 0.9F + player.getRandom().nextFloat() * 0.2F);
        } else if (hit instanceof BlockHitResult block && block.getType() != net.minecraft.world.phys.HitResult.Type.MISS) {
            var sound = player.level().getBlockState(block.getBlockPos()).getSoundType().getStepSound();
            player.level().playSound(null, block.getLocation().x, block.getLocation().y, block.getLocation().z,
                    sound, SoundSource.BLOCKS, 2F, 0.9F + player.getRandom().nextFloat() * 0.2F);
        }
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path); }
}
