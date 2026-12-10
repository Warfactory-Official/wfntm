package com.wf.wfntm.missile.client;

import com.hbm.client.render.entity.MissilePronter;
import com.hbm.handler.MissileStruct;
import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.wfntm.missile.NtmMissiles;
import com.wf.wflib.missile.api.MissileEntity;
import com.wf.wflib.round.api.client.RoundRenderer;
import com.wf.wflib.round.api.client.RoundRenderers;
import dev.golem.core.render.RecordingSubmitSink;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** NTM custom missile drawn from its parts ({@link MissilePronter}), nose along the WFLib heading. Render thread. */
public final class CustomMissileLook implements RoundRenderer {

    private final MissilePronter pronter = new MissilePronter();
    private final RecordingSubmitSink sink = new RecordingSubmitSink();
    /** Look data -> decoded parts. */
    private final Map<CompoundTag, MissileStruct> structs = new WeakHashMap<>();

    public static void init() {
        RoundRenderers.register(NtmMissiles.CUSTOM_LOOK, new CustomMissileLook());
    }

    @Override
    public void render(MissileEntity missile, float partialTick, PoseStack pose, MultiBufferSource buffers, int light,
                       Vec3 nose) {
        CompoundTag data = missile.getLookData();
        MissileStruct struct = structs.computeIfAbsent(data, tag -> MissileStruct.CODEC
                .parse(NbtOps.INSTANCE, tag.get(NtmMissiles.STRUCT)).result().orElse(MissileStruct.EMPTY));
        pose.pushPose();
        pose.mulPose(new Quaternionf().rotationTo(0F, 1F, 0F, (float) nose.x, (float) nose.y, (float) nose.z));
        pronter.pront(struct, pose, sink, light);
        pose.popPose();
        sink.flush(buffers, missile.level());
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, Vec3 nose, boolean burning) {
        throw new UnsupportedOperationException("custom missile look needs its missile");
    }
}
