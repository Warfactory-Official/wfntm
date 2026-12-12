package com.wf.wfntm.turret.client;

import com.hbm.client.render.BeamPronter;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.wf.wfntm.turret.NtmBeamPacket;
import dev.golem.core.render.RecordingSubmitSink;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.ArrayList;
import java.util.List;

/** NTM RenderTurretTauon / RenderTurretMaxwell beams in world space; skeleton along +X as in the turret frame. */
public final class NtmBeams {

    /** NTM: Tauon beam 3 ticks, Maxwell 5. */
    private static final int[] LIFE = {3, 5};

    private record Beam(Vec3 from, Vec3 to, byte kind, long born) {
    }

    private static final List<Beam> BEAMS = new ArrayList<>();
    private static final RecordingSubmitSink SINK = new RecordingSubmitSink();

    private NtmBeams() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(NtmBeams::render);
    }

    public static void add(Vec3 from, Vec3 to, byte kind) {
        var level = Minecraft.getInstance().level;
        if (level != null) {
            BEAMS.add(new Beam(from, to, kind, level.getGameTime()));
        }
    }

    private static void render(RenderLevelStageEvent event) {
        var mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || mc.level == null || BEAMS.isEmpty()) {
            return;
        }
        long now = mc.level.getGameTime();
        BEAMS.removeIf(b -> now - b.born > LIFE[b.kind]);
        Vec3 cam = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        for (Beam b : BEAMS) {
            Vec3 d = b.to.subtract(b.from);
            double length = d.length();
            if (length < 1.0e-3) {
                continue;
            }
            pose.pushPose();
            pose.translate(b.from.x - cam.x, b.from.y - cam.y, b.from.z - cam.z);
            pose.mulPose(Axis.YP.rotationDegrees((float) Math.toDegrees(Math.atan2(d.x, d.z)) - 90F));
            pose.mulPose(Axis.ZP.rotationDegrees((float) Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)))));
            Vec3 skeleton = new Vec3(length, 0, 0);
            int segments = (int) length + 1;
            if (b.kind == NtmBeamPacket.TAU) {
                // 1.12.2: wave quantised to gameTime / 5
                BeamPronter.prontBeam(pose, SINK, skeleton, BeamPronter.EnumWaveType.RANDOM,
                        BeamPronter.EnumBeamType.LINE, (int) (now / 5 % 360), segments, 0.1F, 0xffa200, 0xffd000, 0, 0);
            } else {
                for (int i = 0; i < 8; i++) {
                    int start = (int) (now + partial * -50F + i * 45) % 360;
                    BeamPronter.prontMachineBeam(pose, SINK, skeleton, BeamPronter.EnumWaveType.SPIRAL,
                            BeamPronter.EnumBeamType.SOLID, start, segments, 0.375F, 0x2020ff, 0x2020ff, 2, 0.05F);
                }
            }
            pose.popPose();
        }
        SINK.flush(buffers, mc.level);
        buffers.endBatch();
    }
}
