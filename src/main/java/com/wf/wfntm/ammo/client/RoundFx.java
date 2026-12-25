package com.wf.wfntm.ammo.client;

import com.hbm.client.render.projectile.BeamProjectileRenderer;
import com.hbm.client.render.projectile.TracerRegistry;
import com.hbm.entity.grenade.EntityGrenadeUniversal;
import com.hbm.items.weapon.grenade.ItemGrenadeFilling;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.wf.mineassault.fx.client.MuzzleFx;
import com.wf.mineassault.gun.GunItem;
import com.wf.wflib.fx.api.WFLights;
import com.wf.wflib.round.api.RoundEnd;
import com.wf.wflib.round.api.client.ClientRounds;
import com.wf.wflib.round.api.client.RoundObserver;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.ammo.NtmAmmo;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Shader-drawn ({@code wfntm:round_fx}) flight and impact of NTM ammunition: thin tracers from the drawn muzzle, energy
 * beams with their burn, lightning, rocket motors with smoke, and the plasma grenade's ball. Recipe of Fallout 3 / New
 * Vegas projectile records (docs/weapon-fx-and-recoil-research.md); every look is procedural.
 */
@EventBusSubscriber(modid = WfNtm.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class RoundFx implements RoundObserver {
    /** {@code Look} of the shader. */
    private static final int STREAK = 0, LASER = 1, BOLT = 2, FLASH = 3, BURN = 4, MOTOR = 5, SMOKE = 6, PLASMA = 7,
            DROPS = 8, RING = 9, GAUSS = 10;
    /** Surfaces first, light last. */
    private static final int[] ORDER = {BURN, RING, SMOKE, MOTOR, STREAK, LASER, BOLT, GAUSS, PLASMA, DROPS, FLASH};
    /** Tracer: seconds of flight a glowing round smears over, and its cap in metres. */
    private static final double SMEAR = 0.012, MAX_STREAK = 9;
    /** Half-width of anything thin, x distance: about a pixel at 1080p and 70 degrees. */
    private static final double MIN_ANGLE = 0.0011, MAX_ANGLE = 0.0028;
    /** Cosine: a gun turned further than this (25 degrees) from its beam lets go of it. */
    private static final double MAX_TURN = 0.9;
    private static final int PLASMA_RGB = 0x4CFF5A, TESLA_RGB = 0x7FB8FF;
    private static final float TINT_S = 0.7F;

    enum Kind { TRACER, ENERGY, ROCKET }

    record Style(Kind kind, int rgb) {
    }

    private static final class Beam {
        Vec3 from;
        /** Null until the shot has flown. */
        @Nullable
        Vec3 to;
        final int look, rgb;
        final float half, life;
        final double born;
        /** Whose gun its start stays on while it glows; null = stays put. */
        @Nullable
        LivingEntity holder;

        Beam(Vec3 from, @Nullable Vec3 to, int look, int rgb, float half, float life) {
            this.from = from;
            this.to = to;
            this.look = look;
            this.rgb = rgb;
            this.half = half;
            this.life = life;
            this.born = now(1);
        }
    }

    /** {@code normal} null = faces the camera. Radius eases from {@code r0} to {@code r1}. {@code on}: at that beam's start. */
    private record Spot(int look, @Nullable Beam on, Vec3 at, @Nullable Vec3 normal, int rgb, float r0, float r1, float strength,
                        double born, float life, double rise) {
    }

    private static final Map<ResourceLocation, Style> STYLES = new HashMap<>();
    /** By round identity: its key changes when the server adopts a prediction. */
    private static final Map<ClientRounds.Round, Beam> ROUND_BEAMS = new WeakHashMap<>();
    private static final Map<ClientRounds.Round, String> GUNS = new WeakHashMap<>();
    /** Beams the local player's shots drew at once, by shot. */
    private static final Map<Integer, Beam> PREDICTED = new HashMap<>();
    private static final Map<Integer, Beam> NTM_BEAMS = new HashMap<>();
    private static final List<Beam> BEAMS = new ArrayList<>();
    private static final List<Spot> SPOTS = new ArrayList<>();
    private static final FloatArrayList[] POINTS = new FloatArrayList[ORDER.length];
    private static final IntArrayList[] COLOURS = new IntArrayList[ORDER.length];
    private static double tintAt = -10;
    private static float tint;
    @Nullable
    private static ShaderInstance shader;

    static {
        for (int i = 0; i < ORDER.length; i++) {
            POINTS[i] = new FloatArrayList();
            COLOURS[i] = new IntArrayList();
        }
    }

    private RoundFx() {
    }

    static void style(ResourceLocation variant, Style style) {
        STYLES.put(variant, style);
    }

    static boolean styled(ResourceLocation variant) {
        return STYLES.containsKey(variant);
    }

    @SubscribeEvent
    static void setup(FMLClientSetupEvent event) {
        ClientRounds.OBSERVERS.register(NtmAmmo.rl("round_fx"), 0, new RoundFx());
        NeoForge.EVENT_BUS.addListener(RoundFx::level);
        NeoForge.EVENT_BUS.addListener(RoundFx::left);
        NeoForge.EVENT_BUS.addListener(RoundFx::screen);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            BEAMS.clear();
            SPOTS.clear();
            NTM_BEAMS.clear();
            PREDICTED.clear();
        });
    }

    /** After NTM filled its table: its own beam entities (tesla and tau cannon, turrets, jetpack, laser grenade) draw the same way. */
    @SubscribeEvent
    static void ntmBeams(FMLLoadCompleteEvent event) {
        event.enqueueWork(() -> {
            for (String s : new String[]{"energy_tesla", "energy_tesla_overcharge", "energy_tesla_ir"}) {
                ntmBeam(s, BOLT, TESLA_RGB, 0.9F, 0.4F);
            }
            ntmBeam("energy_tesla_ir_sub", BOLT, TESLA_RGB, 0.6F, 0.4F);
            for (String s : new String[]{"", "_overcharge", "_ir"}) {
                ntmBeam("energy_las" + s, LASER, 0xFF2A18, 0.16F, 0.35F);
                ntmBeam("energy_emerald" + s, LASER, 0x30FF40, 0.16F, 0.35F);
                ntmBeam("energy_lacunae" + s, LASER, 0xB840FF, 0.13F, 0.3F);
            }
            ntmBeam("grenade_laser", LASER, 0xFF2A18, 0.16F, 0.35F);
            ntmBeam("tau_uranium", GAUSS, 0xFF9A14, 0.36F, 0.4F);
            ntmBeam("tau_uranium_charge", GAUSS, 0xFFBE48, 0.58F, 0.7F);
        });
    }

    @SubscribeEvent
    static void shaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(), NtmAmmo.rl("round_fx"),
                DefaultVertexFormat.POSITION_TEX_COLOR), s -> shader = s);
    }

    /** Game seconds; {@code pt} 1 = this tick's end, what events spawn at. */
    private static double now(float pt) {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? 0 : (level.getGameTime() % 72000 + pt) / 20.0;
    }

    /** Path of the gun that fired {@code r}, remembered from its first sight; empty for turrets and strangers. */
    static String gun(ClientRounds.Round r) {
        return GUNS.computeIfAbsent(r, k -> {
            ClientLevel level = Minecraft.getInstance().level;
            Entity e = level == null ? null : level.getEntity(r.shooterId());
            return e instanceof LivingEntity l && l.getMainHandItem().getItem() instanceof GunItem g
                    ? g.def().id().getPath() : "";
        });
    }

    private static void ntmBeam(String config, int look, int rgb, float half, float life) {
        TracerRegistry.setBeamRenderer(dev.golem.core.Ids.of("hbm", config), (state, pose, sink) ->
                ntmBeam(state, pose, look, rgb, half, life));
    }

    private static Vec3 start(PoseStack pose) {
        Vector3f o = pose.last().pose().getTranslation(new Vector3f());
        return Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().add(o.x, o.y, o.z);
    }

    /**
     * The server fires tau and tesla beams from the gun's true muzzle; first person draws the gun at its own FOV, so on
     * screen that is off the barrel. The local player's own beam starts at the drawn muzzle, like a predicted round.
     */
    private static Vec3 drawnStart(Vec3 from, float pt) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !(p.getMainHandItem().getItem() instanceof GunItem g)
                || !g.def().mechanics().features().containsKey(NtmAmmo.rl("tau"))
                && !g.def().mechanics().features().containsKey(NtmAmmo.rl("tesla"))) {
            return from;
        }
        return onGun(p, from, pt);
    }

    /** {@code holder}'s drawn muzzle, unless none is drawn or it is over a block from {@code from}: then {@code from}. */
    private static Vec3 onGun(LivingEntity holder, Vec3 from, float pt) {
        Vec3 drawn = holder.getMainHandItem().getItem() instanceof GunItem g ? MuzzleFx.drawnMuzzle(holder, g.def(), pt, 0) : null;
        return drawn != null && drawn.distanceToSqr(from) <= 1 ? drawn : from;
    }

    /** Keeps a glowing beam on the gun that moves on, until the gun is dropped or turns away from the line. */
    private static void follow(Beam b, float pt) {
        if (b.holder == null) {
            return;
        }
        Vec3 from = onGun(b.holder, b.from, pt), line = b.to == null ? Vec3.ZERO : b.to.subtract(from);
        if (from == b.from || line.lengthSqr() > 1 && line.normalize().dot(b.holder.getViewVector(pt)) < MAX_TURN) {
            b.holder = null;
        } else {
            b.from = from;
        }
    }

    private static void ntmBeam(BeamProjectileRenderer.State state, PoseStack pose, int look, int rgb, float half,
                                float life) {
        // 250 = the length NTM draws until its measured one arrives
        if (state.length <= 0 || state.length >= 250 && state.age < 2) {
            return;
        }
        Vec3 from = start(pose);
        Vec3 to = from.add(Vec3.directionFromRotation(state.pitch, state.yaw).scale(state.length));
        Vec3 drawn = drawnStart(from, state.partialTicks);
        if (NTM_BEAMS.containsKey(state.entityId)) {
            return;
        }
        Beam beam = new Beam(drawn, to, look, rgb, half, life);
        beam.holder = drawn != from ? Minecraft.getInstance().player : null;
        NTM_BEAMS.put(state.entityId, beam);
        BEAMS.add(beam);
        boolean heavy = half > 0.4F;
        muzzle(beam, heavy ? 0.9F : 0.4F);
        if (state.length < 249) {
            impact(to, null, rgb, heavy ? 2 : 1);
        }
    }

    // ---- flight

    /**
     * The server's own version of a shot whose prediction has already hit something: WFLib flies it as a new round when
     * its line is another (its spread differs), but the shot has been drawn.
     */
    private static boolean drawn(ClientRounds.Round r) {
        LocalPlayer p = Minecraft.getInstance().player;
        return !r.local() && p != null && r.shooterId() == p.getId() && PREDICTED.containsKey(r.seq());
    }

    private static Beam beam(ClientRounds.Round r, Style s) {
        return ROUND_BEAMS.computeIfAbsent(r, k -> {
            if (drawn(r)) {
                return PREDICTED.get(r.seq());
            }
            String variant = r.preset().id().getPath();
            int rgb = switch (gun(r)) {
                case "gun_laser_pistol_morning_glory" -> 0x30FF40;
                case "gun_minigun_lacunae" -> 0xB840FF;
                default -> s.rgb;
            };
            Vec3 from = r.age() <= 1 ? r.renderPosition(0) : r.origin();
            Beam b = new Beam(from, null, LASER, rgb, variant.endsWith("overcharge") ? 0.22F : 0.16F, 0.35F);
            ClientLevel level = Minecraft.getInstance().level;
            b.holder = level != null && level.getEntity(r.shooterId()) instanceof LivingEntity e
                    && onGun(e, from, 1) != from ? e : null;
            BEAMS.add(b);
            if (r.local()) {
                PREDICTED.put(r.seq(), b);
            }
            muzzle(b, 0.4F);
            return b;
        });
    }

    @Override
    public void tick(ClientRounds.Round r) {
        Style s = STYLES.get(r.preset().id());
        if (s == null) {
            return;
        }
        if (s.kind == Kind.ENERGY) {
            Beam b = beam(r, s);
            if (!drawn(r) && r.age() > 0) {
                b.to = r.position();
            }
        } else if (s.kind == Kind.ROCKET) {
            Vec3 step = r.position().subtract(r.previous());
            double length = step.length(), born = now(1);
            for (double d = 0; d < length; d += 0.9) {
                spot(SMOKE, r.previous().add(step.scale(d / length)), null, 0xFF9A50, 0.14F, 0.8F,
                        0.45F + 0.2F * (float) Math.random(), born - 0.05 * (1 - d / length), 1.8F, 0.3);
            }
            Vec3 at = r.position();
            WFLights.flash(at.x, at.y, at.z, 14, 0xFFA050, 40, 1.5F);
        }
    }

    @Override
    public void ended(ClientRounds.Round r, Vec3 at, RoundEnd reason) {
        Style s = STYLES.get(r.preset().id());
        if (s == null || s.kind != Kind.ENERGY) {
            return;
        }
        Beam b = beam(r, s);
        if (drawn(r) && reason != RoundEnd.ENTITY) {
            return;
        }
        b.to = at;
        if (reason != RoundEnd.BLOCK && reason != RoundEnd.ENTITY) {
            return;
        }
        Vec3 normal = null;
        ClientLevel level = Minecraft.getInstance().level;
        if (reason == RoundEnd.BLOCK && level != null) {
            Vec3 dir = at.subtract(b.from).normalize();
            BlockHitResult hit = level.clip(new ClipContext(at.subtract(dir.scale(0.5)), at.add(dir.scale(0.5)),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
            if (hit.getType() == HitResult.Type.BLOCK) {
                normal = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
                at = hit.getLocation();
            }
        }
        impact(at, normal, b.rgb, 1);
    }

    private static void muzzle(Beam b, float size) {
        SPOTS.add(new Spot(FLASH, b, b.from, null, b.rgb, size * 0.7F, size, 1, now(1), 0.16F, 0));
        WFLights.flash(b.from.x, b.from.y, b.from.z, 12, b.rgb, 18, 2.5F);
    }

    private static void impact(Vec3 at, @Nullable Vec3 normal, int rgb, float size) {
        double born = now(1);
        Vec3 off = normal == null ? at : at.add(normal.scale(0.06));
        spot(FLASH, off, null, rgb, 0.45F * size, 0.9F * size, 1, born, 0.3F, 0);
        spot(DROPS, off, null, rgb, 0.9F * size, 0.9F * size, 1, born, 0.55F, 0);
        if (normal != null) {
            spot(BURN, at.add(normal.scale(0.012)), normal, rgb, 0.2F * size, 0.2F * size, 1, born, 3.5F, 0);
            spot(SMOKE, off, null, rgb, 0.08F, 0.45F * size, 0.35F, born, 1.2F, 0.6);
        }
        WFLights.flash(off.x, off.y, off.z, 10 * size, rgb, 14 * size * size, 5);
    }

    private static void spot(int look, Vec3 at, @Nullable Vec3 normal, int rgb, float r0, float r1, float strength,
                             double born, float life, double rise) {
        SPOTS.add(new Spot(look, null, at, normal, rgb, r0, r1, strength, born, life, rise));
    }

    // ---- plasma grenade

    /** NTM removes the grenade in the tick it goes off. */
    private static void left(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide && event.getEntity() instanceof EntityGrenadeUniversal g
                && g.getRemovalReason() == Entity.RemovalReason.DISCARDED
                && g.getFilling() == ItemGrenadeFilling.EnumGrenadeFilling.PLASMA) {
            plasma(event.getLevel(), g.position().add(0, 0.125, 0));
        }
    }

    private static void plasma(net.minecraft.world.level.Level level, Vec3 at) {
        double born = now(1);
        BlockHitResult ground = level.clip(new ClipContext(at.add(0, 0.2, 0), at.subtract(0, 3, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
        Vec3 centre = at.add(0, 0.7, 0);
        spot(FLASH, centre, null, PLASMA_RGB, 4, 8, 1, born, 0.3F, 0);
        spot(PLASMA, centre, null, PLASMA_RGB, 0.5F, 3.6F, 1, born, 1.5F, 0.25);
        spot(PLASMA, centre, null, 0xB6FF70, 0.3F, 2.1F, 0.8F, born, 1.0F, 0.25);
        spot(DROPS, centre, null, PLASMA_RGB, 5.5F, 5.5F, 1, born, 1.1F, 0);
        spot(DROPS, centre, null, 0x80FF60, 4, 4, 1, born + 0.05, 0.9F, 0);
        for (int i = 0; i < 6; i++) {
            double a = i * Math.PI / 3;
            spot(SMOKE, centre.add(Math.cos(a) * 1.6, 0, Math.sin(a) * 1.6), null, PLASMA_RGB, 0.8F, 2.2F, 0.2F + 0.04F * i,
                    born + 0.45 + 0.05 * i, 2.2F, 0.7);
        }
        if (ground.getType() == HitResult.Type.BLOCK) {
            Vec3 up = new Vec3(0, 1, 0), floor = ground.getLocation();
            spot(RING, floor.add(0, 0.03, 0), up, PLASMA_RGB, 6.5F, 6.5F, 1, born, 0.8F, 0);
            spot(BURN, floor.add(0, 0.015, 0), up, PLASMA_RGB, 2.4F, 2.4F, 1, born, 6, 0);
        }
        WFLights.flash(centre.x, centre.y, centre.z, 32, PLASMA_RGB, 420, 9);
        WFLights.flash(centre.x, centre.y, centre.z, 18, PLASMA_RGB, 60, 28);
        double d = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceTo(centre);
        if (d < 16) {
            tintAt = born;
            tint = (float) (1 - d / 16);
        }
    }

    /** The blast's green wash over the view, strongest beside it. */
    private static void screen(RenderGuiEvent.Pre event) {
        float left = 1 - (float) (now(event.getPartialTick().getGameTimeDeltaPartialTick(false)) - tintAt) / TINT_S;
        if (left <= 0 || left > 1.2F) {
            return;
        }
        int a = Math.round(Math.min(1, left) * tint * 110);
        event.getGuiGraphics().fill(0, 0, event.getGuiGraphics().guiWidth(), event.getGuiGraphics().guiHeight(),
                a << 24 | PLASMA_RGB);
    }

    // ---- drawing

    private static void level(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || shader == null) {
            return;
        }
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        double now = now(pt);
        Vec3 cam = event.getCamera().getPosition();
        for (ClientRounds.Round r : ClientRounds.live()) {
            Style s = STYLES.get(r.preset().id());
            if (s != null) {
                switch (s.kind) {
                    case TRACER -> tracer(r, s.rgb, pt, cam);
                    case ENERGY -> beam(r, s);
                    case ROCKET -> motor(r, pt, cam);
                }
            }
        }
        // a clock that jumped back (replay, new world) leaves "future" effects: drop them too
        BEAMS.removeIf(b -> now - b.born > b.life || b.born - now > 1);
        SPOTS.removeIf(s -> now - s.born > s.life || s.born - now > 2);
        PREDICTED.values().removeIf(b -> Math.abs(now - b.born) > 5);
        // not before NTM drops the entity: it asks for its beam every frame, and would get a new one
        ClientLevel world = Minecraft.getInstance().level;
        NTM_BEAMS.keySet().removeIf(id -> world.getEntity(id) == null);
        for (Beam b : BEAMS) {
            follow(b, pt);
            if (b.to == null) {
                continue;
            }
            Vec3 a = b.from.subtract(cam), z = b.to.subtract(cam);
            ribbon(b.look, a, z, b.half, b.half, 0, (float) a.distanceTo(z), age(now, b.born, b.life),
                    0xFF000000 | b.rgb);
        }
        Quaternionf face = event.getCamera().rotation();
        for (Spot s : SPOTS) {
            if (now >= s.born - 0.05) {
                spot(s, now, cam, face);
            }
        }
        flush((float) now);
    }

    private static float age(double now, double born, float life) {
        return (float) Mth.clamp((now - born) / life, 0, 1);
    }

    /** The glow a round smears along the path it is drawn on: out of the muzzle, then down the line of flight. */
    private static void tracer(ClientRounds.Round r, int rgb, float pt, Vec3 cam) {
        Vec3 head = r.renderPosition(pt), v = r.velocity(), start = r.age() <= 1 ? r.renderPosition(0) : null;
        Vec3 dir = start == null ? v : head.subtract(start);
        double speed = v.length(), flown = dir.length();
        if (r.resting() || speed < 0.5 || flown < 1e-3 || r.age() == 0) {
            return;
        }
        double length = Math.min(MAX_STREAK, speed * 20 * SMEAR);
        if (start != null) {
            length = Math.min(length, flown);
        }
        Vec3 z = head.subtract(cam), a = z.subtract(dir.scale(length / flown));
        ribbon(STREAK, a, z, thin(a), thin(z), 0, 1, 0, 0xFF000000 | rgb);
    }

    private static float thin(Vec3 p) {
        double d = p.length();
        return (float) Math.max(d * MIN_ANGLE, Math.min(0.018, d * MAX_ANGLE));
    }

    private static void motor(ClientRounds.Round r, float pt, Vec3 cam) {
        Vec3 v = r.velocity();
        if (r.resting() || v.lengthSqr() < 1e-6) {
            return;
        }
        boolean micro = gun(r).equals("gun_fliegerfaust");
        Vec3 back = v.normalize().scale(-1), nozzle = r.renderPosition(pt).subtract(cam).add(back.scale(micro ? 0.1 : 0.4));
        ribbon(MOTOR, nozzle, nozzle.add(back.scale(micro ? 0.7 : 1.7)), micro ? 0.07F : 0.17F, micro ? 0.09F : 0.24F, 0, 1,
                0, 0xFFFFD890);
        // from behind the flame is a dot: its glow is what the shooter sees
        float glow = micro ? 0.3F : 0.65F;
        Vector3f x = new Vector3f(), y = new Vector3f();
        Quaternionf face = Minecraft.getInstance().gameRenderer.getMainCamera().rotation();
        face.transform(x.set(glow, 0, 0));
        face.transform(y.set(0, glow, 0));
        quad(FLASH, nozzle, x, y, 0, 0xE0FFA050);
    }

    /** Camera-facing strip {@code a -> z} (camera-relative); {@code u0 .. u1} along it. */
    private static void ribbon(int look, Vec3 a, Vec3 z, double halfA, double halfZ, float u0, float u1, float age,
                               int argb) {
        Vec3 side = z.subtract(a).cross(a);
        if (side.lengthSqr() < 1e-9) {
            return;
        }
        side = side.normalize();
        Vec3 sa = side.scale(Math.max(halfA, a.length() * MIN_ANGLE)), sz = side.scale(Math.max(halfZ, z.length() * MIN_ANGLE));
        float v = 4 * (int) (age * 63);
        put(look, a.add(sa), u0, v - 1, argb);
        put(look, a.subtract(sa), u0, v + 1, argb);
        put(look, z.subtract(sz), u1, v + 1, argb);
        put(look, z.add(sz), u1, v - 1, argb);
    }

    private static void spot(Spot s, double now, Vec3 cam, Quaternionf face) {
        float age = age(now, s.born, s.life), ease = 1 - (1 - age) * (1 - age) * (1 - age);
        float r = s.r0 + (s.r1 - s.r0) * ease;
        Vector3f x = new Vector3f(r, 0, 0), y = new Vector3f(0, r, 0);
        if (s.normal == null) {
            face.transform(x);
            face.transform(y);
        } else {
            Quaternionf turn = new Quaternionf().rotationTo(0, 0, 1, (float) s.normal.x, (float) s.normal.y, (float) s.normal.z);
            turn.transform(x);
            turn.transform(y);
        }
        quad(s.look, (s.on == null ? s.at : s.on.from).subtract(cam).add(0, s.rise * (now - s.born), 0), x, y, age,
                Math.round(s.strength * 255) << 24 | s.rgb);
    }

    private static void quad(int look, Vec3 at, Vector3f x, Vector3f y, float age, int argb) {
        float v = 4 * (int) (age * 63);
        for (int i = 0; i < 4; i++) {
            int sx = i == 1 || i == 2 ? 1 : -1, sy = i > 1 ? 1 : -1;
            put(look, at.add(x.x * sx + y.x * sy, x.y * sx + y.y * sy, x.z * sx + y.z * sy), sx, v + sy, argb);
        }
    }

    private static void put(int look, Vec3 p, float u, float v, int argb) {
        FloatArrayList f = POINTS[look];
        f.add((float) p.x);
        f.add((float) p.y);
        f.add((float) p.z);
        f.add(u);
        f.add(v);
        COLOURS[look].add(argb);
    }

    private static void flush(float seconds) {
        boolean began = false;
        for (int look : ORDER) {
            FloatArrayList f = POINTS[look];
            IntArrayList colours = COLOURS[look];
            if (colours.isEmpty()) {
                continue;
            }
            if (!began) {
                began = true;
                RenderSystem.enableDepthTest();
                RenderSystem.depthMask(false);
                RenderSystem.disableCull();
                RenderSystem.enableBlend();
                RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
                RenderSystem.setShader(() -> shader);
            }
            shader.safeGetUniform("Seconds").set(seconds);
            shader.safeGetUniform("Look").set(look);
            BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (int i = 0; i < colours.size(); i++) {
                int k = i * 5;
                b.addVertex(f.getFloat(k), f.getFloat(k + 1), f.getFloat(k + 2)).setUv(f.getFloat(k + 3), f.getFloat(k + 4))
                        .setColor(colours.getInt(i));
            }
            BufferUploader.drawWithShader(b.buildOrThrow());
            f.clear();
            colours.clear();
        }
        if (began) {
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
        }
    }
}
