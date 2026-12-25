package com.wf.wfntm.gun.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.wf.mineassault.fx.client.GunFx;
import com.wf.wfntm.WfNtm;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * What the ZOMG kills, and the blocks it takes out: the body, frozen as it was hit, goes from the wound outwards behind a purple
 * wave, and every piece the wave passes leaves as black dust. The mesh is taken once; after that the shader and each grain's age do all the work.
 */
public final class NtmDissolve {
    /** Wave seconds from the wound to the farthest point; a grain's longest life after it. */
    private static final float WAVE = 0.9F, DUST = 2.6F;
    /** dissolve.fsh eats this far past Front at most. */
    private static final float RAGGED = 0.22F;
    /** How far off its line a gust still pulls, m; its pull along the line and away from it, m/s2; the air's drag, 1/s. */
    private static final float GUST = 1.9F, ALONG = 45, ASIDE = 11, DRAG = 2.4F;
    private static final int GRAINS = 5000, BLOCK_GRAINS = 900, STRIDE = DefaultVertexFormat.NEW_ENTITY.getVertexSize();

    private record Layer(RenderType look, VertexBuffer mesh) {
    }

    /** {@code at}: from the body's feet; {@code leaves}: s after the hit; {@code blown}: m a beam has carried it, at {@code speed}. */
    private record Grain(Vector3f at, float leaves, float life, float size, Vector3f drift, Vector3f blown, Vector3f speed) {
    }

    /** A beam or shot that takes the dust with it, {@code strength} 1 = the beam. */
    record Gust(Vec3 from, Vec3 to, float strength) {
    }

    /** {@code entity} null: blocks, {@code feet} their lowest corner. */
    private record Body(Level level, @Nullable LivingEntity entity, Vec3 feet, Vector3f hit, float reach, float since, float wave, List<Layer> layers, List<Grain> dust) {
        void close() {
            layers.forEach(l -> l.mesh.close());
        }
    }

    private static final List<Body> BODIES = new ArrayList<>();
    private static float drawn;
    @Nullable
    private static ShaderInstance shader;

    private NtmDissolve() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener(NtmDissolve::render);
        NeoForge.EVENT_BUS.addListener((RenderLivingEvent.Pre<?, ?> e) -> {
            if (BODIES.stream().anyMatch(b -> b.entity == e.getEntity())) {
                e.setCanceled(true);  // a dead player's body stays in the world until they respawn
            }
        });
    }

    static void shaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "dissolve"), DefaultVertexFormat.NEW_ENTITY), s -> shader = s);
    }

    /** {@code hit}: world; {@code dir}: the shot's. */
    public static void start(int entity, Vec3 hit, Vec3 dir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.getEntity(entity) instanceof LivingEntity e) || BODIES.stream().anyMatch(b -> b.entity == e)) {
            return;
        }
        float pt = mc.getTimer().getGameTimeDeltaPartialTick(true);
        Vec3 feet = e.getPosition(pt);
        Vector3f wound = hit.subtract(feet).toVector3f();
        List<Layer> layers = new ArrayList<>();
        List<Vector3f> corners = new ArrayList<>();  // three a triangle
        e.hurtTime = e.deathTime = 0;
        var dispatcher = mc.getEntityRenderDispatcher();
        capture((pose, sink) -> posed(dispatcher.getRenderer(e), e, pt, pose, sink, dispatcher.getPackedLightCoords(e, pt)), layers, corners);
        if (corners.isEmpty()) {  // drawn some other way: its box
            box(e.getBbWidth(), e.getBbHeight(), corners);
        }
        float reach = reach(wound, corners);
        BODIES.add(new Body(mc.level, e, feet, wound, reach, GunFx.now(pt), WAVE, layers, dust(e.getRandom(), GRAINS, wound, reach, WAVE, dir, corners)));
    }

    private static <T extends LivingEntity> void posed(EntityRenderer<? super T> renderer, T e, float pt, PoseStack pose, MultiBufferSource sink, int light) {
        renderer.render(e, Mth.lerp(pt, e.yRotO, e.getYRot()), pt, pose, sink, light);
    }

    /** {@code blocks}, gone from the world by now, dissolve from {@code hit}; their dust comes back out along {@code dir}. */
    static void blocks(List<BlockPos> blocks, List<BlockState> states, Vec3 hit, Vec3 dir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || blocks.isEmpty()) {
            return;
        }
        BlockPos low = blocks.stream().reduce((a, b) -> BlockPos.min(a, b)).orElseThrow();
        int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(hit.subtract(dir.scale(0.3))));
        List<Layer> layers = new ArrayList<>();
        List<Vector3f> corners = new ArrayList<>();
        capture((pose, sink) -> {
            for (int i = 0; i < blocks.size(); i++) {
                BlockPos at = blocks.get(i).subtract(low);
                pose.pushPose();
                pose.translate(at.getX(), at.getY(), at.getZ());
                mc.getBlockRenderer().renderSingleBlock(states.get(i), pose, sink, light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
                pose.popPose();
            }
        }, layers, corners);
        if (corners.isEmpty()) {
            return;
        }
        Vector3f wound = hit.subtract(Vec3.atLowerCornerOf(low)).toVector3f();
        float reach = reach(wound, corners), wave = Math.min(WAVE, 0.3F + 0.12F * reach);
        BODIES.add(new Body(mc.level, null, Vec3.atLowerCornerOf(low), wound, reach, GunFx.now(mc.getTimer().getGameTimeDeltaPartialTick(true)), wave,
                layers, dust(mc.level.random, Math.min(GRAINS, BLOCK_GRAINS * blocks.size()), wound, reach, wave, dir.scale(-1), corners)));
    }

    private static void capture(BiConsumer<PoseStack, MultiBufferSource> draw, List<Layer> layers, List<Vector3f> corners) {
        Map<RenderType, BufferBuilder> parts = new LinkedHashMap<>();
        List<ByteBufferBuilder> memory = new ArrayList<>();
        draw.accept(new PoseStack(), look -> {
            if (look.format() != DefaultVertexFormat.NEW_ENTITY) {
                return NOTHING;  // a name tag, a glint
            }
            return parts.computeIfAbsent(look, l -> {
                ByteBufferBuilder bytes = new ByteBufferBuilder(l.bufferSize());
                memory.add(bytes);
                return new BufferBuilder(bytes, l.mode(), l.format());
            });
        });
        parts.forEach((look, builder) -> {
            MeshData mesh = builder.build();
            if (mesh != null) {
                corners(mesh, corners);
                VertexBuffer gpu = new VertexBuffer(VertexBuffer.Usage.STATIC);
                gpu.bind();
                gpu.upload(mesh);
                VertexBuffer.unbind();
                layers.add(new Layer(look, gpu));
            }
        });
        memory.forEach(ByteBufferBuilder::close);
    }

    private static void corners(MeshData mesh, List<Vector3f> out) {
        ByteBuffer b = mesh.vertexBuffer();
        int each = mesh.drawState().mode() == VertexFormat.Mode.QUADS ? 4 : 3;
        for (int i = 0; i + each <= mesh.drawState().vertexCount(); i += each) {
            for (int k : each == 4 ? new int[]{0, 1, 2, 0, 2, 3} : new int[]{0, 1, 2}) {
                int at = b.position() + (i + k) * STRIDE;
                out.add(new Vector3f(b.getFloat(at), b.getFloat(at + 4), b.getFloat(at + 8)));
            }
        }
    }

    private static void box(float width, float height, List<Vector3f> out) {
        for (int i = 0; i < 4; i++) {  // its four sides
            float x = (i == 0 || i == 3 ? -0.5F : 0.5F) * width, z = (i < 2 ? -0.5F : 0.5F) * width;
            float x1 = (i < 2 ? 0.5F : -0.5F) * width, z1 = (i == 0 || i == 3 ? -0.5F : 0.5F) * width;
            out.addAll(List.of(new Vector3f(x, 0, z), new Vector3f(x1, 0, z1), new Vector3f(x1, height, z1),
                    new Vector3f(x, 0, z), new Vector3f(x1, height, z1), new Vector3f(x, height, z)));
        }
    }

    private static float reach(Vector3f wound, List<Vector3f> corners) {
        float far = 0;
        for (Vector3f c : corners) {
            far = Math.max(far, c.distance(wound));
        }
        return far + RAGGED;
    }

    private static List<Grain> dust(RandomSource r, int grains, Vector3f wound, float reach, float wave, Vec3 dir, List<Vector3f> corners) {
        float[] area = new float[corners.size() / 3];
        float total = 0;
        for (int i = 0; i < area.length; i++) {
            Vector3f a = corners.get(3 * i);
            total += new Vector3f(corners.get(3 * i + 1)).sub(a).cross(new Vector3f(corners.get(3 * i + 2)).sub(a)).length();
            area[i] = total;
        }
        List<Grain> out = new ArrayList<>(grains);
        for (int n = 0; n < grains; n++) {
            int i = java.util.Arrays.binarySearch(area, r.nextFloat() * total);
            i = Math.min(i < 0 ? -i - 1 : i, area.length - 1);
            float u = r.nextFloat(), v = r.nextFloat();
            if (u + v > 1) {
                u = 1 - u;
                v = 1 - v;
            }
            Vector3f a = corners.get(3 * i);
            Vector3f at = new Vector3f(a).add(new Vector3f(corners.get(3 * i + 1)).sub(a).mul(u)).add(new Vector3f(corners.get(3 * i + 2)).sub(a).mul(v));
            Vector3f out1 = new Vector3f(at).sub(wound).normalize(0.25F);
            Vector3f drift = dir.toVector3f().mul(0.5F + 1.8F * r.nextFloat() * r.nextFloat()).add(out1)
                    .add((r.nextFloat() - 0.5F) * 1.1F, 0.1F + 0.7F * r.nextFloat(), (r.nextFloat() - 0.5F) * 1.1F);
            out.add(new Grain(at, Math.max(0, at.distance(wound) / reach) * wave, DUST * (0.4F + 0.6F * r.nextFloat()),
                    0.007F + 0.016F * r.nextFloat() * r.nextFloat(), drift, new Vector3f(), new Vector3f()));
        }
        return out;
    }

    private static void render(RenderLevelStageEvent event) {
        if (BODIES.isEmpty() || shader == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        float now = GunFx.now(event.getPartialTick().getGameTimeDeltaPartialTick(true));
        BODIES.removeIf(b -> {
            boolean gone = b.level != mc.level || now < b.since || now - b.since > b.wave + DUST;
            if (gone) {
                b.close();
            }
            return gone;
        });
        BODIES.forEach(b -> body(event, b, (now - b.since) / b.wave * b.reach));
    }

    private static void body(RenderLevelStageEvent event, Body b, float front) {
        if (front > b.reach) {
            return;
        }
        Vec3 at = b.feet.subtract(event.getCamera().getPosition());
        Matrix4f view = new Matrix4f(event.getModelViewMatrix()).translate((float) at.x, (float) at.y, (float) at.z);
        shader.safeGetUniform("Hit").set(b.hit.x, b.hit.y, b.hit.z);
        shader.safeGetUniform("Front").set(front);
        shader.safeGetUniform("Hot").set(b.entity == null ? 1F : 0F);
        for (Layer l : b.layers) {
            l.look.setupRenderState();  // its own texture, lightmap and blending
            RenderSystem.disableCull();  // a hollow body shows its far side
            l.mesh.bind();
            l.mesh.drawWithShader(view, event.getProjectionMatrix(), shader);
            RenderSystem.enableCull();
            l.look.clearRenderState();
        }
        VertexBuffer.unbind();
    }

    private static void blow(Body b, List<Gust> gusts, float now, float dt) {
        float drag = (float) Math.exp(-DRAG * dt);
        Vector3f off = new Vector3f();
        for (Gust g : gusts) {
            Vector3f from = g.from.subtract(b.feet).toVector3f(), dir = g.to.subtract(g.from).toVector3f();
            float length = dir.length();
            dir.div(Math.max(length, 1.0e-3F));
            for (Grain n : b.dust) {
                if (now - b.since < n.leaves) {
                    continue;
                }
                off.set(n.at).add(n.blown).sub(from);
                float along = off.dot(dir);
                off.sub(dir.x * along, dir.y * along, dir.z * along);
                float away = off.length();
                if (along > 0 && along < length && away < GUST) {
                    float pull = (1 - away / GUST) * g.strength * dt;
                    n.speed.add(dir.x * ALONG * pull, dir.y * ALONG * pull, dir.z * ALONG * pull);
                    n.speed.add(off.mul(ASIDE * pull / Math.max(away, 0.05F)));
                }
            }
        }
        for (Grain n : b.dust) {
            n.blown.add(n.speed.x * dt, n.speed.y * dt, n.speed.z * dt);
            n.speed.mul(drag);
        }
    }

    /** The dust, {@code gusts} carrying it off; the beams' own drawing comes after, so they lie over it. */
    static void grains(Camera camera, float now, List<Gust> gusts) {
        if (BODIES.isEmpty()) {
            return;
        }
        float dt = Math.clamp(now - drawn, 0, 0.05F);
        drawn = now;
        BODIES.forEach(b -> blow(b, gusts, now, dt));
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        Vector3f right = new Vector3f(camera.getLeftVector()), up = new Vector3f(camera.getUpVector());
        Vector3f p = new Vector3f(), x = new Vector3f(), y = new Vector3f();
        for (Body b : BODIES) {
            Vector3f feet = b.feet.subtract(camera.getPosition()).toVector3f();
            for (Grain g : b.dust) {
                float age = now - b.since - g.leaves;
                if (age < 0 || age > g.life) {
                    continue;
                }
                float slowed = 1 - (float) Math.exp(-1.6F * age), t = age / g.life;  // the air stops it, then it sinks
                float swirl = 0.10F * slowed * (float) Math.sin(3 * age + 40 * g.size + 5 * g.at.y);
                p.set(g.at).add(g.drift.x * slowed * 0.6F + swirl, g.drift.y * slowed * 0.6F - 0.32F * age * age, g.drift.z * slowed * 0.6F - swirl);
                p.add(g.blown);
                p.y = Math.max(p.y, 0.02F);
                p.add(feet);
                float glow = Math.max(0, 1 - age / 0.18F), alpha = t < 0.6F ? 1 : (1 - t) / 0.4F;
                x.set(right).mul(g.size);
                y.set(up).mul(g.size);
                for (int k = 0; k < 4; k++) {
                    float sx = k == 0 || k == 3 ? -1 : 1, sy = k < 2 ? -1 : 1;
                    buffer.addVertex(p.x + x.x * sx + y.x * sy, p.y + x.y * sx + y.y * sy, p.z + x.z * sx + y.z * sy)
                            .setColor(0.02F + 0.65F * glow, 0.015F + 0.28F * glow, 0.03F + 0.97F * glow, alpha);
                }
            }
        }
        MeshData mesh = buffer.build();
        if (mesh == null) {
            return;
        }
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferUploader.drawWithShader(mesh);
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
    }

    private static final VertexConsumer NOTHING = new VertexConsumer() {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    };
}
