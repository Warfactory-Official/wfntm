package com.wf.wfntm.turret;

import com.wf.wfntm.WfNtm;
import com.wf.wfntm.turret.client.NtmBeams;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** One NTM turret beam shot: drawn client-side for its kind's lifetime. */
public record NtmBeamPacket(Vec3 from, Vec3 to, byte kind) implements CustomPacketPayload {

    public static final byte TAU = 0;
    public static final byte MASER = 1;

    public static final Type<NtmBeamPacket> TYPE = new Type<>(NtmTurrets.rl("beam"));
    public static final StreamCodec<FriendlyByteBuf, NtmBeamPacket> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVec3(p.from);
                buf.writeVec3(p.to);
                buf.writeByte(p.kind);
            },
            buf -> new NtmBeamPacket(buf.readVec3(), buf.readVec3(), buf.readByte()));

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(WfNtm.MOD_ID).optional().playToClient(TYPE, CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> NtmBeams.add(p.from, p.to, p.kind)));
    }

    static void send(ServerLevel level, Entity at, Vec3 from, Vec3 to, byte kind) {
        PacketDistributor.sendToPlayersTrackingEntity(at, new NtmBeamPacket(from, to, kind));
    }

    @Override
    public Type<NtmBeamPacket> type() {
        return TYPE;
    }
}
