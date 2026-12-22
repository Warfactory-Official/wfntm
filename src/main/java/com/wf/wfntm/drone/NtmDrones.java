package com.wf.wfntm.drone;

import com.hbm.entity.item.EntityDroneBase;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.cam.api.CameraFeed;
import com.wf.wflib.cam.api.CameraSource;
import com.wf.wflib.cam.api.CameraSources;
import com.wf.wflib.cam.api.CameraSpec;
import com.wf.wflib.drone.api.DroneTracker;
import com.wf.wflib.drone.api.PdaDrones;
import com.wf.wflib.drone.api.RemoteBody;
import com.wf.wflib.pda.api.Pda;
import com.wf.wflib.recon.api.ReconOwners;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.Locale;
import java.util.function.Supplier;

/** NTM's patrol and courier drones in the PDA's Drones app: link by sneak-use, then camera, manual flight, orders. */
public final class NtmDrones {
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, WfNtm.MOD_ID);
    private static final Supplier<AttachmentType<NtmDroneBody>> BODY = ATTACHMENTS.register("drone", () ->
            AttachmentType.builder(holder -> new NtmDroneBody((EntityDroneBase) holder))
                    .serialize(new IAttachmentSerializer<CompoundTag, NtmDroneBody>() {
                        @Override
                        public NtmDroneBody read(IAttachmentHolder holder, CompoundTag tag, HolderLookup.Provider p) {
                            return new NtmDroneBody((EntityDroneBase) holder).load(tag);
                        }

                        @Override
                        public CompoundTag write(NtmDroneBody body, HolderLookup.Provider p) {
                            return body.save();
                        }
                    }).build());

    private NtmDrones() {
    }

    public static void init(IEventBus modBus) {
        ATTACHMENTS.register(modBus);
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_drone");
        RemoteBody.PROVIDERS.register(id, 0, e -> e instanceof EntityDroneBase d ? body(d) : null);
        CameraSources.PROVIDERS.register(id, 0, e -> e instanceof EntityDroneBase d ? new Camera(d) : null);
        NeoForge.EVENT_BUS.addListener(NtmDrones::onJoin);
        NeoForge.EVENT_BUS.addListener(NtmDrones::onLeave);
        NeoForge.EVENT_BUS.addListener(NtmDrones::onTick);
        NeoForge.EVENT_BUS.addListener(NtmDrones::onInteract);
    }

    public static NtmDroneBody body(EntityDroneBase drone) {
        return drone.getData(BODY);
    }

    private static void onJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityDroneBase drone) {
            DroneTracker.track(body(drone));
        }
    }

    private static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityDroneBase drone) {
            NtmDroneBody body = body(drone);
            body.release();
            DroneTracker.untrack(body);
        }
    }

    private static void onTick(EntityTickEvent.Pre event) {
        if (!event.getEntity().level().isClientSide() && event.getEntity() instanceof EntityDroneBase drone
                && body(drone).tick()) {
            event.setCanceled(true);
        }
    }

    /** Sneak + use a held PDA on a drone links it, and claims an unclaimed one for the linker's side. */
    private static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getTarget() instanceof EntityDroneBase drone) || !event.getEntity().isShiftKeyDown()
                || !Pda.is(event.getItemStack())) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide()));
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        NtmDroneBody body = body(drone);
        String result = "foreign";
        if (PdaDrones.sideMay(player, body)) {
            result = PdaDrones.link(event.getItemStack(), drone.getUUID()).name().toLowerCase(Locale.ROOT);
            if (body.getTeamId() == null) {
                body.setTeamId(ReconOwners.owningEntity(player));
            }
        }
        player.displayClientMessage(Component.translatable("wflib.pda.link." + result), true);
    }

    private record Camera(EntityDroneBase drone) implements CameraSource {
        @Override
        public Vec3 eye() {
            return drone.position().add(0, 0.25, 0);
        }

        @Override
        public CameraSpec spec() {
            return CameraSpec.STANDARD;
        }

        @Override
        public float restYaw() {
            return drone.getYRot();
        }

        @Override
        public float restPitch() {
            return 0;
        }

        @Override
        public float battery() {
            return 1;
        }

        @Override
        public float speed() {
            return (float) drone.getDeltaMovement().length() * 20;
        }

        @Override
        public void bill(int fe, int ticks) {
        }

        @Override
        public byte kind() {
            return CameraFeed.DRONE;
        }
    }
}
