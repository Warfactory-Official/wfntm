package com.wf.wfntm.radar;

import com.hbm.api.entity.RadarEntry;
import com.hbm.tileentity.machine.TileEntityMachineRadarNT;
import com.hbm.util.LockTargets;
import com.wf.wfntm.empyrean.NtmSeams;
import com.wf.wflib.pda.api.Pda;
import com.wf.wflib.pda.api.PdaContent;
import com.wf.wflib.recon.api.PdaRadarSource;
import com.wf.wfntm.WfNtm;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * NTM radars in the PDA Radar app. Sneak-use the PDA on a radar to link or unlink it (standing at it is the access, as
 * with NTM's radar linker); the app then lists what that radar lists, while it is powered and loaded.
 */
public final class NtmPdaRadar implements PdaRadarSource {
    static final int MAX_LINKS = 8;
    private static final String KEY = "wfntm_radars";

    NtmPdaRadar() {
    }

    public static void init() {
        PdaRadarSource.SOURCES.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm"), 0,
                new NtmPdaRadar());
        NeoForge.EVENT_BUS.addListener(NtmPdaRadar::onUseBlock);
    }

    static void onUseBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getEntity().isShiftKeyDown() || !event.getItemStack().is(PdaContent.PDA.get())
                || !(LockTargets.coreAt(event.getLevel(), event.getPos()) instanceof TileEntityMachineRadarNT radar)) {
            return;
        }
        // cancelled on both sides, or the client goes on to open the PDA
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide()));
        // a held button repeats every few ticks and would toggle the link straight back
        if (event.getEntity() instanceof ServerPlayer player
                && !player.getCooldowns().isOnCooldown(PdaContent.PDA.get())) {
            player.getCooldowns().addCooldown(PdaContent.PDA.get(), 10);
            player.displayClientMessage(toggle(event.getItemStack(),
                    GlobalPos.of(event.getLevel().dimension(), radar.getBlockPos())), true);
        }
    }

    static Component toggle(ItemStack pda, GlobalPos radar) {
        List<GlobalPos> links = new ArrayList<>(links(pda));
        String at = radar.pos().getX() + " " + radar.pos().getY() + " " + radar.pos().getZ();
        boolean removed = links.remove(radar);
        if (!removed) {
            if (links.size() >= MAX_LINKS) {
                return Component.translatable("wfntm.pda.radar.full", MAX_LINKS);
            }
            links.add(radar);
        }
        CustomData.update(DataComponents.CUSTOM_DATA, pda, tag -> tag.put(KEY,
                GlobalPos.CODEC.listOf().encodeStart(NbtOps.INSTANCE, links).getOrThrow()));
        return Component.translatable(removed ? "wfntm.pda.radar.unlinked" : "wfntm.pda.radar.linked", at);
    }

    static List<GlobalPos> links(ItemStack pda) {
        CustomData data = pda.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        return data.contains(KEY) ? GlobalPos.CODEC.listOf().parse(NbtOps.INSTANCE, data.copyTag().get(KEY))
                .result().orElse(List.of()) : List.of();
    }

    @Override
    public List<Contact> contacts(ServerPlayer player) {
        // one contact per target, however many linked radars see it
        Map<Integer, Contact> out = new LinkedHashMap<>();
        for (GlobalPos link : links(Pda.carriedStack(player))) {
            BlockPos pos = link.pos();
            if (!link.dimension().equals(player.level().dimension()) || !player.level().isLoaded(pos)
                    || !(player.level().getBlockEntity(pos) instanceof TileEntityMachineRadarNT radar)) {
                continue;
            }
            for (RadarEntry e : radar.entries) {
                // the PDA map is drawn around the player: over a cube planet's edge, where the contact is from there
                double[] at = NtmSeams.seen(player.level(), player.getX(), player.getZ(), e.posX, e.posZ);
                out.putIfAbsent(e.entityID, new Contact(e.unlocalizedName, (int) Math.floor(at[0]), e.posY,
                        (int) Math.floor(at[1])));
            }
        }
        return List.copyOf(out.values());
    }
}
