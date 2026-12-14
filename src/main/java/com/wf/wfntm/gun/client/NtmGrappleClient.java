package com.wf.wfntm.gun.client;

import com.hbm.client.render.BeamPronter;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.golem.core.render.RecordingSubmitSink;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

/** The grappling hook's rope: a thin cord from the holder's hand to where the hook stuck, while the server says it is out. */
public final class NtmGrappleClient {
    private static final Map<Integer, Vec3> ROPES = new HashMap<>();
    private static final RecordingSubmitSink SINK = new RecordingSubmitSink();

    private NtmGrappleClient() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(NtmGrappleClient::render);
    }

    public static void set(int player, boolean on, Vec3 anchor) {
        if (on) {
            ROPES.put(player, anchor);
        } else {
            ROPES.remove(player);
        }
    }

    private static void render(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || mc.level == null || ROPES.isEmpty()) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        ROPES.entrySet().removeIf(en -> !(mc.level.getEntity(en.getKey()) instanceof Entity));
        for (Map.Entry<Integer, Vec3> en : ROPES.entrySet()) {
            Entity holder = mc.level.getEntity(en.getKey());
            Vec3 hand = holder.getPosition(pt).add(0, holder.getEyeHeight() - 0.35, 0).add(holder.getLookAngle().scale(0.5));
            Vec3 d = en.getValue().subtract(hand);
            double length = d.length();
            if (length < 1.0e-3) {
                continue;
            }
            pose.pushPose();
            pose.translate(hand.x - cam.x, hand.y - cam.y, hand.z - cam.z);
            pose.mulPose(Axis.YP.rotationDegrees((float) Math.toDegrees(Math.atan2(d.x, d.z)) - 90F));
            pose.mulPose(Axis.ZP.rotationDegrees((float) Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)))));
            // LINE beams are the ones NTM's turrets draw reliably here (SOLID needs faces / thickness set); a taut rope is straight
            BeamPronter.prontBeam(pose, SINK, new Vec3(length, 0, 0), BeamPronter.EnumWaveType.STRAIGHT,
                    BeamPronter.EnumBeamType.LINE, 0, (int) length + 1, 0.1F, 0xA08860, 0x7A6648, 0, 0);
            pose.popPose();
        }
        SINK.flush(buffers, mc.level);
        buffers.endBatch();
    }
}
