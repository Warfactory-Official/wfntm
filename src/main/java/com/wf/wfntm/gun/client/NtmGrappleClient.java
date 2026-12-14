package com.wf.wfntm.gun.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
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

    private static final double ROPE_HALF = 0.018;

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

    private static void ribbon(VertexConsumer out, Matrix4f m, Vec3 a, Vec3 b, Vec3 w) {
        quad(out, m, a.add(w), a.subtract(w), b.subtract(w), b.add(w));
    }

    private static void quad(VertexConsumer out, Matrix4f m, Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3) {
        for (Vec3 p : new Vec3[]{p0, p1, p2, p3}) {
            out.addVertex(m, (float) p.x, (float) p.y, (float) p.z).setColor(0x3A, 0x3D, 0x42, 0xFF);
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
        VertexConsumer out = buffers.getBuffer(RenderType.debugFilledBox());
        Matrix4f m = pose.last().pose();
        for (Map.Entry<Integer, Vec3> en : ROPES.entrySet()) {
            Entity holder = mc.level.getEntity(en.getKey());
            Vec3 hand = holder.getPosition(pt).add(0, holder.getEyeHeight() - 0.35, 0).add(holder.getLookAngle().scale(0.5));
            Vec3 a = hand.subtract(cam), b = en.getValue().subtract(cam);
            Vec3 d = b.subtract(a);
            if (d.lengthSqr() < 1.0e-6) {
                continue;
            }
            // two crossed ribbons, so the cord has a body from any angle; dark grey, slightly lighter along the top
            Vec3 w1 = d.cross(a.add(b).scale(0.5));
            w1 = w1.lengthSqr() < 1.0e-9 ? d.cross(new Vec3(0, 1, 0)) : w1;
            w1 = w1.normalize().scale(ROPE_HALF);
            Vec3 w2 = d.cross(w1).normalize().scale(ROPE_HALF);
            ribbon(out, m, a, b, w1);
            ribbon(out, m, a, b, w2);
        }
        buffers.endBatch(RenderType.debugFilledBox());
    }
}
