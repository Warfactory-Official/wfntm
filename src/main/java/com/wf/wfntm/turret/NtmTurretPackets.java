package com.wf.wfntm.turret;

import com.wf.wfntm.WfNtm;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** {@link NtmTurretMenu} settings: state S2C, edits C2S, addressed by container id. */
final class NtmTurretPackets {

    private NtmTurretPackets() {
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(WfNtm.MOD_ID).playToServer(Edit.TYPE, Edit.CODEC, Edit::handle)
                .playToClient(State.TYPE, State.CODEC, State::handle);
    }

    record Edit(int containerId, CompoundTag edit) implements CustomPacketPayload {
        static final Type<Edit> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "turret_edit"));
        static final StreamCodec<RegistryFriendlyByteBuf, Edit> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Edit::containerId, ByteBufCodecs.COMPOUND_TAG, Edit::edit, Edit::new);

        @Override
        public Type<Edit> type() {
            return TYPE;
        }

        void handle(IPayloadContext ctx) {
            if (ctx.player() instanceof ServerPlayer sp && sp.containerMenu instanceof NtmTurretMenu menu
                    && menu.containerId == containerId) {
                menu.edit(sp, edit);
            }
        }
    }

    record State(int containerId, CompoundTag state) implements CustomPacketPayload {
        static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "turret_state"));
        static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, State::containerId, ByteBufCodecs.COMPOUND_TAG, State::state, State::new);

        @Override
        public Type<State> type() {
            return TYPE;
        }

        void handle(IPayloadContext ctx) {
            if (ctx.player().containerMenu instanceof NtmTurretMenu menu && menu.containerId == containerId) {
                menu.receive(state);
            }
        }
    }
}
