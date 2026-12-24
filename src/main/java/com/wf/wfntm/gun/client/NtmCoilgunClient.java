package com.wf.wfntm.gun.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.wf.gemrender.direct.HandLayer;
import com.wf.mineassault.fx.client.GunFx;
import com.wf.mineassault.pack.RigRole;
import com.wf.mineassault.pack.def.GunAction;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.mineassault.view.GunDrawObservers;
import com.wf.wfntm.WfNtm;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The coilgun lit up like Deep Rock Galactic's: coils flaring blue-white and cooling through violet with arcs and a cyan
 * burst on a shot; green light out of the open breech, and a charge running down the coils as the cap shuts on a reload.
 */
@EventBusSubscriber(modid = WfNtm.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class NtmCoilgunClient implements GunDrawObservers {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "gun_coilgun");
    private static final int COIL = 0, ARCS = 1, RINGS = 2, BURST = 3, HALO = 4, SHAFT = 5;
    /** Model units (tools/hand_load.py): coil centres rear to front, bore heights of the coils and the breech. */
    private static final float[] COILS = {0.35F, 0.055F, -0.235F, -0.53F, -0.825F};
    private static final float BORE = 0.525F, BREECH = 0.645F;
    private static final float GLOW_S = 1.3F, CHARGE_S = 0.55F;

    /** A drawn coilgun: its frame, the cap's and the carried ball's, camera-relative world. */
    private record Gun(int holder, Matrix4f at, Matrix4f cap, @Nullable Vector3f ball, float open) {
    }

    private static final Map<Integer, Float> SHOTS = new HashMap<>();
    /** Cap last shut on a round, per holder; {@link #OPEN}: cap seen open since. */
    private static final Map<Integer, Float> SHUT = new HashMap<>();
    private static final Map<Integer, Boolean> OPEN = new HashMap<>();
    private static final List<Gun> WORLD = new ArrayList<>();
    @Nullable
    private static Gun hand;
    @Nullable
    private static ShaderInstance shader;

    private NtmCoilgunClient() {
    }

    @SubscribeEvent
    static void setup(FMLClientSetupEvent event) {
        GunDrawObservers.OBSERVERS.register(ID, 0, new NtmCoilgunClient());
        NeoForge.EVENT_BUS.addListener(NtmCoilgunClient::level);
    }

    @SubscribeEvent
    static void shaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "coilgun"), DefaultVertexFormat.POSITION_TEX_COLOR),
                s -> shader = s);
    }

    @Override
    public void shot(Entity shooter, GunDef def) {
        if (def.id().equals(ID)) {
            SHOTS.put(shooter.getId(), now());
        }
    }

    @Override
    public void drawn(Entity holder, GunDef def, boolean inHand, Matrix4fc at, Function<RigRole, Matrix4fc> node,
                      @Nullable GunAction action, float actionS) {
        if (!def.id().equals(ID)) {
            return;
        }
        Matrix4f root = new Matrix4f(at).mul(node.apply(RigRole.ROOT)), cap = new Matrix4f(at).mul(node.apply(RigRole.FEED_COVER));
        Vector3f a = root.transformDirection(new Vector3f(0, 0, 1)).normalize(), b = cap.transformDirection(new Vector3f(0, 0, 1)).normalize();
        float open = Math.clamp(1 - a.dot(b), 0, 1);
        int id = holder.getId();
        if (inHand && open > 0.5F) {
            OPEN.put(id, true);
        } else if (inHand && open < 0.05F && OPEN.remove(id) != null && action != null) {
            SHUT.put(id, now());
        }
        Matrix4fc round = action == null ? null : node.apply(RigRole.HELD_ROUND);
        Gun gun = new Gun(id, root, cap, round == null || Math.abs(round.determinant3x3()) < 1e-6F ? null
                : new Matrix4f(at).mul(round).getTranslation(new Vector3f()), open);
        if (inHand) {
            hand = gun;
            if (open > 0.02F || since(SHOTS.get(id)) < GLOW_S || since(SHUT.get(id)) < CHARGE_S) {
                HandLayer.supersample(1);  // its depth reaches the screen only then
            }
        } else {
            WORLD.add(gun);
        }
    }

    @Override
    public void overlay() {
        Gun gun = hand;
        hand = null;
        if (gun == null || shader == null) {
            return;
        }
        draw(List.of(gun), Minecraft.getInstance().gameRenderer.getMainCamera().rotation());
    }

    private static void level(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        if (shader != null && !WORLD.isEmpty()) {
            draw(WORLD, event.getCamera().rotation());
        }
        WORLD.clear();
        SHOTS.values().removeIf(at -> since(at) > GLOW_S);
        SHUT.values().removeIf(at -> since(at) > CHARGE_S);
        if (Minecraft.getInstance().level == null) {
            OPEN.clear();
        }
    }

    private static float since(@Nullable Float at) {
        return at == null ? Float.MAX_VALUE : now() - at;
    }

    private static void draw(List<Gun> guns, Quaternionf camera) {
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        for (Gun gun : guns) {
            fired(gun, camera, since(SHOTS.get(gun.holder)));
            loading(gun, camera, since(SHUT.get(gun.holder)));
        }
        RenderSystem.enableDepthTest();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
    }

    private static void fired(Gun gun, Quaternionf camera, float t) {
        if (t > GLOW_S) {
            return;
        }
        float heat = (float) Math.exp(-3.5F * t) * Math.min(1, (GLOW_S - t) * 4);
        // blue-white, then violet as it cools
        int rgb = mix(0x7A3CFF, 0x66C8FF, Math.clamp(heat * 1.6F - 0.2F, 0, 1));
        for (int i = 0; i < COILS.length; i++) {  // front coils went last: hottest
            coil(gun.at, COILS[i], rgb, heat * (0.8F + 0.1F * i));
        }
        float arcs = (float) Math.exp(-3.5F * t);
        tube(gun.at, ARCS, BORE, 0.38F, 0.55F, -1.05F, 0.38F, rgb, arcs);
        tube(gun.at, ARCS, BORE + 0.02F, 0.68F, 0.7F, -1.6F, 0.66F, 0x8FD8FF, arcs);
        if (t < 0.14F) {
            float f = 1 - t / 0.14F;
            sprite(gun.at, camera, BURST, new Vector3f(0, BORE, -1.85F), 1.5F + 5 * t, 0x55E0FF, f);
        }
        RenderSystem.disableDepthTest();  // light spilling over the gun and the arm
        sprite(gun.at, camera, HALO, new Vector3f(0, BORE, -0.4F), 3.4F, rgb, 0.85F * arcs);
        RenderSystem.enableDepthTest();
    }

    private static void loading(Gun gun, Quaternionf camera, float shut) {
        if (gun.open > 0.02F) {
            float pulse = gun.open * (0.8F + 0.2F * (float) Math.sin(now() * 9));
            disc(gun.at, 1.225F, 0.27F, pulse);
            tube(gun.at, SHAFT, BREECH, 0.28F, 1.25F, 2.0F, 0.36F, 0x5CFF3C, 0.35F * pulse);
            disc(gun.cap, 1.56F, 0.135F, pulse);
            tube(gun.cap, SHAFT, BREECH, 0.13F, 1.56F, 1.1F, 0.2F, 0x5CFF3C, 0.5F * pulse);
            sprite(gun.cap, camera, HALO, new Vector3f(0, BREECH, 1.5F), 0.6F, 0x5CFF3C, 0.45F * pulse);
            if (gun.ball != null) {  // held up off the cradle by it
                Vector3f pad = gun.cap.transformPosition(new Vector3f(0, BREECH, 1.56F));
                float unit = gun.cap.getScale(new Vector3f()).x, gap = pad.distance(gun.ball) / unit;
                if (gap < 0.75F) {
                    bolt(pad, gun.ball, camera, 0.17F * unit, 0x8CFF6A, pulse * Math.clamp((0.75F - gap) * 5, 0, 1));
                }
            }
        }
        if (shut < CHARGE_S) {
            float front = shut / CHARGE_S * 7 - 1;
            for (int i = 0; i < COILS.length; i++) {
                float near = 1 - Math.min(1, Math.abs(front - i) / 1.6F);
                coil(gun.at, COILS[i], mix(0x5CFF3C, 0x66E8FF, i / 4F), near);
            }
            tube(gun.at, ARCS, BORE, 0.38F, 0.55F, -1.05F, 0.38F, 0x8CFFC0, 0.7F * (1 - shut / CHARGE_S));
        }
    }

    /** Game seconds: pauses and slows with it. */
    private static float now() {
        return GunFx.now(Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true));
    }

    private static int mix(int a, int b, float f) {
        int out = 0;
        for (int s = 0; s <= 16; s += 8) {
            out |= Math.round((a >> s & 255) + ((b >> s & 255) - (a >> s & 255)) * f) << s;
        }
        return out;
    }

    /** Quads of (position, u, v) x 4, one draw. */
    private static void quads(int look, float[] v, int rgb, float alpha) {
        if (alpha < 0.01F) {
            return;
        }
        shader.safeGetUniform("Seconds").set(now());
        shader.safeGetUniform("Look").set(look);
        RenderSystem.setShader(() -> shader);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        int argb = Math.round(Math.min(alpha, 1) * 255) << 24 | rgb;
        for (int i = 0; i < v.length; i += 5) {
            b.addVertex(v[i], v[i + 1], v[i + 2]).setUv(v[i + 3], v[i + 4]).setColor(argb);
        }
        BufferUploader.drawWithShader(b.buildOrThrow());
    }

    private static void put(float[] v, int at, Vector3f p, float u, float w) {
        v[at * 5] = p.x;
        v[at * 5 + 1] = p.y;
        v[at * 5 + 2] = p.z;
        v[at * 5 + 3] = u;
        v[at * 5 + 4] = w;
    }

    private static void coil(Matrix4f at, float z, int rgb, float alpha) {
        tube(at, COIL, BORE, 0.475F, z + 0.12F, z - 0.12F, 0.475F, rgb, alpha);
    }

    /** Octagonal sleeve about the bore; arcs run along it, every other look around it. */
    private static void tube(Matrix4f at, int look, float y, float r0, float z0, float z1, float r1, int rgb, float alpha) {
        float[] v = new float[8 * 4 * 5];
        Vector3f p = new Vector3f();
        for (int i = 0; i < 8; i++) {
            for (int k = 0; k < 4; k++) {
                boolean next = k == 1 || k == 2, end = k > 1;
                double a = (i + (next ? 1 : 0) + 0.5) * Math.PI / 4;
                float r = end ? r1 : r0, round = (i + (next ? 1 : 0)) / 8F;
                at.transformPosition(p.set((float) Math.cos(a) * r, y + (float) Math.sin(a) * r, end ? z1 : z0));
                if (look == ARCS) {
                    put(v, i * 4 + k, p, end ? 1 : 0, round * 2 % 1 + (next && round * 2 % 1 == 0 ? 1 : 0));
                } else {
                    put(v, i * 4 + k, p, round, end ? 1 : 0);
                }
            }
        }
        quads(look, v, rgb, alpha);
    }

    private static void disc(Matrix4f at, float z, float r, float alpha) {
        float[] v = new float[20];
        for (int k = 0; k < 4; k++) {
            int x = k == 1 || k == 2 ? 1 : -1, y = k > 1 ? 1 : -1;
            put(v, k, at.transformPosition(new Vector3f(x * r, BREECH + y * r, z)), (x + 1) / 2F, (y + 1) / 2F);
        }
        quads(RINGS, v, 0x5CFF3C, alpha);
    }

    /** Camera-facing, {@code size} model units across. */
    private static void sprite(Matrix4f at, Quaternionf camera, int look, Vector3f point, float size, int rgb, float alpha) {
        float half = size / 2 * at.getScale(new Vector3f()).x;
        at.transformPosition(point);
        float[] v = new float[20];
        for (int k = 0; k < 4; k++) {
            int x = k == 1 || k == 2 ? 1 : -1, y = k > 1 ? 1 : -1;
            put(v, k, camera.transform(new Vector3f(x * half, y * half, 0)).add(point), (x + 1) / 2F, (y + 1) / 2F);
        }
        quads(look, v, rgb, alpha);
    }

    private static void bolt(Vector3f from, Vector3f to, Quaternionf camera, float half, int rgb, float alpha) {
        Vector3f side = new Vector3f(to).sub(from).cross(camera.transform(new Vector3f(0, 0, 1)));
        if (side.lengthSquared() < 1e-10F) {
            return;
        }
        side.normalize(half);
        float[] v = new float[20];
        for (int k = 0; k < 4; k++) {
            boolean next = k == 1 || k == 2, end = k > 1;
            put(v, k, new Vector3f(end ? to : from).add(next ? side.x : -side.x, next ? side.y : -side.y, next ? side.z : -side.z),
                    end ? 1 : 0, next ? 1 : 0);
        }
        quads(ARCS, v, rgb, alpha);
    }
}
