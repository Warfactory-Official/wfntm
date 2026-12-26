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
import com.wf.mineassault.fx.client.MuzzleFx;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.client.LocalGun;
import com.wf.mineassault.gun.client.ViewPort;
import com.wf.wflib.audio.api.AudioCategory;
import com.wf.wflib.audio.api.SoundSpec;
import com.wf.wflib.audio.api.client.Emitter;
import com.wf.wflib.cam.api.client.FeedPass;
import com.wf.wflib.mist.api.spray.SprayJet;
import com.wf.wflib.mist.api.spray.client.SprayVisuals;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.gun.NtmExtinguisher.Mode;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * The extinguisher's jet as it is seen and heard. Water is a cone of air
 * with drops in it, in the game's own puff particle sprites. Foam is thickness summed into
 * a buffer and drawn as one surface (spray_splat.fsh, spray_surface.fsh). Mist, dust and sand are drawn over it one by
 * one (spray_puff.fsh). The server's parcels say who sprays, what, and how wide.
 */
public final class NtmExtinguisherFx implements SprayVisuals {
    /** Bits there may be at once, all jets together. */
    private static final int MOST = 12000;
    /** Seconds without a parcel before a jet is over; seconds between two looks for a wall along a bit's way. */
    private static final float LETS_GO = 0.17F, LOOK = 0.1F;
    /** Half the angle of the water's cone, as wide as the server's. */
    private static final double CONE = Math.toRadians(14);
    /** Blocks a jet is heard over. */
    private static final float HEARD = 40;
    /** Beyond this many blocks a jet is drawn with ever fewer, wider bits. */
    private static final double FULL = 14;
    private static final int WET = 0xE4EEF6, SAND = 0xD9C08A, BORON = 0xB99B66;
    private static final RandomSource RANDOM = RandomSource.create();
    private static final Map<Integer, Nozzle> NOZZLES = new HashMap<>();
    private static final List<Bit> BITS = new ArrayList<>();
    @Nullable
    private static ShaderInstance splat, surface, puff;
    /** The depth behind the jets and the foam's thickness: the screen's, then a scope's or camera feed's. */
    private static final TextureTarget[] SCENE = new TextureTarget[2], THICKNESS = new TextureTarget[2];
    @Nullable
    private static ClientLevel level;

    private final Mode mode;

    private NtmExtinguisherFx(Mode mode) {
        this.mode = mode;
    }

    public static void init() {
        for (Mode m : Mode.values()) {
            SprayVisuals.register(m.jet(), new NtmExtinguisherFx(m));
        }
        NeoForge.EVENT_BUS.addListener(NtmExtinguisherFx::render);
        NeoForge.EVENT_BUS.addListener(NtmExtinguisherFx::tick);
        NtmExtinguisherKick.init();
    }

    /** Whether {@code e}'s jet runs. */
    static boolean sprays(Entity e, float now) {
        Nozzle n = NOZZLES.get(e.getId());
        return n != null && n.on(now);
    }

    static void shaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(), id("spray_splat"), DefaultVertexFormat.PARTICLE), s -> splat = s);
        event.registerShader(new ShaderInstance(event.getResourceProvider(), id("spray_surface"), DefaultVertexFormat.POSITION), s -> surface = s);
        event.registerShader(new ShaderInstance(event.getResourceProvider(), id("spray_puff"), DefaultVertexFormat.PARTICLE), s -> puff = s);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path);
    }

    /** One player's jet: where it left the nozzle last frame, and which ways the server threw the last parcels. */
    private static final class Nozzle {
        final Entity owner;
        final Mode mode;
        final SprayJet jet;
        float heard, drawn = -1;
        Vec3 at, dir = Vec3.ZERO;
        double[] parcels;
        final float[] owed = new float[3];
        List<Entity> bodies = List.of();
        /** Middle of where the thick of it lands lately. */
        @Nullable
        Vec3 lands;
        /** Bits of the thick thrown a tick, and landed since the last. */
        float flow = 1;
        int fell;
        @Nullable
        Voice loop, landing;

        Nozzle(Entity owner, Mode mode, SprayJet jet, Vec3 at) {
            this.owner = owner;
            this.mode = mode;
            this.jet = jet;
            this.at = at;
        }

        boolean on(float now) {
            return !owner.isRemoved() && now - heard < LETS_GO;
        }

        Voice play(String what, boolean loops) {
            Voice v = new Voice(this, what, loops);
            Minecraft.getInstance().getSoundManager().play(v);
            return v;
        }
    }

    private enum Kind {
        /** A puff of wet air, a drop of water; a clot of foam in the air, one that sits; a puff; a pinch of sand. */
        AIR, DROP, CLOT, LUMP, PUFF, GRAIN
    }

    /** Flies its way worked out beforehand: gravity and drag from {@code from}, until it meets a face or its time is up. */
    private static final class Bit {
        Kind kind;
        @Nullable
        Nozzle nozzle;
        Vec3 from, speed;
        /** Of the face it lies on or will meet. */
        @Nullable
        Vec3 face;
        float born, life, drag, gravity, size, grown, much;
        int rgb, seed, light;
        /** Meets a face; is of the thick of the jet, not thrown wide. */
        boolean lands, thick;

        Vec3 at(float age) {
            double gone = Math.exp(-drag * age), run = (1 - gone) / drag, sink = gravity / drag;
            return new Vec3(from.x + speed.x * run, from.y + (speed.y + sink) * run - sink * age, from.z + speed.z * run);
        }

        Vec3 speed(float age) {
            double gone = Math.exp(-drag * age), sink = gravity / drag;
            return new Vec3(speed.x * gone, (speed.y + sink) * gone - sink, speed.z * gone);
        }
    }

    @Override
    public void launched(ClientLevel now, int owner, Fluid fluid, SprayJet jet, double[] parcels) {
        sync(now);
        Entity e = now.getEntity(owner);
        if (e == null || parcels.length == 0) {
            return;
        }
        Nozzle n = NOZZLES.get(owner);
        if (n == null || n.mode != mode) {
            n = new Nozzle(e, mode, jet, new Vec3(parcels[0], parcels[1], parcels[2]));
            NOZZLES.put(owner, n);
            n.play("start", false);
        }
        n.parcels = parcels;
        n.heard = GunFx.now(0);
    }

    private static void sync(@Nullable ClientLevel now) {
        if (now != level) {
            NOZZLES.clear();
            BITS.clear();
            level = now;
        }
    }

    private static void tick(ClientTickEvent.Post event) {
        sync(Minecraft.getInstance().level);
        float now = GunFx.now(0);
        NOZZLES.values().removeIf(n -> {
            if (!n.on(now)) {
                n.play("stop", false);
                return true;
            }
            if (n.loop == null || n.loop.isStopped()) {
                n.loop = n.play("loop", true);
            }
            return false;
        });
    }

    // ---- what flies

    private static float some(float from, float to) {
        return from + (to - from) * RANDOM.nextFloat();
    }

    private static Vec3 strewn(Vec3 v, double by) {
        return v.add(RANDOM.nextGaussian() * by, RANDOM.nextGaussian() * by, RANDOM.nextGaussian() * by);
    }

    @Nullable
    private static Bit bit(Kind kind, @Nullable Nozzle n, Vec3 from, Vec3 speed, float born, float life, float size, float grown) {
        if (BITS.size() >= MOST) {
            return null;
        }
        Bit b = new Bit();
        b.kind = kind;
        b.nozzle = n;
        b.from = from;
        b.speed = speed;
        b.born = born;
        b.life = life;
        b.drag = 0.8F;
        b.gravity = 16;
        b.size = size;
        b.grown = grown;
        b.much = 1;
        b.seed = RANDOM.nextInt(1000) * 2;
        b.light = LevelRenderer.getLightColor(level, BlockPos.containing(from));
        BITS.add(b);
        return b;
    }

    /** Ends the bit's life where its way meets a block or a body. */
    private static void aim(@Nullable Bit b, List<Entity> bodies) {
        if (b == null) {
            return;
        }
        Vec3 a = b.from;
        for (float t = 0; t < b.life; t += LOOK) {
            float next = Math.min(b.life, t + LOOK);
            Vec3 z = b.at(next);
            BlockHitResult hit = level.clip(new ClipContext(a, z, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, CollisionContext.empty()));
            Vec3 at = hit.getType() == HitResult.Type.MISS ? null : hit.getLocation();
            Vec3 face = at == null ? null : Vec3.atLowerCornerOf(hit.getDirection().getNormal());
            for (Entity e : bodies) {
                Optional<Vec3> on = e.getBoundingBox().clip(a, z);
                if (on.isPresent() && (at == null || on.get().distanceToSqr(a) < at.distanceToSqr(a))) {
                    at = on.get();
                    face = at.subtract(e.getBoundingBox().getCenter()).multiply(1, 0.2, 1).normalize();
                }
            }
            if (at != null) {
                double leg = z.distanceTo(a);
                b.life = t + (next - t) * (float) (leg < 1.0e-6 ? 0 : at.distanceTo(a) / leg);
                b.face = face;
                b.lands = true;
                return;
            }
            a = z;
        }
    }

    /** What left the nozzle since the last frame, each bit at its own moment, so the jet has no steps in it. */
    private static void spray(Nozzle n, Minecraft mc, Vec3 cam, float pt, float now) {
        Vec3 dir = aimed(mc, n.owner, pt);
        Vec3 at = n.owner instanceof LivingEntity e && e.getMainHandItem().getItem() instanceof GunItem g ? MuzzleFx.drawnMuzzle(e, g.def(), pt, 0) : null;
        if (at == null) {
            at = new Vec3(n.parcels[0], n.parcels[1], n.parcels[2]);
        } else if (n.owner == mc.player && mc.options.getCameraType().isFirstPerson()) {
            at = NtmExtinguisherKick.moved(at, mc.gameRenderer.getMainCamera());
        }
        float dt = n.drawn < 0 ? 0 : Math.min(now - n.drawn, 0.1F);
        Vec3 wasAt = n.drawn < 0 ? at : n.at, wasDir = n.drawn < 0 ? dir : n.dir;
        n.at = at;
        n.dir = dir;
        n.drawn = now;
        if (dt <= 0) {
            return;
        }
        double far = Math.max(FULL, at.distanceTo(cam)) / FULL;
        if (far > 8) {
            return;
        }
        float wider = (float) Math.sqrt(far), fewer = 1 / (wider * wider);
        double speed = n.jet.speed() * 20;
        n.bodies = level.getEntities(n.owner, new AABB(at, at.add(dir.scale(16))).inflate(3), e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator());
        for (int stream = 0; stream < 3; stream++) {
            float rate = switch (n.mode) {
                case WATER -> new float[]{170, 460, 70}[stream];
                case FOAM -> new float[]{520, 160, 14}[stream];
                case SAND -> new float[]{620, 700, 26}[stream];
            } * fewer;
            if (stream == 1) {
                n.flow = rate / 20;
            }
            n.owed[stream] += rate * dt;
            while (n.owed[stream] >= 1) {
                n.owed[stream]--;
                float part = RANDOM.nextFloat(), born = now - (1 - part) * dt;
                Vec3 from = wasAt.lerp(at, part), way = wasDir.lerp(dir, part).normalize();
                throwOne(n, stream, from, way, born, speed, wider);
            }
        }
    }

    private static void throwOne(Nozzle n, int stream, Vec3 from, Vec3 way, float born, double speed, float wider) {
        int k = RANDOM.nextInt(n.parcels.length / 6) * 6;
        Vec3 parcel = new Vec3(n.parcels[k + 3], n.parcels[k + 4], n.parcels[k + 5]).normalize();
        Bit b;
        switch (n.mode) {
            case WATER -> {
                // evenly over the cone; the last stream is the harder blast down its middle
                double wide = Math.tan(CONE) * Math.sqrt(RANDOM.nextFloat()) * (stream == 2 ? 0.35 : 1), turn = RANDOM.nextFloat() * Mth.TWO_PI;
                Vec3 side = way.cross(Math.abs(way.y) > 0.99 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
                Vec3 to = way.add(side.scale(wide * Math.cos(turn))).add(way.cross(side).scale(wide * Math.sin(turn))).normalize();
                if (stream == 1) {
                    b = bit(Kind.DROP, n, from, to.scale(speed * some(0.6F, 1)), born, some(0.5F, 0.9F), some(0.07F, 0.15F) * wider, 0);
                    if (b != null) {
                        b.drag = 1.2F;
                        b.gravity = 4;
                    }
                    wet(b, some(0.1F, 0.6F));
                } else {
                    b = air(n, from, to.scale(speed * some(0.7F, 1)), born, some(0.4F, 0.85F), 0.04F * wider, some(0.22F, 0.55F) * (stream == 2 ? 0.6F : 1) * wider);
                }
            }
            case FOAM -> {
                if (stream < 2) {
                    // most of it holds together; what strays is torn off small
                    float stray = stream == 0 ? (float) Math.pow(RANDOM.nextFloat(), 3) : 0, clot = 1 - 0.75F * stray;
                    Vec3 to = strewn(way.lerp(parcel, stray), 0.022);
                    b = bit(Kind.CLOT, n, from, to.normalize().scale(speed * some(0.6F, 1)), born, 1.1F, some(0.022F, 0.04F) * wider, some(0.07F, 0.19F) * clot * wider);
                    if (b != null) {
                        b.drag = some(0.9F, 1.5F);
                        b.gravity = 12;
                    }
                } else {
                    mist(from.add(way.scale(some(0.3F, 2))), way.scale(some(3, 6)), born, 0.1F * wider, some(0.5F, 0.9F) * wider, 0.08F);
                    return;
                }
            }
            default -> {
                if (stream < 2) {
                    float stray = stream == 0 ? RANDOM.nextFloat() : 0;
                    b = grain(n, from, strewn(way.lerp(parcel, stray), 0.028).normalize().scale(speed * some(0.65F, 1.1F)), born, 0.9F,
                            some(0.10F, 0.22F) * (1 + 2.5F * stray), wider);
                    if (b != null) {
                        b.much = 0.95F - 0.88F * stray;
                    }
                } else {
                    dust(from.add(way.scale(some(0.2F, 1))), strewn(way.lerp(parcel, 0.4), 0.05).scale(speed * some(0.4F, 0.7F)), born, 0.08F * wider, some(0.4F, 0.8F) * wider, 0.15F);
                    return;
                }
            }
        }
        if (b != null) {
            b.thick = stream == 1;
        }
        aim(b, n.bodies);
    }

    /** Colours {@code b} as the water there, {@code pale} of the way to white. */
    private static void wet(@Nullable Bit b, float pale) {
        if (b != null) {
            b.rgb = FastColor.ARGB32.lerp(pale, BiomeColors.getAverageWaterColor(level, BlockPos.containing(b.from)), 0xFFFFFF);
        }
    }

    /** Rushes out, is soon held up by the air round it, swells and thins. */
    @Nullable
    private static Bit air(@Nullable Nozzle n, Vec3 from, Vec3 speed, float born, float life, float size, float grown) {
        Bit b = bit(Kind.AIR, n, from, speed, born, life, size, grown);
        if (b != null) {
            b.drag = 1.7F;
            b.gravity = 0.4F;
            b.much = some(0.2F, 0.42F);
        }
        wet(b, some(0.45F, 0.9F));
        return b;
    }

    private static void mist(Vec3 at, Vec3 speed, float born, float size, float grown, float much) {
        cloud(at, speed, born, size, grown, much, WET, some(0.6F, 1.1F));
    }

    private static void dust(Vec3 at, Vec3 speed, float born, float size, float grown, float much) {
        cloud(at, speed, born, size, grown, much, RANDOM.nextBoolean() ? SAND : BORON, some(0.6F, 1.4F));
    }

    private static void cloud(Vec3 at, Vec3 speed, float born, float size, float grown, float much, int rgb, float life) {
        Bit b = bit(Kind.PUFF, null, at, speed, born, life, size, grown);
        if (b != null) {
            b.drag = 3.2F;
            b.gravity = 1.6F;
            b.much = much;
            b.rgb = rgb;
        }
    }

    @Nullable
    private static Bit grain(@Nullable Nozzle n, Vec3 from, Vec3 speed, float born, float life, float grown, float wider) {
        Bit b = bit(Kind.GRAIN, n, from, speed, born, life, some(0.03F, 0.05F) * wider, grown * wider);
        if (b != null) {
            b.seed = 2 * RANDOM.nextInt(100) + 1 + 200 * Math.round(grown / 0.06F);
            float tone = some(0.8F, 1.1F);
            int rgb = RANDOM.nextInt(4) == 0 ? BORON : SAND;
            b.rgb = Math.min(255, (int) ((rgb >> 16) * tone)) << 16 | Math.min(255, (int) ((rgb >> 8 & 255) * tone)) << 8 | Math.min(255, (int) ((rgb & 255) * tone));
        }
        return b;
    }

    /** What a bit leaves where it lands: drops and a film of water, a lump of foam, bouncing grains and dust. */
    private static void land(Bit b) {
        Nozzle n = b.nozzle;
        if (n == null) {
            return;
        }
        Vec3 at = b.at(b.life).add(b.face.scale(0.012)), speed = b.speed(b.life);
        float when = b.born + b.life, wider = Math.max(1, b.size / (b.kind == Kind.AIR ? 0.05F : b.kind == Kind.DROP ? 0.15F : b.kind == Kind.CLOT ? 0.04F : 0.05F));
        if (b.thick) {
            n.fell++;
            boolean fresh = n.landing == null || n.landing.isStopped();
            n.lands = fresh ? at : n.lands.lerp(at, 0.05);
            if (fresh) {
                n.landing = n.play("land", true);
            }
        }
        Vec3 off = speed.subtract(b.face.scale(2 * speed.dot(b.face)));
        boolean floor = b.face.y > 0.5;
        switch (n.mode) {
            case WATER -> {
                if (b.kind == Kind.DROP) {
                    Bit d = bit(Kind.DROP, null, at, strewn(off.scale(some(0.05F, 0.2F)).add(b.face.scale(some(1, 2.6F))), 0.8), when, some(0.2F, 0.45F), some(0.06F, 0.12F) * wider, 0);
                    if (d != null) {
                        d.gravity = 14;
                    }
                    wet(d, some(0.2F, 0.6F));
                } else if (RANDOM.nextInt(3) == 0) {
                    // the blast spreads out along what it hits
                    air(null, at.add(b.face.scale(0.1)), strewn(speed.subtract(b.face.scale(speed.dot(b.face))).scale(0.4).add(b.face.scale(0.6)), 0.8), when, some(0.3F, 0.6F), 0.15F * wider, some(0.25F, 0.5F) * wider);
                }
            }
            case FOAM -> {
                Bit lump = bit(Kind.LUMP, null, at, Vec3.ZERO, when, some(0.9F, 2.2F), some(0.05F, 0.10F) * wider, some(0.02F, 0.06F) * wider);
                if (lump != null) {
                    lump.gravity = floor ? 0 : 0.12F;
                    lump.face = b.face;
                }
                if (RANDOM.nextInt(5) == 0) {
                    Bit fleck = bit(Kind.CLOT, null, at, strewn(off.scale(0.12).add(b.face.scale(some(0.8F, 2))), 0.7), when, some(0.25F, 0.5F), 0.018F * wider, 0.03F * wider);
                    if (fleck != null) {
                        fleck.gravity = 11;
                    }
                }
            }
            default -> {
                if (RANDOM.nextInt(4) > 0) {
                    Bit g = grain(null, at, strewn(off.scale(some(0.08F, 0.22F)).add(b.face.scale(some(0.2F, 1.2F))), 0.6), when, some(0.15F, 0.45F), some(0.12F, 0.3F), wider);
                    if (g != null) {
                        g.much = 0.3F;
                        g.gravity = 14;
                    }
                }
                if (RANDOM.nextInt(18) == 0) {
                    dust(at.add(b.face.scale(0.1)), strewn(off.scale(0.12).add(b.face.scale(0.7)), 0.4), when, 0.15F * wider, some(0.6F, 1.2F) * wider, 0.3F);
                }
            }
        }
    }

    /** Which way {@code e}'s gun points. */
    private static Vec3 aimed(Minecraft mc, Entity e, float pt) {
        float[] off = new float[2];
        if (e == mc.player) {
            LocalGun.offset(mc, pt, off);
            ViewPort.get().turnLag(off);
        }
        return Vec3.directionFromRotation(e.getViewXRot(pt) + off[1], e.getViewYRot(pt) + off[0]);
    }

    // ---- drawing

    private static void render(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || mc.level == null || mc.level != level
                || splat == null || surface == null || puff == null) {
            return;
        }
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(true), now = GunFx.now(pt);
        Vec3 cam = event.getCamera().getPosition();
        if (!FeedPass.active()) {
            NOZZLES.values().forEach(n -> {
                if (n.on(now)) {
                    spray(n, mc, cam, pt, now);
                }
            });
            for (int i = 0; i < BITS.size(); ) {
                Bit b = BITS.get(i);
                if (now - b.born < b.life) {
                    i++;
                    continue;
                }
                BITS.set(i, BITS.getLast());
                BITS.removeLast();
                if (b.lands) {
                    land(b);
                }
            }
        }
        if (BITS.isEmpty()) {
            return;
        }
        mc.gameRenderer.lightTexture().turnOnLightLayer();
        water(cam, event.getCamera().rotation(), now);
        int pass = FeedPass.active() ? 1 : 0;
        RenderTarget main = mc.getMainRenderTarget();
        TextureTarget scene = SCENE[pass] = NtmScanner.sized(SCENE[pass], main);
        NtmScanner.copy(main, scene, GL11.GL_DEPTH_BUFFER_BIT);
        RenderSystem.disableDepthTest();  // the shaders look the depth up themselves
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        float pixel = 2 / (event.getProjectionMatrix().m11() * main.height);  // metres a pixel covers, a metre away
        MeshData bodies = mesh(cam, now, pixel, true);
        if (bodies != null) {
            surface(main, scene, bodies, event.getCamera().rotation(), pt, pass);
        }
        MeshData loose = mesh(cam, now, pixel, false);
        if (loose != null) {
            puff.setSampler("SceneDepth", scene.getDepthTextureId());
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(() -> puff);
            BufferUploader.drawWithShader(loose);
        }
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        mc.gameRenderer.lightTexture().turnOffLightLayer();
    }

    private static void surface(RenderTarget main, TextureTarget scene, MeshData bodies, Quaternionf turn, float pt, int pass) {
        TextureTarget sum = THICKNESS[pass];
        if (sum == null || sum.width != main.width || sum.height != main.height) {
            if (sum != null) {
                sum.destroyBuffers();
            }
            sum = THICKNESS[pass] = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
            sum.setClearColor(0, 0, 0, 0);
            GlStateManager._bindTexture(sum.getColorTextureId());
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, main.width, main.height, 0, GL11.GL_RGBA, GL11.GL_FLOAT, (ByteBuffer) null);
        }
        sum.clear(Minecraft.ON_OSX);
        sum.bindWrite(false);
        splat.setSampler("SceneDepth", scene.getDepthTextureId());
        RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE);
        RenderSystem.setShader(() -> splat);
        BufferUploader.drawWithShader(bodies);
        main.bindWrite(false);

        Quaternionf view = turn.conjugate(new Quaternionf());
        float angle = level.getSunAngle(pt);
        float up = Mth.cos(angle) < 0 ? -1 : 1;  // the moon is opposite
        Vector3f light = new Vector3f(-Mth.sin(angle) * up, Mth.cos(angle) * up, 0.25F).normalize().rotate(view), top = new Vector3f(0, 1, 0).rotate(view);
        surface.setSampler("Thickness", sum.getColorTextureId());
        surface.safeGetUniform("Light").set(light.x, light.y, light.z);
        surface.safeGetUniform("Up").set(top.x, top.y, top.z);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        b.addVertex(-1, -1, 0);
        b.addVertex(1, -1, 0);
        b.addVertex(1, 1, 0);
        b.addVertex(-1, 1, 0);
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(() -> surface);
        BufferUploader.drawWithShader(b.buildOrThrow());
    }

    private static void water(Vec3 cam, Quaternionf turn, float now) {
        TextureAtlas atlas = (TextureAtlas) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES);
        TextureAtlasSprite[] puffs = new TextureAtlasSprite[8];
        for (int i = 0; i < 8; i++) {
            puffs[i] = atlas.getSprite(ResourceLocation.withDefaultNamespace("generic_" + i));
        }
        Vector3f right = new Vector3f(1, 0, 0).rotate(turn), up = new Vector3f(0, 1, 0).rotate(turn);
        BufferBuilder out = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        for (Kind kind : new Kind[]{Kind.AIR, Kind.DROP}) {
            for (Bit b : BITS) {
                float age = now - b.born;
                if (b.kind != kind || age < 0) {
                    continue;
                }
                float p = age / b.life;
                Vec3 at = b.at(age).subtract(cam);
                float size = b.size + b.grown * (1 - (1 - p) * (1 - p)), much = 0.9F;
                TextureAtlasSprite sprite = puffs[b.seed / 2 % 3];
                if (kind == Kind.AIR) {
                    much = b.much * Math.min(1, 2 - 2 * p) * Math.clamp((float) at.length() - 0.4F, 0, 1);  // never a sheet across the eye
                    sprite = puffs[7 - (int) (p * p * 5)];
                }
                sprite(out, at, right, up, size, sprite, FastColor.ARGB32.color((int) (much * 255), b.rgb), b.light);
            }
        }
        MeshData mesh = out.build();
        if (mesh == null) {
            return;
        }
        RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_PARTICLES);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getParticleShader);
        BufferUploader.drawWithShader(mesh);
    }

    private static void sprite(BufferBuilder out, Vec3 at, Vector3f right, Vector3f up, float size, TextureAtlasSprite sprite, int argb, int light) {
        for (int i = 0; i < 4; i++) {
            float u = i == 0 || i == 3 ? -size : size, v = i < 2 ? -size : size;
            out.addVertex((float) at.x + right.x * u + up.x * v, (float) at.y + right.y * u + up.y * v, (float) at.z + right.z * u + up.z * v)
                    .setUv(u < 0 ? sprite.getU0() : sprite.getU1(), v < 0 ? sprite.getV1() : sprite.getV0()).setColor(argb).setLight(light);
        }
    }

    /** {@code joined}: what runs together into one surface; else what is drawn bit by bit, clouds before grains. */
    @Nullable
    private static MeshData mesh(Vec3 cam, float now, float pixel, boolean joined) {
        BufferBuilder out = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        if (joined) {
            BITS.forEach(b -> {
                if (b.kind == Kind.CLOT || b.kind == Kind.LUMP) {
                    put(out, b, cam, now, pixel);
                }
            });
        } else {
            for (Kind kind : new Kind[]{Kind.PUFF, Kind.GRAIN}) {
                BITS.forEach(b -> {
                    if (b.kind == kind) {
                        put(out, b, cam, now, pixel);
                    }
                });
            }
        }
        return out.build();
    }

    private static void put(BufferBuilder out, Bit b, Vec3 cam, float now, float pixel) {
        float age = now - b.born;
        if (age < 0) {
            return;
        }
        float p = age / b.life, much = b.much, left = 1 - p;
        Vec3 at = b.at(age).subtract(cam);
        double away = at.length();
        if (away < 0.05) {
            return;
        }
        Vec3 to = at.scale(1 / away), along, side;
        float size;
        double reach = 0;
        switch (b.kind) {
            case CLOT -> {
                size = b.size + (b.grown - b.size) * Math.min(1, age * 3);
                reach = 0.0022;
                much *= b.nozzle == null ? Math.min(1, left * 4) : 1;
            }
            case LUMP -> {
                // swells as it settles, then its bubbles drain away
                size = (b.size + b.grown * Math.min(1, age * 3)) * (0.35F + 0.65F * Math.min(1, left * 2.2F));
                much *= Math.min(1, left * 3);
            }
            case PUFF -> {
                size = b.size + (b.grown - b.size) * (1 - (1 - p) * (1 - p));
                much *= Math.min(1, age * 14) * left * Math.min(1, (float) away / 1.5F);  // never a sheet across the eye
            }
            default -> {
                size = b.size + (b.grown - b.size) * Math.min(1, age * 2);
                reach = 0.003;
                much *= Math.min(1, left * 5);
            }
        }
        float least = 0.8F * pixel * (float) away;  // thinner than this it would flicker; it fades instead
        if (size < least) {
            much *= Mth.sqrt(size / least);
            size = least;
        }
        Vec3 speed = reach == 0 ? Vec3.ZERO : b.speed(age), across = speed.subtract(to.scale(speed.dot(to)));
        double fast = across.length();
        along = fast < 1.0e-3 ? to.cross(Math.abs(to.y) > 0.99 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize() : across.scale(1 / fast);
        side = to.cross(along).scale(size);
        along = along.scale(size + fast * reach);
        if (b.kind == Kind.CLOT || b.kind == Kind.LUMP) {
            much *= 0.66F;  // room above one for the thick start of the jet
        }
        int a = (int) (Math.clamp(much, 0, 1) * 255);
        if (a == 0) {
            return;
        }
        for (int i = 0; i < 4; i++) {
            int u = i == 0 || i == 3 ? -1 : 1, v = i < 2 ? -1 : 1;
            out.addVertex((float) (at.x + along.x * u + side.x * v), (float) (at.y + along.y * u + side.y * v), (float) (at.z + along.z * u + side.z * v))
                    .setUv(b.seed * 4 + u, v).setColor(b.rgb >> 16 & 255, b.rgb >> 8 & 255, b.rgb & 255, a).setLight(b.light);
        }
    }

    // ---- sound

    private static String event(Mode mode, String what) {
        return "extinguisher." + mode.name().toLowerCase(Locale.ROOT) + "." + what;
    }

    /** Comes from the nozzle, or from where the jet lands. A loop is as loud as there is jet, or as much of it comes down. */
    private static final class Voice extends Emitter {
        private static final float SLEW = 0.35F;
        private final Nozzle nozzle;
        private final boolean atLanding;
        private float level;

        Voice(Nozzle nozzle, String what, boolean loops) {
            super(new SoundSpec(id(event(nozzle.mode, what)), 1, 0.97F, 0.06F, HEARD, 0), AudioCategory.WEAPONS, RandomSource.create(), loops);
            this.nozzle = nozzle;
            this.atLanding = what.equals("land");
            level = atLanding ? 0.05F : loops ? SLEW : 1;
            setLevel(level);
            refresh();
        }

        @Override
        protected Vec3 locate() {
            return atLanding ? nozzle.lands : nozzle.at;
        }

        @Override
        public void tick() {
            if (looping) {
                float full = NOZZLES.get(nozzle.owner.getId()) == nozzle ? 1 : 0;
                if (atLanding) {
                    full = Math.min(1, nozzle.fell / (0.6F * nozzle.flow));
                    nozzle.fell = 0;
                }
                level += Math.clamp(full - level, -SLEW, SLEW);
                if (level <= 0) {
                    end();
                    return;
                }
                setLevel(level);
            }
            super.tick();
        }
    }
}
