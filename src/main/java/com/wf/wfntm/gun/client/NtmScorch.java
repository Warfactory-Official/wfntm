package com.wf.wfntm.gun.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.wf.mineassault.fx.client.GunFx;
import com.wf.wflib.cam.api.client.FeedPass;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.gun.NtmImfe;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/**
 * What the ZOMG leaves on blocks: the gluon gun's kind of burn trail, the cracks that open where the beam dwells, a shot's crater.
 * All are balls of char, heat and cracks; {@code scorch_mark} finds the block faces inside them from the depth of the
 * bare terrain, {@code scorch} paints those. So marks wrap round corners and leave with their block.
 */
final class NtmScorch {
    /** Seconds a mark lasts, the last {@link #FADE} fading; the oldest go first past {@link #MOST}. */
    private static final float LIFE = 14, FADE = 4;
    private static final int MOST = 1500;

    /** {@code char, heat, crack}: 0..1 when new; the glow cools at {@code cool} s. */
    private record Mark(Vec3 at, float radius, float born, float burnt, float heat, float crack, float cool) {
    }

    /** Where a beam dwells: {@code burnt} 0..1 = about to go, {@code since}: last touched. */
    private static final class Spot {
        Vec3 at;
        float burnt, since;
    }

    private static final ArrayDeque<Mark> MARKS = new ArrayDeque<>();
    private static final Map<BlockPos, Spot> SPOTS = new HashMap<>();
    /** By player: the end of the trail it is drawing. */
    private static final Map<Integer, Vec3> TRAILS = new HashMap<>();
    /** The pattern is anchored here: near enough for floats. */
    private static BlockPos anchor = BlockPos.ZERO;
    @Nullable
    private static Level world;
    @Nullable
    private static ShaderInstance mark, paint;
    @Nullable
    private static TextureTarget marks, feedMarks;

    private NtmScorch() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener(NtmScorch::render);
    }

    static void shaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "scorch_mark"), DefaultVertexFormat.POSITION_TEX_COLOR), s -> mark = s);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "scorch"), DefaultVertexFormat.POSITION), s -> paint = s);
    }

    /** Another world's marks go before this one's first. */
    private static void enter(Level level) {
        if (world != level) {
            world = level;
            MARKS.clear();
            SPOTS.clear();
            TRAILS.clear();
        }
    }

    private static void add(Mark m) {
        if (MARKS.isEmpty() && SPOTS.isEmpty()) {
            anchor = BlockPos.containing(m.at);
        }
        MARKS.add(m);
        if (MARKS.size() > MOST) {
            MARKS.poll();
        }
    }

    /** One frame, {@code dt} s, of {@code player}'s beam on a block. */
    static void beam(Level level, int player, BlockHitResult hit, double far, float now, float dt) {
        enter(level);
        Vec3 at = hit.getLocation(), last = TRAILS.put(player, at);
        float radius = 0.34F * (1 + 0.02F * (float) far);
        double gap = last == null ? 0 : last.distanceTo(at), step = radius * 0.45;
        if (last == null || gap > 3) {
            add(new Mark(at, radius, now, 1, 1, 0, 0.7F));
        } else if (gap < step) {
            TRAILS.put(player, last);  // not far enough yet
        } else {
            for (double d = step; d <= gap; d += step) {
                add(new Mark(last.lerp(at, d / gap), radius, now, 1, 1, 0, 0.7F));
            }
        }
        BlockPos pos = hit.getBlockPos();
        Spot s = SPOTS.computeIfAbsent(pos, p -> new Spot());
        s.at = s.at == null ? at : s.at.lerp(at, 1 - Math.exp(-dt * 12));
        s.burnt = Math.min(1, s.burnt + dt * 20 / NtmImfe.burnTicks(level, pos, level.getBlockState(pos)));
        s.since = now;
    }

    static void lifted(int player) {
        TRAILS.remove(player);
    }

    /** Blocks went at {@code hit}: {@code blast} 0 = one burnt through, else a shot's charge. */
    static void burst(Level level, Vec3 hit, float blast, float now) {
        enter(level);
        if (blast <= 0) {
            add(new Mark(hit, 1.05F, now, 1, 1, 0.8F, 1));
        } else {
            add(new Mark(hit, 1.5F + 2.6F * blast, now, 0.36F, 1, 0.75F, 0.8F));  // thin soot: the hole must read as one
        }
    }

    private static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS || MARKS.isEmpty() && SPOTS.isEmpty()
                || mark == null || paint == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        float now = GunFx.now(event.getPartialTick().getGameTimeDeltaPartialTick(true));
        enter(mc.level);
        MARKS.removeIf(m -> now - m.born > LIFE || now < m.born - 1);
        SPOTS.entrySet().removeIf(e -> mc.level.getBlockState(e.getKey()).isAir() || now - e.getValue().since > 2.5F || now < e.getValue().since - 1);
        Vec3 cam = event.getCamera().getPosition();
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (Mark m : MARKS) {
            float age = now - m.born, glow = (float) Math.exp(-age / m.cool);
            ball(b, m.at.subtract(cam), m.radius, m.burnt * Math.min(1, (LIFE - age) / FADE), m.heat * glow, m.crack * (float) Math.exp(-age / (3 * m.cool)));
        }
        for (Spot s : SPOTS.values()) {
            float left = Math.max(0, 1 - Math.max(0, now - s.since - 0.1F) / 2.4F), hot = s.burnt * left;
            ball(b, s.at.subtract(cam), 0.8F + 1.1F * s.burnt, Math.min(1, 1.4F * s.burnt) * left, 0.8F * hot * hot, Math.min(1, 1.5F * hot));
        }
        MeshData mesh = b.build();
        if (mesh == null) {
            return;
        }
        RenderTarget main = mc.getMainRenderTarget();
        TextureTarget marks;
        if (FeedPass.active()) {
            marks = feedMarks = NtmScanner.sized(feedMarks, main);
        } else {
            marks = NtmScorch.marks = NtmScanner.sized(NtmScorch.marks, main);
        }
        marks.clear(Minecraft.ON_OSX);
        NtmScanner.copy(main, marks, GL11.GL_DEPTH_BUFFER_BIT);
        Matrix4f back = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();

        // the strongest of each at every pixel: trails would darken where their balls overlap
        marks.bindWrite(false);
        RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE);
        RenderSystem.blendEquation(GL14.GL_MAX);
        mark.setSampler("SceneDepth", main.getDepthTextureId());
        mark.safeGetUniform("Back").set(back);
        RenderSystem.setShader(() -> mark);
        RenderSystem.getModelViewStack().pushMatrix().set(event.getModelViewMatrix());  // not on the stack yet at this stage
        RenderSystem.applyModelViewMatrix();
        BufferUploader.drawWithShader(mesh);
        RenderSystem.getModelViewStack().popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.blendEquation(GL14.GL_FUNC_ADD);

        main.bindWrite(false);
        RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        paint.setSampler("Marks", marks.getColorTextureId());
        paint.setSampler("SceneDepth", marks.getDepthTextureId());
        paint.safeGetUniform("Back").set(back);
        Vec3 off = cam.subtract(Vec3.atLowerCornerOf(anchor));
        paint.safeGetUniform("Camera").set((float) off.x, (float) off.y, (float) off.z);
        paint.safeGetUniform("Seconds").set(now % 3600);
        RenderSystem.setShader(() -> paint);
        BufferBuilder all = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        all.addVertex(-1, -1, 0);
        all.addVertex(1, -1, 0);
        all.addVertex(1, 1, 0);
        all.addVertex(-1, 1, 0);
        BufferUploader.drawWithShader(all.buildOrThrow());

        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }

    /** The box round a ball {@code c} m off the eye; each corner says which it is, so the shader finds the middle again. */
    private static void ball(BufferBuilder b, Vec3 c, float radius, float burnt, float heat, float crack) {
        for (int face = 0; face < 6; face++) {
            for (int k = 0; k < 4; k++) {
                int side = face % 2, u = k == 1 || k == 2 ? 1 : 0, v = k > 1 ? 1 : 0, axis = face / 2;
                int x = axis == 0 ? side : u, y = axis == 1 ? side : axis == 0 ? u : v, z = axis == 2 ? side : v;
                b.addVertex((float) c.x + (2 * x - 1) * radius, (float) c.y + (2 * y - 1) * radius, (float) c.z + (2 * z - 1) * radius)
                        .setUv(radius + (int) (Math.clamp(burnt, 0, 1) * 100) * 16, Math.clamp(heat, 0, 1))
                        .setColor(x * 255, y * 255, z * 255, (int) (Math.clamp(crack, 0, 1) * 255));
            }
        }
    }
}
