package com.wf.wfntm.gun.client;

import com.hbm.client.render.projectile.TracerRegistry;
import com.hbm.entity.projectile.EntityBulletBeamBase;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.wf.ahf.stance.AhfStance;
import com.wf.ahf.stance.Rest;
import com.wf.ahf.stance.StanceState;
import com.wf.gemrender.light.LightSink;
import com.wf.gemrender.light.Lights;
import com.wf.mineassault.aim.Recoil;
import com.wf.mineassault.fx.client.GunFx;
import com.wf.mineassault.fx.client.MuzzleFx;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.GunLogic;
import com.wf.mineassault.gun.client.LocalGun;
import com.wf.mineassault.gun.client.ViewPort;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.wflib.cam.api.client.FeedPass;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.gun.NtmImfe;
import com.wf.wfntm.gun.NtmTau;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

/** The ZOMG's beam and shot, drawn every frame, the recoil of both, and its charge hum and beam sound, which stop when the trigger does. */
public final class NtmImfeClient {
    private static final int PINK = 0xFF366A, PURPLE = 0xA040FF, WHITE = 0xFFF0F6;
    private static final int SIDES = 20;
    /** The beam's size, 1 = a 0.3 m glow round a 0.05 m core. */
    private static final float WIDE = 4;
    /** Recoil standing: degrees a full charge throws the view up, degrees a second the beam climbs. */
    private static final float SHOT_CLIMB = 15, BEAM_CLIMB = 11;
    private static final Map<Integer, Loop> BEAMS = new HashMap<>();
    private static Loop hum, ready;
    /** View turn still owed (pitch, yaw) and to be given back, degrees; beam 0..1; camera shake 0..1. */
    private static final float[] kick = new float[2];
    private static float settle, push, shake, recoiled, scorched, lastCharge;
    @Nullable
    private static ShaderInstance warp, glow;
    /** The world behind the beams: the screen's, a scope's or camera feed's. */
    @Nullable
    private static TextureTarget scene, feedScene;
    /** Camera of the pass being drawn. */
    private static Camera view;
    /** How far that pass zooms in over a plain view; 1 on the screen itself. */
    private static float zoom = 1;

    private NtmImfeClient() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(NtmImfeClient::tick);
        NeoForge.EVENT_BUS.addListener(NtmImfeClient::render);
        NeoForge.EVENT_BUS.addListener(NtmImfeClient::recoil);
        NeoForge.EVENT_BUS.addListener(NtmImfeClient::rumble);
        NtmDissolve.init();
        NtmScorch.init();
        Lights.register(NtmImfeClient::shine);
        TracerRegistry.setBeamRenderer(NtmImfe.SHOT.id, (state, pose, sink) -> {
        });  // drawn below
    }

    static void shaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "beam_warp"), DefaultVertexFormat.POSITION_TEX_COLOR), s -> warp = s);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "beam_glow"), DefaultVertexFormat.POSITION_COLOR), s -> glow = s);
        NtmScorch.shaders(event);
    }

    /** The server took blocks out. */
    public static void vaporised(NtmImfe.Vaporise p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        NtmScorch.burst(mc.level, p.hit(), p.blast(), GunFx.now(mc.getTimer().getGameTimeDeltaPartialTick(true)));
        NtmDissolve.blocks(p.blocks(), p.states().stream().map(Block::stateById).toList(), p.hit(), p.dir());
    }

    /** What beams, shots and a held charge throw on the world: lights strung along the line, brightest at its ends. */
    private static void shine(LightSink sink, float pt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        float now = GunFx.now(pt), flicker = 1 + 0.12F * (float) Math.sin(now * 47) + 0.08F * (float) Math.sin(now * 29);
        beams(mc, pt).forEach(s -> string(sink, s, flicker));
        shots(mc, pt).forEach(s -> string(sink, s, 5 * (1 - s.age) * (1 - s.age) * (0.7F + 0.6F * chance(s.seed, (int) (now * 24), 0))));
        float charge = charge(mc.player);
        Vec3 muzzle = charge > 0 && !firing(mc.player) ? muzzle(mc.player, pt) : null;
        if (muzzle != null) {
            sink.point(muzzle.x, muzzle.y, muzzle.z, 8, PINK, 3 * charge * charge * flicker, true, false, 1.5F);
        }
    }

    private static void string(LightSink sink, Beam s, float much) {
        Vec3 along = s.to.subtract(s.from);
        double length = along.length();
        if (length < 0.01) {
            return;
        }
        Vec3 dir = along.scale(1 / length), end = s.to.subtract(dir.scale(Math.min(length / 2, 0.6)));
        sink.point(end.x, end.y, end.z, 16, PINK, 12 * much, true, false, 1.5F);
        double at = 1.5;
        for (int i = 0; i < 6 && at < length - 2; i++, at += 4 + 1.5 * i) {
            Vec3 p = s.from.add(dir.scale(at));
            sink.point(p.x, p.y, p.z, 13, i % 2 == 0 ? PINK : PURPLE, 3.5F * much, true, false, 2);
        }
    }

    private static boolean holds(LivingEntity e) {
        return e.isAlive() && e.getMainHandItem().getItem() instanceof GunItem g && g.def().id().equals(NtmImfe.GUN);
    }

    /** The local player's trigger charge 0..1; 0 for everyone else, whose trigger is not known here. */
    static float charge(Entity holder) {
        Minecraft mc = Minecraft.getInstance();
        if (holder != mc.player || mc.screen != null || mc.player.isSpectator() || !LocalGun.triggerHeld() || !holds(mc.player)) {
            return 0;
        }
        ItemStack stack = mc.player.getMainHandItem();
        return GunLogic.roundsLeft(((GunItem) stack.getItem()).def(), LocalGun.state(stack)) > 0 ? LocalGun.triggerProgress() : 0;
    }

    private static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            BEAMS.clear();
            hum = ready = null;
            return;
        }
        BEAMS.values().removeIf(beam -> {
            if (firing(beam.player)) {
                return beam.isStopped();
            }
            play(beam.player, "imfe.end", false, () -> true);
            return true;
        });
        for (Player p : mc.level.players()) {
            if (firing(p) && !BEAMS.containsKey(p.getId())) {
                play(p, "imfe.start", false, () -> true);
                BEAMS.put(p.getId(), play(p, "imfe.beam", true, () -> firing(p)));
            }
        }
        float charge = charge(mc.player);
        if (charge > 0) {
            lastCharge = charge;
        }
        if (firing(mc.player)) {
            shove(mc.player, 0.035, hold(mc.player, ((GunItem) mc.player.getMainHandItem().getItem()).def()));
        }
        boolean charging = charge > 0 && !firing(mc.player);
        if (!charging) {
            hum = ready = null;  // each has let go by itself
        } else if (hum == null) {
            hum = play(mc.player, "imfe.charge", false, () -> charge(mc.player) > 0 && !firing(mc.player));
        } else if (ready == null && charge(mc.player) >= 1) {
            ready = play(mc.player, "imfe.ready", true, () -> charge(mc.player) > 0 && !firing(mc.player));
        }
    }

    private static boolean firing(Player p) {
        return holds(p) && GunFx.isHeldFiring(p);
    }

    private static Loop play(Player p, String event, boolean loops, BooleanSupplier on) {
        Loop loop = new Loop(p, event, loops, on);
        Minecraft.getInstance().getSoundManager().play(loop);
        return loop;
    }

    /** Follows its player while {@code on}, then fades out in a quarter second; a beam swells in under its start. */
    private static final class Loop extends AbstractTickableSoundInstance {
        private final Player player;
        private final BooleanSupplier on;

        Loop(Player player, String event, boolean loops, BooleanSupplier on) {
            super(SoundEvent.createFixedRangeEvent(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, event), 96),
                    SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
            this.player = player;
            this.on = on;
            looping = loops;
            delay = 0;
            volume = event.equals("imfe.beam") ? 0.1F : 1;
            place();
        }

        private void place() {
            x = player.getX();
            y = player.getEyeY();
            z = player.getZ();
        }

        @Override
        public void tick() {
            place();
            if (player.isRemoved() || !on.getAsBoolean()) {
                volume -= 0.2F;
                if (volume <= 0) {
                    stop();
                }
            } else if (volume < 1) {
                volume = Math.min(1, volume + 0.12F);
            }
        }
    }

    /** The local player fired: thrown up and back, as hard as the charge. */
    static void shot(Entity shooter, GunDef def) {
        Minecraft mc = Minecraft.getInstance();
        if (shooter != mc.player) {
            return;
        }
        float hold = hold(mc.player, def), much = Math.max(0.25F, lastCharge);
        kick[0] -= SHOT_CLIMB * much * hold;
        kick[1] += SHOT_CLIMB * 0.35F * much * hold * (2 * mc.player.getRandom().nextFloat() - 1);
        settle = 0.45F * SHOT_CLIMB * much * hold;
        shake = much * (0.4F + 0.6F * hold);
        shove(mc.player, 0.6 * much, hold);
    }

    /** Share of the recoil that gets through: 1 standing, least prone on the bipod (the def's {@code recoil}). */
    private static float hold(Player p, GunDef def) {
        StanceState st = AhfStance.get(p);
        return Recoil.brace(def.recoil(), AhfStance.posture(p), st == null ? Rest.NONE : st.rest());
    }

    private static void shove(Player p, double much, float hold) {
        if (p.onGround() && !p.isPassenger()) {
            Vec3 back = p.getLookAngle().multiply(-1, 0, -1).scale(much * hold * hold);
            p.push(back.x, 0, back.z);
        }
    }

    /** View turned by the frame, never by the tick, so the climb stays smooth. */
    private static void recoil(RenderFrameEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.isPaused()) {
            return;
        }
        float now = GunFx.now(event.getPartialTick().getGameTimeDeltaPartialTick(false)), dt = Math.clamp(now - recoiled, 0, 0.1F);
        recoiled = now;
        boolean firing = firing(p);
        push += ((firing ? 1 : 0) - push) * (1 - (float) Math.exp(-dt / (firing ? 0.12F : 0.06F)));
        float pitch = kick[0] * (1 - (float) Math.exp(-dt / 0.05F)), yaw = kick[1] * (1 - (float) Math.exp(-dt / 0.05F));
        kick[0] -= pitch;
        kick[1] -= yaw;
        float back = settle * (1 - (float) Math.exp(-dt / 0.45F));
        settle -= back;
        pitch += back;
        shake *= (float) Math.exp(-dt / 0.28F);
        if (push > 0.01F && holds(p)) {
            float hold = hold(p, ((GunItem) p.getMainHandItem().getItem()).def()) * push * dt;
            pitch -= BEAM_CLIMB * hold * (1 + 0.45F * (float) Math.sin(now * 9.1) + 0.3F * (float) Math.sin(now * 5.3 + 1));
            yaw += BEAM_CLIMB * hold * (0.8F * (float) Math.sin(now * 3.1) + 0.6F * (float) Math.sin(now * 7.7 + 2));
        }
        if (Math.abs(pitch) + Math.abs(yaw) > 1.0e-4F) {
            float x = Math.clamp(p.getXRot() + pitch, -90, 90);
            p.xRotO += x - p.getXRot();
            p.yRotO += yaw;
            p.setXRot(x);
            p.setYRot(p.getYRot() + yaw);
        }
    }

    private static void rumble(ViewportEvent.ComputeCameraAngles event) {
        Player p = Minecraft.getInstance().player;
        if (p == null || push + shake < 0.01F) {
            return;
        }
        float now = GunFx.now((float) event.getPartialTick());
        event.setRoll(event.getRoll() + 0.45F * push * (float) (Math.sin(now * 41) + 0.6 * Math.sin(now * 67 + 1)) * 0.6F
                + 3.2F * shake * (float) Math.sin(now * 34));
    }

    private static void render(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || mc.level == null) {
            return;
        }
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Vec3 cam = event.getCamera().getPosition();
        float now = GunFx.now(pt);
        List<Beam> beams = beams(mc, pt), shots = shots(mc, pt);
        view = event.getCamera();
        zoom = FeedPass.active() ? Math.max(1, event.getProjectionMatrix().m11() * (float) Math.tan(Math.toRadians(35))) : 1;
        if (!FeedPass.active()) {
            scorch(mc, pt, now);
        }
        List<NtmDissolve.Gust> gusts = new ArrayList<>();
        beams.forEach(s -> gusts.add(new NtmDissolve.Gust(s.from, s.to, 1)));
        shots.forEach(s -> gusts.add(new NtmDissolve.Gust(s.from, s.to, 2 * (1 - s.age))));
        NtmDissolve.grains(event.getCamera(), now, gusts);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        boolean lines = warp != null && glow != null && !(beams.isEmpty() && shots.isEmpty());
        TextureTarget behind = lines ? warp(mc, cam, beams, shots, now) : null;
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (Beam s : beams) {
            beam(b, cam, s.from, s.to, WIDE * (1 + 0.10F * (float) Math.sin(now * 47) + 0.06F * (float) Math.sin(now * 29)), 1, now);
        }
        for (Beam s : shots) {
            blast(b, cam, s, now);
        }
        float charge = charge(mc.player);
        Vec3 muzzle = charge > 0 && !firing(mc.player) ? muzzle(mc.player, pt) : null;
        if (muzzle != null) {
            straining(b, cam, muzzle, mc.player.getViewVector(pt), charge, now);
        }
        MeshData mesh = b.build();
        if (mesh != null) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();  // additive would wash the pink out against the sky
            if (lines) {
                glow.setSampler("SceneDepth", behind.getDepthTextureId());
            }
            RenderSystem.setShader(lines ? () -> glow : GameRenderer::getPositionColorShader);
            BufferUploader.drawWithShader(mesh);
            RenderSystem.disableBlend();
        }
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
    }

    /** Once a frame: every beam's mark on what it burns. */
    private static void scorch(Minecraft mc, float pt, float now) {
        float dt = Math.clamp(now - scorched, 0, 0.1F);
        scorched = now;
        for (Player p : mc.level.players()) {
            BlockHitResult hit = firing(p) ? struck(mc, p, pt) : null;
            if (hit == null || hit.getType() != HitResult.Type.BLOCK) {
                NtmScorch.lifted(p.getId());
            } else {
                NtmScorch.beam(mc.level, p.getId(), hit, hit.getLocation().distanceTo(p.getEyePosition(pt)), now, dt);
            }
        }
    }

    /** {@code age} 0..1 and {@code seed}: a shot's. */
    private record Beam(Vec3 from, Vec3 to, float age, int seed) {
    }

    private static List<Beam> beams(Minecraft mc, float pt) {
        List<Beam> out = new ArrayList<>();
        for (Player p : mc.level.players()) {
            Vec3 from = firing(p) ? muzzle(p, pt) : null;
            if (from != null) {
                out.add(new Beam(from, struck(mc, p, pt).getLocation(), 0, 0));
            }
        }
        return out;
    }

    private static List<Beam> shots(Minecraft mc, float pt) {
        List<Beam> out = new ArrayList<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof EntityBulletBeamBase shot && shot.hasRenderState() && shot.getBulletConfig() == NtmImfe.SHOT) {
                out.add(new Beam(shot.position(), new Vec3(shot.beamEndX, shot.beamEndY, shot.beamEndZ),
                        Math.clamp((shot.tickCount + pt) / NtmImfe.SHOT.expires, 0, 1), shot.getId()));
            }
        }
        return out;
    }

    @Nullable
    private static Vec3 muzzle(Player p, float pt) {
        return MuzzleFx.drawnMuzzle(p, ((GunItem) p.getMainHandItem().getItem()).def(), pt, 0.05);
    }

    /** Where the beam stops: it goes through everything but blocks. */
    private static BlockHitResult struck(Minecraft mc, Player p, float pt) {
        float[] off = new float[2];
        if (p == mc.player) {
            LocalGun.offset(mc, pt, off);
            ViewPort.get().turnLag(off);
        }
        Vec3 eye = p.getEyePosition(pt);
        Vec3 to = eye.add(Vec3.directionFromRotation(p.getViewXRot(pt) + off[1], p.getViewYRot(pt) + off[0]).scale(NtmTau.RANGE));
        return p.level().clip(new ClipContext(eye, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
    }

    /** The world behind the beams drawn again, bent (beam_warp.fsh); returns the copy it was drawn from. */
    private static TextureTarget warp(Minecraft mc, Vec3 cam, List<Beam> beams, List<Beam> shots, float now) {
        RenderTarget main = mc.getMainRenderTarget();
        TextureTarget copy;
        if (FeedPass.active()) {
            copy = feedScene = NtmScanner.sized(feedScene, main);
        } else {
            copy = scene = NtmScanner.sized(scene, main);
        }
        NtmScanner.copy(main, copy, GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (Beam s : beams) {
            bend(b, cam, s, 0.75F * WIDE, 1);
            bubble(b, cam, s.to.subtract(s.to.subtract(s.from).normalize().scale(0.4)), 0.55F * WIDE, 1);
        }
        for (Beam s : shots) {
            float left = 1 - s.age;
            bend(b, cam, s, 2 + 5 * s.age, 1.4F * left);
            bubble(b, cam, s.to.subtract(s.to.subtract(s.from).normalize().scale(0.4)), 2 + 7 * s.age, 1.4F * left);
        }
        MeshData mesh = b.build();
        if (mesh != null) {
            warp.setSampler("Scene", copy.getColorTextureId());
            warp.setSampler("SceneDepth", copy.getDepthTextureId());
            warp.safeGetUniform("Seconds").set(now % 3600);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(() -> warp);
            BufferUploader.drawWithShader(mesh);
            RenderSystem.disableBlend();
        }
        return copy;
    }

    private static void bend(BufferBuilder b, Vec3 cam, Beam s, float half, float strength) {
        Vec3 along = s.to.subtract(s.from);
        double length = along.length();
        if (length < 0.01) {
            return;
        }
        Vec3 dir = along.scale(1 / length), mid = null, side = null;
        double was = 0;
        float before = 0, wide = 0;
        for (int i = 0; i <= 32; i++) {
            double at = length * i * i / (32 * 32);
            Vec3 m = s.from.add(dir.scale(at)).subtract(cam);
            float reach = (float) (half * opened(at) * slim(m));
            Vec3 n = across(dir, m, reach);
            float here = Math.min(1, strength) * (float) Math.min(1, Math.min(at, length - at) / Math.min(1.5, length / 2));  // tapers at both ends
            if (mid != null) {
                bent(b, mid.subtract(side), was, -wide, before);
                bent(b, mid.add(side), was, wide, before);
                bent(b, m.add(n), at, reach, here);
                bent(b, m.subtract(n), at, -reach, here);
            }
            mid = m;
            side = n;
            was = at;
            before = here;
            wide = reach;
        }
    }

    private static void bubble(BufferBuilder b, Vec3 cam, Vec3 at, float radius, float strength) {
        Vec3 c = at.subtract(cam), right = new Vec3(view.getLeftVector()).scale(radius), up = new Vec3(view.getUpVector()).scale(radius);
        for (int i = 0; i < SIDES; i++) {
            double a = Math.PI * 2 * i / SIDES, z = Math.PI * 2 * (i + 1) / SIDES;
            bent(b, c, -1, 0, strength);
            bent(b, c, -1, 0, strength);
            bent(b, c.add(right.scale(Math.cos(a))).add(up.scale(Math.sin(a))), -1, 1, strength);
            bent(b, c.add(right.scale(Math.cos(z))).add(up.scale(Math.sin(z))), -1, 1, strength);
        }
    }

    private static void bent(BufferBuilder b, Vec3 p, double along, float across, float strength) {
        b.addVertex((float) p.x, (float) p.y, (float) p.z).setUv((float) along, across).setColor(1, 1, 1, Math.min(1, strength));
    }

    /** Pink glow, two purple strands wound round it, white core; {@code wide} scales it, {@code alpha} fades it. */
    private static void beam(BufferBuilder b, Vec3 cam, Vec3 from, Vec3 to, float wide, float alpha, float now) {
        Vec3 along = to.subtract(from);
        double length = along.length();
        if (length < 0.01 || alpha <= 0) {
            return;
        }
        Vec3 dir = along.scale(1 / length), u = beside(dir), v = dir.cross(u);
        ribbon(b, cam, from, dir, length, 0.30F * wide, PINK, 0.45F * alpha, null, null, 0, now);
        ribbon(b, cam, from, dir, length, 0.13F * wide, PINK, alpha, null, null, 0, now);
        for (int k = 0; k < 2; k++) {
            ribbon(b, cam, from, dir, Math.min(length, 16), 0.022F * wide, PURPLE, 0.8F * alpha, u.scale(0.09 * wide), v.scale(0.09 * wide),
                    (float) Math.PI * k, now);
        }
        ribbon(b, cam, from, dir, length, 0.055F * wide, WHITE, alpha, null, null, 0, now);
        flare(b, cam, from, 0.06F * wide, alpha);
        flare(b, cam, to.subtract(dir.scale(Math.min(length, 0.4))), 0.32F * wide, alpha);  // small: what it burns must show
    }

    /** The charged shot: a lance far wider than the beam that tears itself apart in lightning and rings. */
    private static void blast(BufferBuilder b, Vec3 cam, Beam s, float now) {
        Vec3 along = s.to.subtract(s.from);
        double length = along.length();
        float left = 1 - s.age;
        if (length < 0.01 || left <= 0) {
            return;
        }
        Vec3 dir = along.scale(1 / length), u = beside(dir), v = dir.cross(u);
        int frame = (int) (now * 24);  // it jumps, as lightning does
        float flicker = 0.7F + 0.6F * chance(s.seed, frame, 0);
        beam(b, cam, s.from, s.to, (1.2F + 7 * left * left * left) * flicker, Math.min(1, left * 1.4F), now);
        for (int k = 0; k < 9; k++) {
            if (chance(s.seed + k, frame, 1) < 0.25F + 0.5F * s.age) {
                continue;  // this one is out
            }
            arc(b, cam, s.from, s.to, u, v, 0.3F + 1.3F * s.age, 0.5F, 0.02F + 0.05F * left, k % 3 == 0 ? WHITE : k % 3 == 1 ? PURPLE : PINK,
                    left, s.seed * 31 + k * 7 + frame * 131);
        }
        for (int k = 0; k < 6; k++) {  // torn hoops thrown off it
            double at = 6 + 5 * k + 3 * chance(s.seed, k, 2);
            float age = s.age * 2.2F - 0.12F * k;
            if (at < length && age > 0 && age < 1) {
                hoop(b, cam, s.from.add(dir.scale(at)), u, v, 0.4F + 2.4F * (float) Math.sqrt(age), 0.10F * (1.2F - age), k % 2 == 0 ? PURPLE : PINK,
                        1 - age, s.seed * 7 + k + frame * 53);
            }
        }
        Vec3 end = s.to.subtract(dir.scale(Math.min(length, 0.4)));
        flare(b, cam, end, (1.5F + 3.5F * left) * flicker, left);
        for (int k = 0; k < 10; k++) {
            Vec3 out = u.scale(chance(s.seed + k, frame, 3) - 0.5).add(v.scale(chance(s.seed + k, frame, 4) - 0.5)).subtract(dir.scale(0.3 * chance(s.seed + k, frame, 5)));
            arc(b, cam, end, end.add(out.normalize().scale(1.5 + 4 * chance(s.seed + k, frame, 6))), u, v, 0.35F, 0.4F, 0.06F * left, k % 2 == 0 ? PINK : PURPLE,
                    left, s.seed * 17 + k * 5 + frame * 71);
        }
    }

    /** The charge fighting its way out of the muzzle, worse the fuller it is. */
    private static void straining(BufferBuilder b, Vec3 cam, Vec3 muzzle, Vec3 dir, float charge, float now) {
        Vec3 u = beside(dir), v = dir.cross(u);
        int frame = (int) (now * 24);
        flare(b, cam, muzzle, (0.03F + 0.13F * charge) * (0.75F + 0.5F * chance(1, frame, 0)), charge);
        for (int k = 0; k < 6; k++) {
            if (chance(k, frame, 1) > 0.25F + 0.75F * charge) {
                continue;
            }
            double turn = Math.PI * 2 * chance(k, frame, 2), reach = (0.1 + 0.35 * chance(k, frame, 3)) * charge;
            Vec3 to = muzzle.add(u.scale(Math.cos(turn) * reach)).add(v.scale(Math.sin(turn) * reach)).add(dir.scale(0.5 * charge * chance(k, frame, 4)));
            arc(b, cam, muzzle, to, u, v, 0.06F, 0.06F, 0.008F, k % 2 == 0 ? PURPLE : PINK, 1, k * 13 + frame * 37);
        }
    }

    /** A jagged line that starts on {@code from} and strays up to {@code stray} m, a new way with every {@code seed}. */
    private static void arc(BufferBuilder b, Vec3 cam, Vec3 from, Vec3 to, Vec3 u, Vec3 v, float stray, float step, float half, int rgb, float alpha, int seed) {
        Vec3 along = to.subtract(from);
        double length = Math.min(along.length(), 70);
        int steps = Math.max(3, (int) (length / step));
        Vec3 dir = along.normalize(), last = null;
        for (int i = 0; i <= steps; i++) {
            double at = length * i / steps, off = stray * Math.min(1, at / (step * 4));
            Vec3 p = from.add(dir.scale(at)).add(u.scale(off * (2 * chance(seed, i, 0) - 1))).add(v.scale(off * (2 * chance(seed, i, 1) - 1))).subtract(cam);
            if (last != null) {
                Vec3 side = across(p.subtract(last), p, half * opened(at));
                for (int k = -1; k < 2; k += 2) {
                    put(b, last, rgb, alpha);
                    put(b, last.add(side.scale(k)), rgb, 0);
                    put(b, p.add(side.scale(k)), rgb, 0);
                    put(b, p, rgb, alpha);
                }
            }
            last = p;
        }
    }

    /** A ring of lightning with pieces missing. */
    private static void hoop(BufferBuilder b, Vec3 cam, Vec3 c, Vec3 u, Vec3 v, float radius, float half, int rgb, float alpha, int seed) {
        for (int i = 0; i < SIDES; i++) {
            if (chance(seed, i / 3, 8) > 0.4F) {
                Vec3 a = c.add(spoke(u, v, Math.PI * 2 * i / SIDES).scale(radius * (0.7 + 0.6 * chance(seed, i, 7)))),
                        z = c.add(spoke(u, v, Math.PI * 2 * (i + 1) / SIDES).scale(radius * (0.7 + 0.6 * chance(seed, (i + 1) % SIDES, 7))));
                arc(b, cam, a, z, u, v, 0.12F, 0.12F, half, rgb, alpha, seed + i * 11);
            }
        }
    }

    private static Vec3 spoke(Vec3 u, Vec3 v, double turn) {
        return u.scale(Math.cos(turn)).add(v.scale(Math.sin(turn)));
    }

    /** 0..1, always the same for the same three. */
    private static float chance(int a, int b, int c) {
        int h = a * 0x9E3779B1 ^ b * 0x85EBCA6B ^ (c + 1) * 0xC2B2AE35;
        h = (h ^ h >>> 15) * 0x2C1B3C6D;
        h = (h ^ h >>> 12) * 0x297A2D39;
        return (h >>> 8 & 0xFFFF) / 65535F;
    }

    private static Vec3 beside(Vec3 dir) {
        return dir.cross(Math.abs(dir.y) < 0.99 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize();
    }

    /** {@code half} m square to both a line running {@code dir} and the eye's way to {@code at}. */
    private static Vec3 across(Vec3 dir, Vec3 at, double half) {
        Vec3 s = dir.cross(at);
        return s.lengthSqr() < 1.0e-9 ? Vec3.ZERO : s.normalize().scale(half);
    }

    /** Narrow where it leaves the muzzle: up against the eye the glow would hide the beam. */
    private static double opened(double at) {
        return Math.min(1, 0.18 + at / 5) * (1 + at * 0.025);  // and wider far off, where it would thin to a thread
    }

    /** A beam's width at {@code m} off the eye in a zoomed picture, where the piece just past the muzzle would fill the lens. */
    private static double slim(Vec3 m) {
        return zoom <= 1 ? 1 : Math.clamp(m.length() / (5 * zoom), 0.02, Math.min(1, 2 / zoom));  // and end on, its whole length piles up there
    }

    /** A strip facing the eye, {@code rgb} down its middle and nothing at its edges; {@code u}, {@code v}: wound round the axis. */
    private static void ribbon(BufferBuilder b, Vec3 cam, Vec3 from, Vec3 dir, double length, float half, int rgb, float alpha,
                               @Nullable Vec3 u, @Nullable Vec3 v, float phase, float now) {
        int steps = u == null ? 24 : Math.max(8, (int) (length * 8));
        Vec3 mid = null, side = null;
        float was = 0;
        for (int i = 0; i <= steps; i++) {
            double at = u == null ? length * i * i / (steps * steps) : length * i / steps;  // short pieces near the muzzle
            Vec3 m = from.add(dir.scale(at)).subtract(cam);
            if (u != null) {
                double turn = at * 4 - now * 22 + phase, spread = Math.min(1, at / 4) * slim(m);
                m = m.add(u.scale(Math.cos(turn) * spread)).add(v.scale(Math.sin(turn) * spread));
            }
            double slim = slim(m);
            Vec3 s = across(dir, m, half * opened(at) * slim);
            // the strands thin out before they pile up into a disc; a wide glow starts faint, close to the eye
            float here = alpha * (float) (u != null ? Math.pow(1 - at / length, 1.5) : half > 0.5F ? Math.min(1, 0.15 + at / 6) * slim : 1);
            if (mid != null) {
                for (int k = -1; k < 2; k += 2) {
                    put(b, mid, rgb, was);
                    put(b, mid.add(side.scale(k)), rgb, 0);
                    put(b, m.add(s.scale(k)), rgb, 0);
                    put(b, m, rgb, here);
                }
            }
            mid = m;
            side = s;
            was = here;
        }
    }

    private static void flare(BufferBuilder b, Vec3 cam, Vec3 at, float radius, float alpha) {
        Vec3 c = at.subtract(cam), right = new Vec3(view.getLeftVector()).scale(radius), up = new Vec3(view.getUpVector()).scale(radius);
        for (int layer = 0; layer < 2; layer++) {
            double size = layer == 0 ? 1 : 0.45;
            for (int i = 0; i < SIDES; i++) {
                double a = Math.PI * 2 * i / SIDES, z = Math.PI * 2 * (i + 1) / SIDES;
                put(b, c, layer == 0 ? PINK : WHITE, alpha);
                put(b, c, layer == 0 ? PINK : WHITE, alpha);
                put(b, c.add(right.scale(Math.cos(a) * size)).add(up.scale(Math.sin(a) * size)), PINK, 0);
                put(b, c.add(right.scale(Math.cos(z) * size)).add(up.scale(Math.sin(z) * size)), PINK, 0);
            }
        }
    }

    private static void put(BufferBuilder b, Vec3 p, int rgb, float alpha) {
        b.addVertex((float) p.x, (float) p.y, (float) p.z).setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, (int) (alpha * 255));
    }
}
