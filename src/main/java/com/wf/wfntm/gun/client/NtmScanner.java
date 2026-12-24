package com.wf.wfntm.gun.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.client.LocalGun;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.util.ArrayList;
import java.util.List;

/**
 * The folly's millimeter scanner, after Black Ops 2's: while the local player aims, one pulse every {@link #PERIOD} s
 * rolls over the terrain at {@link #SPEED} m/s and images the enemies within {@link #RANGE} m as it reaches them, and the glass ({@link NtmGunScreens}) shows what cover or smoke hides of them
 * until it fades. A pulse poses each body once, on contact, into a vertex buffer; every frame after that is GPU work only.
 */
final class NtmScanner {
    private static final float RANGE = 25, SPEED = 18, PERIOD = 3, FADED = 0.62F, FIRST = 0.15F;

    private record Body(LivingEntity entity, ResourceLocation skin, VertexBuffer mesh) {
    }

    private static final List<Body> BODIES = new ArrayList<>();
    /** Finished world; the world before particles and other see-through things; the bodies. */
    @Nullable
    private static TextureTarget scene, clear, targets;
    private static float depthZ, depthW, aim, since = -1, pulseAt = Float.NaN;

    private NtmScanner() {
    }

    static void level(RenderLevelStageEvent event, ResourceLocation gun, ShaderInstance body, float now) {
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage == RenderLevelStageEvent.Stage.AFTER_SKY) {
            begin(Minecraft.getInstance(), gun, event.getPartialTick().getGameTimeDeltaPartialTick(true), now);
        } else if (aim <= 0) {
            return;
        }
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        boolean imaging = since >= 0 && !BODIES.isEmpty();
        if (stage == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES && imaging) {
            copy(main, clear = sized(clear, main), GL11.GL_COLOR_BUFFER_BIT);
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            targets = sized(targets, main);
            targets.clear(Minecraft.ON_OSX);
            if (imaging) {
                bodies(event, body);
            }
            main.bindWrite(false);
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            copy(main, scene = sized(scene, main), GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            if (!imaging) {
                clear = sized(clear, main);
            }
            depthZ = event.getProjectionMatrix().m22();
            depthW = event.getProjectionMatrix().m32();
        }
    }

    /** False => no picture of the world: draw bare glass. */
    static boolean feed(ShaderInstance shader) {
        if (aim <= 0 || scene == null || targets == null || clear == null) {
            return false;
        }
        shader.setSampler("Scene", scene.getColorTextureId());
        shader.setSampler("SceneDepth", scene.getDepthTextureId());
        shader.setSampler("Clear", clear.getColorTextureId());
        shader.setSampler("Targets", targets.getColorTextureId());
        shader.setSampler("TargetsDepth", targets.getDepthTextureId());
        shader.safeGetUniform("Pixels").set((float) scene.width, (float) scene.height);
        shader.safeGetUniform("Depth").set(depthZ, depthW);
        shader.safeGetUniform("Since").set(since);
        shader.safeGetUniform("Pulse").set(SPEED, PERIOD);
        shader.safeGetUniform("Aim").set(aim);
        return true;
    }

    private static void begin(Minecraft mc, ResourceLocation gun, float pt, float now) {
        LocalPlayer p = mc.player;
        boolean held = p != null && mc.options.getCameraType().isFirstPerson() && mc.getCameraEntity() == p
                && p.getMainHandItem().getItem() instanceof GunItem g && g.def().id().equals(gun);
        float ads = held ? LocalGun.ads(pt) : 0;
        aim = Mth.clamp((ads - 0.5F) * 2.5F, 0, 1);
        if (ads < 0.9F) {
            pulseAt = Float.NaN;
            since = -1;
            forget();
            return;
        }
        if (Float.isNaN(pulseAt)) {
            pulseAt = now + FIRST - PERIOD;
        }
        if (now - pulseAt >= PERIOD) {
            pulseAt = now;
            forget();
        }
        since = now - pulseAt;
        if (since >= RANGE / SPEED + FADED) {
            forget();
            return;
        }
        Vec3 eye = p.getEyePosition(pt), look = p.getViewVector(pt);
        BODIES.removeIf(b -> {  // faded: it would still mask those behind it
            boolean faded = reached(b.entity, eye, look, pt, 0) >= FADED;
            if (faded) {
                b.mesh.close();
            }
            return faded;
        });
        for (LivingEntity e : mc.level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(RANGE), e -> enemy(p, e))) {
            float age = reached(e, eye, look, pt, -1);
            if (age >= 0 && age < FADED && BODIES.stream().noneMatch(b -> b.entity == e)
                    && mc.getEntityRenderDispatcher().getRenderer(e) instanceof LivingEntityRenderer<?, ?> r) {
                pose(e, r, pt);
            }
        }
    }

    /** Seconds since the front passed the entity's near side (-1) or middle (0); by depth, as the shader runs it. */
    private static float reached(LivingEntity e, Vec3 eye, Vec3 look, float pt, int side) {
        return since - (float) (e.getPosition(pt).subtract(eye).dot(look) + side * (e.getBbWidth() + 0.5F)) / SPEED;
    }

    private static boolean enemy(LocalPlayer p, LivingEntity e) {
        MobCategory kind = e.getType().getCategory();
        return e != p && e.isAlive() && !e.isSpectator() && !e.isInvisibleTo(p) && e.distanceTo(p) < RANGE && !p.isAlliedTo(e)
                && (kind == MobCategory.MONSTER || kind == MobCategory.MISC) && !(e instanceof ArmorStand) && !(e instanceof AbstractVillager);
    }

    private static void forget() {
        BODIES.forEach(b -> b.mesh.close());
        BODIES.clear();
    }

    /** The bare model about the entity's feet; its held things and armour would be submitted to the world a second time. */
    @SuppressWarnings("unchecked")
    private static <T extends LivingEntity, M extends EntityModel<T>> void pose(LivingEntity entity, LivingEntityRenderer<?, ?> any, float pt) {
        LivingEntityRenderer<T, M> renderer = (LivingEntityRenderer<T, M>) any;
        T e = (T) entity;
        M model = renderer.getModel();
        float body = Mth.rotLerp(pt, e.yBodyRotO, e.yBodyRot), head = Mth.rotLerp(pt, e.yHeadRotO, e.yHeadRot);
        PoseStack pose = new PoseStack();
        pose.scale(e.getScale(), e.getScale(), e.getScale());
        pose.mulPose(Axis.YP.rotationDegrees(180 - body));
        pose.scale(-1, -1, 1);
        pose.translate(0, -1.501F, 0);
        model.attackTime = e.getAttackAnim(pt);
        model.riding = e.isPassenger();
        model.young = e.isBaby();
        float walk = e.walkAnimation.position(pt), stride = Math.min(1, e.walkAnimation.speed(pt));
        model.prepareMobModel(e, walk, stride, pt);
        model.setupAnim(e, walk, stride, e.tickCount + pt, Mth.wrapDegrees(head - body), Mth.lerp(pt, e.xRotO, e.getXRot()));
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
        model.renderToBuffer(pose, buffer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        MeshData mesh = buffer.build();
        if (mesh != null) {
            VertexBuffer gpu = new VertexBuffer(VertexBuffer.Usage.STATIC);
            gpu.bind();
            gpu.upload(mesh);
            VertexBuffer.unbind();
            BODIES.add(new Body(e, renderer.getTextureLocation(e), gpu));
        }
    }

    private static void bodies(RenderLevelStageEvent event, ShaderInstance shader) {
        Vec3 eye = event.getCamera().getPosition();
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        targets.bindWrite(false);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        for (Body b : BODIES) {
            Vec3 at = b.entity.getPosition(pt).subtract(eye);
            RenderSystem.setShaderTexture(0, b.skin);
            b.mesh.bind();
            b.mesh.drawWithShader(new Matrix4f(event.getModelViewMatrix()).translate((float) at.x, (float) at.y, (float) at.z),
                    event.getProjectionMatrix(), shader);
        }
        VertexBuffer.unbind();
        RenderSystem.enableCull();
    }

    private static void copy(RenderTarget from, TextureTarget to, int what) {
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, from.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, to.frameBufferId);
        GlStateManager._glBlitFrameBuffer(0, 0, from.width, from.height, 0, 0, from.width, from.height, what, GL11.GL_NEAREST);
        from.bindWrite(false);
    }

    private static TextureTarget sized(@Nullable TextureTarget t, RenderTarget main) {
        if (t == null) {
            t = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            t.setClearColor(0, 0, 0, 0);
        } else if (t.width != main.width || t.height != main.height) {
            t.resize(main.width, main.height, Minecraft.ON_OSX);
        }
        if (main.isStencilEnabled() && !t.isStencilEnabled()) {
            t.enableStencil();  // a depth blit needs equal formats
        }
        return t;
    }
}
