package com.wf.wfntm.gun.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.wf.gemrender.direct.HandLayer;
import com.wf.mineassault.fx.client.GunFx;
import com.wf.mineassault.gun.Cells;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.Guns;
import com.wf.mineassault.gun.client.LocalGun;
import com.wf.mineassault.pack.RigRole;
import com.wf.mineassault.pack.def.GunAction;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.mineassault.view.GunDrawObservers;
import com.wf.wflib.cam.api.client.FeedPass;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.gun.NtmImfe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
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

/** Live displays: the folly's millimeter scanner, the egon's scope screen and warning lamp, the ZOMG cannon's side screen. */
@EventBusSubscriber(modid = WfNtm.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class NtmGunScreens implements GunDrawObservers {
    private static final ResourceLocation FOLLY = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "gun_folly");
    private static final ResourceLocation EGON = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "gun_egon");
    private static final ResourceLocation ZOMG = NtmImfe.GUN;
    private static final int SIGHT = 0, SCOPE = 1, LAMP = 2, IMFE = 3;
    private static final ResourceLocation CANISTER = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "textures/gui/imfe_canister.png");
    /** The folly's window, model units: centre (on its sight line, tools/hand_load.py) and half size. */
    private static final Vector3f WINDOW = new Vector3f(-2, 1, 2.75F);
    private static final float WINDOW_X = 0.56F, WINDOW_Y = 0.44F;

    /** The ZOMG's: {@code left} of its canisters, {@code mode} 0 charged shot .. 1 beam, {@code winding} the trigger's charge. */
    private record Gun(Matrix4f at, ResourceLocation id, float power, float left, float mode, float winding) {
    }

    /** The switch goes over this far into the ZOMG's mode clip, s; the gun's own state follows as the clip ends. */
    private static final float CLICK = 0.13F;
    /** Beam ramp per egon / ZOMG holder: {level 0..1, last seen s, the ZOMG's mode 0..1, the mode switched to, until s}. */
    private static final Map<Integer, float[]> POWER = new HashMap<>();
    /** Last shot per ZOMG holder, s. */
    private static final Map<Integer, Float> SHOTS = new HashMap<>();
    private static final List<Gun> WORLD = new ArrayList<>();
    @Nullable
    private static Gun hand;
    @Nullable
    private static ShaderInstance shader, scanBody;

    private NtmGunScreens() {
    }

    @SubscribeEvent
    static void setup(FMLClientSetupEvent event) {
        GunDrawObservers.OBSERVERS.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "gun_screens"), 0, new NtmGunScreens());
        NeoForge.EVENT_BUS.addListener(NtmGunScreens::level);
    }

    @SubscribeEvent
    static void shaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "gun_screens"), DefaultVertexFormat.POSITION_TEX),
                s -> shader = s);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "scan_body"), DefaultVertexFormat.NEW_ENTITY),
                s -> scanBody = s);
        NtmDissolve.shaders(event);
        NtmImfeClient.shaders(event);
        NtmExtinguisherFx.shaders(event);
    }

    @Override
    public void drawn(Entity holder, GunDef def, boolean inHand, Matrix4fc at, Function<RigRole, Matrix4fc> node,
                      @Nullable GunAction action, float actionS) {
        ResourceLocation id = def.id();
        boolean zomg = id.equals(ZOMG);
        if (!zomg && !id.equals(FOLLY) && !id.equals(EGON)) {
            return;
        }
        float power = zomg ? Math.max(kick(holder), power(holder)) : id.equals(EGON) ? power(holder) : 0;
        if (zomg && action == GunAction.MODE_SWITCH && actionS >= CLICK) {
            float[] p = POWER.get(holder.getId());
            if (now() >= p[4]) {
                p[3] = 1 - beamMode(holder);
            }
            p[4] = now() + 0.3F;
        }
        Gun gun = new Gun(new Matrix4f(at).mul(node.apply(RigRole.ROOT)), id, power, zomg ? left(holder, def) : 0,
                zomg ? POWER.get(holder.getId())[2] : 0, zomg ? NtmImfeClient.charge(holder) : 0);
        if (inHand) {
            hand = gun;
            HandLayer.supersample(1);  // its depth reaches the screen only then
        } else {
            WORLD.add(gun);
        }
    }

    @Override
    public void shot(Entity shooter, GunDef def) {
        if (def.id().equals(ZOMG)) {
            SHOTS.put(shooter.getId(), now());
            NtmImfeClient.shot(shooter, def);
        }
    }

    /** 1 at a shot, gone within a second. */
    private static float kick(Entity holder) {
        Float at = SHOTS.get(holder.getId());
        return at == null ? 0 : (float) Math.exp(-4 * Math.max(0, now() - at));
    }

    private static float left(Entity holder, GunDef def) {
        return holds(holder, def.id()) ? Cells.fill(def, Guns.state(((LivingEntity) holder).getMainHandItem())) : 0;
    }

    static boolean holds(Entity holder, ResourceLocation gun) {
        return holder instanceof LivingEntity e && e.getMainHandItem().getItem() instanceof GunItem g && g.def().id().equals(gun);
    }

    private static float beamMode(Entity holder) {
        return holds(holder, ZOMG) && Guns.state(((LivingEntity) holder).getMainHandItem()).mode() == GunDef.FireMode.AUTO ? 1 : 0;
    }

    private static float power(Entity holder) {
        float now = now();
        float[] p = POWER.computeIfAbsent(holder.getId(), id -> new float[]{0, now, beamMode(holder), 0, 0});
        float step = Math.clamp((now - p[1]) * 5, 0, 1);
        p[0] += ((GunFx.isHeldFiring(holder) ? 1 : 0) - p[0]) * step;
        p[2] += ((now < p[4] ? p[3] : beamMode(holder)) - p[2]) * Math.clamp((now - p[1]) * 9, 0, 1);
        p[1] = now;
        return p[0];
    }

    @Override
    public void overlay() {
        Gun gun = hand;
        hand = null;
        if (gun != null && shader != null) {
            draw(List.of(gun), true, Minecraft.getInstance().gameRenderer.getMainCamera().rotation());
        }
    }

    private static void level(RenderLevelStageEvent event) {
        if (scanBody != null && !FeedPass.active()) {
            NtmScanner.level(event, FOLLY, scanBody, now());
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        if (shader != null && !WORLD.isEmpty()) {
            draw(WORLD, false, event.getCamera().rotation());
        }
        WORLD.clear();
        float now = now();
        POWER.values().removeIf(p -> Math.abs(now - p[1]) > 2);
        SHOTS.values().removeIf(at -> Math.abs(now - at) > 2);
    }

    private static void draw(List<Gun> guns, boolean inHand, Quaternionf camera) {
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        shader.safeGetUniform("Seconds").set(now());
        for (Gun gun : guns) {
            if (gun.id.equals(FOLLY)) {
                sight(gun.at, inHand);
            } else if (gun.id.equals(ZOMG)) {
                shader.safeGetUniform("Aim").set(gun.left);
                shader.safeGetUniform("Centre").set(gun.mode, gun.winding);
                shader.setSampler("Canister", Minecraft.getInstance().getTextureManager().getTexture(CANISTER));
                // the model's black screen face, just proud of it
                quad(IMFE, gun.power, gun.at.transformPosition(new Vector3f(-1.4813F, 0.7657F, 0.0049F + 3.0297F)),
                        gun.at.transformDirection(new Vector3f(0.6604F, 0, 0)), gun.at.transformDirection(new Vector3f(0, 0.4386F, -0.0773F)));
            } else {
                egon(gun, camera);
            }
        }
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
    }

    /** Collimated: the reticle stays on the bore line wherever the eye is, held inside the glass when far off it. */
    private static void sight(Matrix4f at, boolean inHand) {
        Vector3f eye = at.invert(new Matrix4f()).transformPosition(new Vector3f());
        float away = eye.z - WINDOW.z;
        if (away < 0.05F) {
            return;  // seen from the front
        }
        shader.safeGetUniform("Centre").set(held((eye.x - WINDOW.x) / WINDOW_X), held((eye.y - WINDOW.y) / WINDOW_Y));
        shader.safeGetUniform("Span").set(WINDOW_X / away, WINDOW_Y / away);
        boolean world = inHand && NtmScanner.feed(shader);
        pane(at, world ? 1 : 0);
        if (world) {  // the picture was taken before the gun was drawn: only where no gun shows through, the depth there still clear
            GL11.glDepthRange(1, 1);
            pane(at, 2);
            GL11.glDepthRange(0, 1);
        }
    }

    private static void pane(Matrix4f at, float power) {
        quad(SIGHT, power, at.transformPosition(new Vector3f(WINDOW).add(-WINDOW_X, -WINDOW_Y, 0)),
                at.transformDirection(new Vector3f(2 * WINDOW_X, 0, 0)), at.transformDirection(new Vector3f(0, 2 * WINDOW_Y, 0)));
    }

    private static float held(float off) {
        return 0.3F * (float) Math.tanh(off / 0.3F);
    }

    private static void egon(Gun gun, Quaternionf camera) {
        // egon_hose.obj's Screen face, just proud of it
        quad(SCOPE, gun.power, gun.at.transformPosition(new Vector3f(1.219F, 0.435F, -0.117F)),
                gun.at.transformDirection(new Vector3f(0.4375F, 0, 0)), gun.at.transformDirection(new Vector3f(0, 0.219F, -0.379F)));
        Vector3f lamp = gun.at.transformPosition(new Vector3f(1.815F, 0.6F, -0.5F));
        float size = 0.8F * gun.at.getScale(new Vector3f()).x;
        Vector3f right = camera.transform(new Vector3f(size, 0, 0)), up = camera.transform(new Vector3f(0, size, 0));
        lamp.sub(new Vector3f(right).add(up).mul(0.5F)).add(camera.transform(new Vector3f(0, 0, size * 0.3F)));
        quad(LAMP, gun.power, lamp, right, up);
    }

    private static void quad(int look, float power, Vector3f from, Vector3f right, Vector3f up) {
        shader.safeGetUniform("Look").set(look);
        shader.safeGetUniform("Power").set(power);
        RenderSystem.setShader(() -> shader);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        for (int k = 0; k < 4; k++) {
            int u = k == 1 || k == 2 ? 1 : 0, v = k > 1 ? 1 : 0;
            b.addVertex(from.x + right.x * u + up.x * v, from.y + right.y * u + up.y * v, from.z + right.z * u + up.z * v).setUv(u, v);
        }
        BufferUploader.drawWithShader(b.buildOrThrow());
    }

    /** Game seconds: pauses and slows with it, and stands still with a held clip. */
    private static float now() {
        if (LocalGun.previewHeld()) {
            return LocalGun.now(0);
        }
        return GunFx.now(Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true));
    }
}
