package com.wf.wfntm.gun.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
import java.util.HashMap;
import java.util.Map;
import com.wf.mineassault.gun.client.GunKeys;
import com.wf.wfntm.gun.NtmGrapple;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

/** The grappling hook's rope: a thin cord from the holder's hand to where the hook stuck, while the server says it is out. */
public final class NtmGrappleClient {
    /** player id -> anchor (world point, or the offset from {@code entity} when that is >= 0). */
    private record Anchor(Vec3 at, int entity) {
        Vec3 pos(Minecraft mc) {
            if (entity < 0) {
                return at;
            }
            Entity e = mc.level == null ? null : mc.level.getEntity(entity);
            return e == null ? at : e.position().add(at);
        }
    }

    private static final Map<Integer, Anchor> ROPES = new HashMap<>();

    private static final double ROPE_HALF = 0.018;

    private NtmGrappleClient() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(NtmGrappleClient::render);
        NeoForge.EVENT_BUS.addListener(NtmGrappleClient::tick);
    }

    public static void set(int player, boolean on, Vec3 anchor, int entity) {
        if (on) {
            ROPES.put(player, new Anchor(anchor, entity));
        } else {
            ROPES.remove(player);
        }
    }

    /**
     * NTM's {@code ItemGunChargeThrower.clientGrappleTick} on this player: attack held reels in (0.1 of the way to the anchor a tick, 0.04 up),
     * alt-fire held brakes, otherwise the player swings and is kept from getting further out than they are now. Movement is the client's, as in NTM.
     */
    private static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.screen != null) {
            return;
        }
        Anchor a = ROPES.get(p.getId());
        if (a == null) {
            return;
        }
        Vec3 anchor = a.pos(mc);
        boolean primary = mc.options.keyAttack.isDown(), secondary = GunKeys.ALT_FIRE.isDown();
        Vec3 eye = new Vec3(p.getX(), p.getY() + p.getEyeHeight(), p.getZ());
        Vec3 to = anchor.subtract(eye);
        double line = to.length();
        if (primary) {
            if (line < NtmGrapple.CATCH) {
                PacketDistributor.sendToServer(new NtmGrapple.Release());
                ROPES.remove(p.getId());
                return;
            }
            Vec3 pull = to.normalize().scale(0.1);
            p.setDeltaMovement(p.getDeltaMovement().add(pull.x, pull.y + 0.04, pull.z));
        } else if (!secondary) {
            Vec3 motion = p.getDeltaMovement();
            Vec3 next = new Vec3(p.getX() + motion.x, p.getY() + p.getEyeHeight() + motion.y, p.getZ() + motion.z);
            Vec3 delta = anchor.subtract(next);
            if (delta.length() > line) {
                Vec3 newNext = anchor.subtract(delta.normalize().scale(line));
                Vec3 velocity = newNext.subtract(eye);
                if (velocity.length() < 3.0) {
                    p.setDeltaMovement(velocity);
                }
            }
        } else {
            p.setDeltaMovement(p.getDeltaMovement().scale(0.5));
        }
        if (p.getDeltaMovement().y > -0.1) {
            p.fallDistance = 0;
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
        for (Map.Entry<Integer, Anchor> en : ROPES.entrySet()) {
            Entity holder = mc.level.getEntity(en.getKey());
            Vec3 hand = holder.getPosition(pt).add(0, holder.getEyeHeight() - 0.35, 0).add(holder.getLookAngle().scale(0.5));
            Vec3 a = hand.subtract(cam), b = en.getValue().pos(mc).subtract(cam);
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
