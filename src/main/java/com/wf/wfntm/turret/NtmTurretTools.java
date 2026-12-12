package com.wf.wfntm.turret;

import com.hbm.items.ModAmmoItems;
import com.hbm.items.ModDataComponents;
import com.hbm.items.ModToolItems;
import com.hbm.sound.ModSounds;
import com.wf.combinedassault.firecontrol.FireControl;
import com.wf.combinedassault.vehicle.lock.VehicleLock;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.UUID;

/**
 * NTM turret tools on the turret entity (sneak: WFLib probe passes the use through): sneak-use
 * {@code turret_mob_filter} -> {@link NtmTurretMenu#FILTER};
 * sneak-use {@code designator_arty_range} on Greg / HIMARS links (NTM component = turret block pos for its tooltip, custom data =
 * entity), use in air -> aimed block queued (NTM {@code enqueueTarget}).
 */
final class NtmTurretTools {

    /** NTM {@code ItemDesignatorArtyRange.REACH}. */
    private static final double REACH = 500D;
    private static final String LINK = "WfntmTurret";

    private NtmTurretTools() {
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener(PlayerInteractEvent.EntityInteract.class, NtmTurretTools::onEntity);
        NeoForge.EVENT_BUS.addListener(PlayerInteractEvent.RightClickItem.class, NtmTurretTools::onItem);
    }

    private static void onEntity(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getTarget() instanceof NtmTurret turret)) {
            return;
        }
        Player player = event.getEntity();
        ItemStack stack = event.getItemStack();
        FireControl fc = turret.station();
        if (stack.is(ModToolItems.turret_mob_filter.get()) && player.isShiftKeyDown() && fc != null) {
            if (player instanceof ServerPlayer sp && VehicleLock.check(turret, sp)) {
                sp.openMenu(new SimpleMenuProvider((id, inventory, p) -> new NtmTurretMenu(id, inventory, turret, true),
                        turret.getDisplayName()), buf -> buf.writeVarInt(turret.getId()));
            }
            done(event);
        } else if (stack.is(ModAmmoItems.designator_arty_range.get()) && player.isShiftKeyDown() && fc != null
                && fc.modes().contains(FireControl.Mode.QUEUE)) {
            if (!player.level().isClientSide()) {
                ModDataComponents.ARTY_DESIGNATOR_TARGET.set(stack, turret.blockPosition().asLong());
                CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
                tag.putUUID(LINK, turret.getUUID());
                stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                sound(player, ModSounds.TECH_BLEEP.get());
            }
            done(event);
        }
    }

    private static void onItem(PlayerInteractEvent.RightClickItem event) {
        ItemStack stack = event.getItemStack();
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!stack.is(ModAmmoItems.designator_arty_range.get()) || !tag.hasUUID(LINK)) {
            return;
        }
        Player player = event.getEntity();
        if (player.level() instanceof ServerLevel level && level.getEntity(tag.getUUID(LINK)) instanceof NtmTurret turret
                && turret.station() != null && turret.mayCommand(player)) {
            HitResult hit = player.pick(REACH, 1.0F, false);
            if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK
                    && turret.station().enqueue(Vec3.atCenterOf(block.getBlockPos()))) {
                sound(player, ModSounds.TECH_BOOP.get());
            }
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    /** Linked turret of a designator; null => unlinked. */
    static UUID link(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.hasUUID(LINK) ? tag.getUUID(LINK) : null;
    }

    private static void done(PlayerInteractEvent.EntityInteract event) {
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    private static void sound(Player player, SoundEvent sound) {
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), sound, SoundSource.PLAYERS, 1.0F,
                1.0F);
    }
}
