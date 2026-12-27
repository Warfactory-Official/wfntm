package com.wf.wfntm.balefire.client;

import com.hbm.client.NukeScreenEffects;
import com.hbm.client.render.TorexCloudletRenderData;
import com.hbm.entity.effect.EntityNukeTorex.Cloudlet;
import com.hbm.entity.effect.EntityNukeTorex.TorexType;
import com.hbm.entity.effect.EntityNukeTorex;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.wf.wflib.fx.api.WFLights;
import com.wf.wflib.platform.gfx.QuadShader;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.balefire.NtmBalefire;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Balefire detonations ({@link NtmBalefire.Fx}): a churning plasma ball and the shock front as shader-drawn spheres
 * ({@code wfntm:balefire}), a second flash after NTM's white one, and a shake and layered sound that come with the front.
 * The mushroom cloud is NTM's own simulation, drawn here as soft smoke ({@code wfntm:balefire_smoke}) sorted around the ball.
 */
public final class NtmBalefireClient {
    private static final QuadShader SHADER = QuadShader.plain(id("balefire"));
    private static final QuadShader.Pass GLOW = SHADER.premultiplied("glow", false);
    private static final float BALL = 0, FRONT = 1;
    private static final QuadShader SMOKE_SHADER = QuadShader.plain(id("balefire_smoke"));
    private static final QuadShader.Pass SMOKE = SMOKE_SHADER.premultiplied("smoke", false);
    /** Ground puffs a cloud may add per tick; NTM's own count climbs to 745. */
    private static final int DUST = 70;
    /** NTM's size for a ground puff; the ones kept are made larger, which also marks them. */
    private static final float DUST_SIZE = 7, KEPT_SIZE = 11;
    /** Seconds: the ball's life, a crater burst's, the second flash, the shake. */
    private static final float LIFE = 9, BURST_LIFE = 2.6F, FLASH = 2.2F, SHAKE = 1.1F;
    private static final float PULL_S = NtmBalefire.PULL_TICKS / 20F, SPEED_S = (float) NtmBalefire.FRONT_SPEED * 20;
    /** NTM's own white flash is cut here (it would hide all this for five seconds) and ours takes over. */
    private static final float WHITE_S = 0.5F;
    private static final int RGB = 0x50FF40;

    private static final class Blast {
        final NtmBalefire.Fx fx;
        final long born;
        final float seed;
        Blast(NtmBalefire.Fx fx, long born) {
            this.fx = fx;
            this.born = born;
            seed = (born * 31 % 97) / 97F;
        }

        float age(float pt) {
            return (Minecraft.getInstance().level.getGameTime() - born + pt) / 20F;
        }

        /** Seconds until the front is at {@code d} blocks. */
        float arrival(double d) {
            return PULL_S + (float) d / SPEED_S;
        }

        /** The ball's life so far, 0..1; negative during the pull. */
        float t(float pt) {
            return fx.main() ? (age(pt) - PULL_S) / (LIFE - PULL_S) : age(pt) / BURST_LIFE;
        }

        float life() {
            // the front may still be under way to a distant player when the ball is gone
            return fx.main() ? Math.max(LIFE, arrival(fx.radius() * 4) + SHAKE) : BURST_LIFE;
        }
    }

    private static final List<Blast> BLASTS = new ArrayList<>();
    /** Balefire clouds taken over from NTM's renderer. */
    private static final Set<EntityNukeTorex> CLOUDS = new HashSet<>();
    private static DynamicTexture noise;

    private NtmBalefireClient() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path);
    }

    public static void init(IEventBus modBus) {
        SHADER.register(modBus);
        SMOKE_SHADER.register(modBus);
        NeoForge.EVENT_BUS.addListener(NtmBalefireClient::tick);
        NeoForge.EVENT_BUS.addListener(NtmBalefireClient::render);
        NeoForge.EVENT_BUS.addListener(NtmBalefireClient::screen);
        NeoForge.EVENT_BUS.addListener(NtmBalefireClient::shake);
    }

    public static void add(NtmBalefire.Fx fx) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        BLASTS.add(new Blast(fx, level.getGameTime()));
        Vec3 at = fx.at();
        float r = fx.radius();
        float d = distance(BLASTS.getLast());
        if (fx.main()) {
            sounds(at, r, d);
            WFLights.flash(at.x, at.y + r * 0.4, at.z, r * 3, RGB, r * r * 2.5F, 30);
            WFLights.flash(at.x, at.y + r * 0.3, at.z, r * 1.6F, RGB, r * r * 0.5F, 110);
        } else {
            // fades to nothing at 25 radii
            sound("burst", at, 0.55F * Mth.clamp(1.1F - d / (r * 25), 0, 1), 0.75F + 0.35F * mc().level.random.nextFloat(), d / SPEED_S);
            WFLights.flash(at.x, at.y + 2, at.z, r * 2.5F, RGB, r * r, 14);
        }
    }

    /**
     * What a player {@code d} blocks away hears, all of it when the front arrives. Near: a crack, the blast itself and a
     * hiss like tearing metal. Far: only the low end. Then the fireball's roar, and NTM's long nuclear rumble under it all.
     */
    private static void sounds(Vec3 at, float r, float d) {
        float arrives = PULL_S + d / SPEED_S, close = Mth.clamp(1.2F - d / (r * 4), 0, 1);
        sound("crack", at, 0.55F * close, 0.7F, arrives);
        sound("far", at, 0.6F * (1 - close), 0.7F, arrives);
        sound("body", at, 0.25F + 0.45F * close, 0.7F, arrives);
        sound("snap", at, 0.6F * close, 0.8F, arrives);
        sound("tear", at, close, 0.6F, arrives + 0.1F);
        sound("tear", at, close, 0.85F, arrives + 0.2F);
        sound("roar", at, 0.45F * close, 0.75F, arrives + 0.6F);
        sound("rumble", at, 0.45F, 0.9F, arrives + 0.4F);
    }

    /**
     * Volume is worked out by the caller: the engine's own falloff would end at a few chunks. Played from the blast's
     * direction but near the listener, as Sound Physics takes a source on the ground far away for a buried one.
     */
    private static void sound(String name, Vec3 at, float volume, float pitch, float delay) {
        if (volume > 0.01F) {
            Vec3 ear = mc().gameRenderer.getMainCamera().getPosition(), way = at.add(0, 10 + ear.distanceTo(at) * 0.15, 0).subtract(ear);
            // a little of the distance is kept, so a far blast is duller
            Vec3 from = ear.add(way.scale(Math.min(1, 12 / Math.max(way.length(), 1) + 0.15)));
            mc().getSoundManager().playDelayed(new SimpleSoundInstance(id("balefire." + name), SoundSource.BLOCKS, volume, pitch,
                    SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, from.x, from.y, from.z, false),
                    Math.round(delay * 20));
        }
    }

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    /** From the mixin on NTM's renderer: true when this cloud is drawn here instead. */
    public static boolean takeOver(EntityNukeTorex cloud) {
        if (cloud.getTorexType() != 1 || cloud.isVacuum() || !SMOKE_SHADER.ready()) {
            return false;
        }
        CLOUDS.add(cloud);
        long now = System.currentTimeMillis();
        if (cloud.tickCount < 10 && now - NukeScreenEffects.flashTimestamp > 1000 && (blastOf(cloud) == null || blastOf(cloud).age(0) < WHITE_S)) {
            NukeScreenEffects.flashTimestamp = now;
        }
        return true;
    }

    private static Blast blastOf(EntityNukeTorex cloud) {
        for (Blast b : BLASTS) {
            if (b.fx.main() && b.fx.at().distanceToSqr(cloud.position()) < 64) {
                return b;
            }
        }
        return null;
    }

    private static void tick(ClientTickEvent.Pre event) {
        var level = mc().level;
        CLOUDS.removeIf(cloud -> cloud.isRemoved() || cloud.level() != level);
        if (level == null) {
            BLASTS.clear();
            return;
        }
        for (Blast b : BLASTS) {
            if (b.fx.main()) {
                for (EntityNukeTorex cloud : level.getEntitiesOfClass(EntityNukeTorex.class, new AABB(b.fx.at(), b.fx.at()).inflate(8))) {
                    cloud.didPlaySound = true; // the rumble is one of our layers
                }
            }
        }
        for (EntityNukeTorex cloud : CLOUDS) {
            int every = Math.max(1, cloud.tickCount * 5 / DUST);
            cloud.cloudlets.removeIf(c -> c.type == TorexType.SHOCK && c.startingScale == DUST_SIZE && c.getCreationOrdinal() % every != 0);
            for (Cloudlet c : cloud.cloudlets) {
                if (c.type == TorexType.SHOCK && c.startingScale == DUST_SIZE) {
                    c.startingScale = KEPT_SIZE;
                    settle(level, c);
                }
            }
        }
    }

    /** NTM puts ground puffs on the highest block, treetops included: down to the ground under the tree. */
    private static void settle(Level level, Cloudlet c) {
        BlockPos.MutableBlockPos pos = BlockPos.containing(c.posX, c.posY - 1, c.posZ).mutable();
        for (int i = 0; i < 24; i++, pos.move(0, -1, 0)) {
            BlockState state = level.getBlockState(pos);
            if (!state.isAir() && !state.is(BlockTags.LEAVES) && !state.is(BlockTags.LOGS)) {
                c.posY = c.prevPosY = pos.getY() + 1;
                return;
            }
        }
    }

    private static float distance(Blast b) {
        return (float) Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceTo(b.fx.at());
    }

    private static void render(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (BLASTS.isEmpty() && CLOUDS.isEmpty() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || mc.level == null) {
            return;
        }
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (Iterator<Blast> it = BLASTS.iterator(); it.hasNext(); ) {
            Blast b = it.next();
            float age = b.age(pt);
            if (age > b.life() || age < -1) {
                it.remove();
            } else if (b.fx.main() && age > WHITE_S && age < WHITE_S + 0.5F) {
                NukeScreenEffects.flashTimestamp = 0;
            }
        }
        if (!SHADER.ready()) {
            return;
        }
        RenderSystem.setShaderTexture(0, noise());
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        Matrix4f pose = event.getPoseStack().last().pose();
        // far to near: smoke behind a fireball, the fireball, smoke in front of it
        List<Blast> balls = new ArrayList<>(BLASTS);
        balls.sort(Comparator.comparingDouble(b -> -b.fx.at().distanceToSqr(cam)));
        Iterator<Blast> next = balls.iterator();
        Blast ball = next.hasNext() ? next.next() : null;
        // shortcut: every fireball is sorted into the first cloud, sort all puffs together if overlapping mushrooms look wrong
        for (EntityNukeTorex cloud : CLOUDS) {
            if (!cloud.isClientAnimationReady()) {
                continue;
            }
            TorexCloudletRenderData.sort(cloud, cam);
            Vector3f look = event.getCamera().getLookVector(), up = event.getCamera().getUpVector(), left = event.getCamera().getLeftVector();
            Blast own = blastOf(cloud);
            float ownT = own == null ? 1 : own.t(pt), ownSize = own == null ? 0 : ballSize(own.fx.radius(), ownT);
            double ownY = own == null ? 0 : own.fx.at().y + ballRise(own.fx.radius(), ownT);
            // a small balefire cloud is a bush in its own crater: drawn larger, the big ones as they are
            float grown = Mth.clampedLerp(1.7F, 1, ((float) cloud.getScale() - 1.2F) / 1.8F);
            float burning = (float) Math.exp(-(cloud.tickCount + pt) / 140);
            VertexConsumer out = SMOKE.begin(buffers);
            for (Cloudlet c : cloud.cloudlets) {
                float more = c.type == TorexType.SHOCK ? 1 : grown;
                double wx = cloud.getX() + (c.getInterpX(pt) - cloud.getX()) * more, wy = cloud.getY() + (c.getInterpY(pt) - cloud.getY()) * more,
                        wz = cloud.getZ() + (c.getInterpZ(pt) - cloud.getZ()) * more;
                float x = (float) (wx - cam.x), y = (float) (wy - cam.y), z = (float) (wz - cam.z), size = c.getScale() * more;
                double d2 = x * x + y * y + z * z;
                while (ball != null && d2 < ball.fx.at().distanceToSqr(cam)) {
                    SMOKE.end(buffers);
                    drawBall(buffers, pose, ball, cam, pt);
                    ball = next.hasNext() ? next.next() : null;
                    out = SMOKE.begin(buffers);
                }
                if (x * look.x + y * look.y + z * look.z < -size) {
                    continue;
                }
                float alpha = c.getAlpha() * Mth.clamp((float) Math.sqrt(d2) / size - 0.3F, 0, 1);
                if (ownT < 1) {
                    // the mushroom comes out of the fireball as that thins, not through it
                    double dx = wx - cloud.getX(), dy = wy - ownY, dz = wz - cloud.getZ();
                    float in = 1 - smooth(0.7F, 1.15F, (float) Math.sqrt(dx * dx + dy * dy + dz * dz) / ownSize);
                    alpha *= 1 - in * (1 - smooth(0.30F, 0.75F, ownT));
                }
                if (alpha > 0.01F) {
                    // NTM's green is 0.25 cold to 2 at the core, which it keeps for a minute; ours burns out
                    float heat = Mth.clamp(((float) c.getInterpColor(1, pt) - 0.25F) / 1.75F, 0, 1) * (0.04F + 0.96F * burning);
                    puff(out, pose, x, y, z, size, up, left, c, heat, alpha);
                }
            }
            SMOKE.end(buffers);
        }
        for (; ball != null; ball = next.hasNext() ? next.next() : null) {
            drawBall(buffers, pose, ball, cam, pt);
        }
        for (Blast b : BLASTS) {
            float front = (b.age(pt) - PULL_S) * SPEED_S, reach = 3 * b.fx.radius();
            if (b.fx.main() && front > 0 && front < reach) {
                Vec3 at = b.fx.at().subtract(cam);
                sphere(GLOW.begin(buffers), pose, (float) at.x, (float) at.y, (float) at.z, front, FRONT, front / reach, b.seed, 1 - front / reach);
            }
        }
        GLOW.end(buffers);
    }

    private static float smooth(float from, float to, float v) {
        float t = Mth.clamp((v - from) / (to - from), 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** One of NTM's puffs; colour = heat, brightness, kind (0 smoke, 0.5 dust on the ground, 1 white mist): see balefire_smoke.fsh. */
    private static void puff(VertexConsumer out, Matrix4f pose, float x, float y, float z, float size, Vector3f up, Vector3f left,
                             Cloudlet c, float heat, float alpha) {
        float r = heat, g = c.colorMod, b = c.type == TorexType.CONDENSATION ? 1 : c.type == TorexType.SHOCK ? 0.5F : 0;
        if (c.type == TorexType.SHOCK) {
            y += size * 0.5F;
        }
        int number = 2 * (int) (c.getCreationOrdinal() % 997);
        for (int corner = 0; corner < 4; corner++) {
            int u = corner / 2, v = corner == 1 || corner == 2 ? 1 : 0;
            float a = (1 - 2 * u) * size, h = (2 * v - 1) * size;
            QuadShader.vertex(out, pose, x + left.x * a + up.x * h, y + left.y * a + up.y * h, z + left.z * a + up.z * h, number + u * 0.999F, v, r, g, b, alpha);
        }
    }

    private static void drawBall(MultiBufferSource.BufferSource buffers, Matrix4f pose, Blast b, Vec3 cam, float pt) {
        float age = b.age(pt), r = b.fx.radius(), t = b.t(pt);
        Vec3 at = b.fx.at().subtract(cam);
        VertexConsumer out = GLOW.begin(buffers);
        if (b.fx.main() && age < PULL_S) {
            // the pull: a small ball that shrinks before it lets go
            float p = Math.max(age, 0) / PULL_S;
            sphere(out, pose, (float) at.x, (float) at.y + r * 0.15F, (float) at.z, r * 0.3F * (1 - 0.75F * p * p), BALL, 0, b.seed, 1);
        } else if (t >= 0 && t < 1) {
            r *= b.fx.main() ? 1 : 1.2F;
            sphere(out, pose, (float) at.x, (float) at.y + ballRise(r, t), (float) at.z, ballSize(r, t), BALL, t, b.seed, 1);
        }
        GLOW.end(buffers);
    }

    /** Random values the shaders blend into smooth 3D noise with one read: g is r's next layer, (37, 239) further on. */
    private static int noise() {
        if (noise == null) {
            NativeImage image = new NativeImage(256, 256, false);
            for (int x = 0; x < 256; x++) {
                for (int y = 0; y < 256; y++) {
                    int above = (int) (hash(x + 37 & 255, y + 239 & 255, 0) * 255);
                    image.setPixelRGBA(x, y, 0xFF000000 | above << 8 | (int) (hash(x, y, 0) * 255));
                }
            }
            noise = new DynamicTexture(image);
            noise.setFilter(true, false);
        }
        return noise.getId();
    }

    /**
     * The fireball at {@code t} of its life. One continuous motion: thrown out, braked by the air, then drifting wider and
     * upward to the end. It never shrinks; the shader thins it out.
     */
    private static float ballSize(float r, float t) {
        return r * (0.95F * (1 - (float) Math.exp(-16 * t)) + 0.55F * t);
    }

    private static float ballRise(float r, float t) {
        return r * (0.12F + 0.95F * t * (0.35F + 0.65F * t));
    }

    /** The sphere the shader fills (ball) or draws on (front); uv = longitude, latitude, and the radius (see balefire.fsh). */
    private static void sphere(VertexConsumer out, Matrix4f pose, float x, float y, float z, float radius, float kind,
                               float age, float seed, float strength) {
        // a colour channel is 256 steps, too coarse for motion: age takes two (see balefire.fsh)
        int age16 = Math.round(Mth.clamp(age, 0, 1) * 65535), size = 2 * Math.max(1, Math.round(radius * 16));
        radius = size / 32F;
        float kindSeed = (kind == FRONT ? 0.5F : 0) + 0.49F * seed, high = (age16 >> 8) / 255F, low = (age16 & 255) / 255F;
        float s = Mth.clamp(strength, 0, 1);
        // the ball's shader works per pixel, so a coarse mesh around it will do (1.03: see balefire.vsh)
        int lon = kind == BALL ? 24 : 96, lat = lon / 2;
        float reach = kind == BALL ? radius * 1.03F : radius;
        for (int j = 0; j < lat; j++) {
            for (int k = 0; k < lon; k++) {
                for (int corner = 0; corner < 4; corner++) {
                    int jj = j + (corner == 1 || corner == 2 ? 1 : 0), kk = k + corner / 2;
                    float a = Mth.PI * jj / lat, o = Mth.TWO_PI * kk / lon, ring = reach * Mth.sin(a);
                    QuadShader.vertex(out, pose, x + ring * Mth.cos(o), y + reach * Mth.cos(a), z + ring * Mth.sin(o),
                            size + (float) kk / lon, (float) jj / lat, kindSeed, high, low, s);
                }
            }
        }
    }

    private static float noise(float x, float y, float z) {
        int xi = Mth.floor(x), yi = Mth.floor(y), zi = Mth.floor(z);
        float fx = x - xi, fy = y - yi, fz = z - zi;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        fz = fz * fz * (3 - 2 * fz);
        return Mth.lerp(fz, Mth.lerp(fy, Mth.lerp(fx, hash(xi, yi, zi), hash(xi + 1, yi, zi)),
                        Mth.lerp(fx, hash(xi, yi + 1, zi), hash(xi + 1, yi + 1, zi))),
                Mth.lerp(fy, Mth.lerp(fx, hash(xi, yi, zi + 1), hash(xi + 1, yi, zi + 1)),
                        Mth.lerp(fx, hash(xi, yi + 1, zi + 1), hash(xi + 1, yi + 1, zi + 1))));
    }

    private static float hash(int x, int y, int z) {
        int h = x * 374761393 + y * 668265263 + z * 1274126177;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xFFFF) / 65535F;
    }

    /** 1 beside the blast, 0 at four radii. */
    private static float near(Blast b, float d) {
        return Mth.clamp(1.25F * (1 - d / (b.fx.radius() * 4)), 0, 1);
    }

    /** After NTM's white: dark for a moment, then green-white again and slowly out. */
    private static void screen(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (BLASTS.isEmpty() || mc.level == null) {
            return;
        }
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        int w = event.getGuiGraphics().guiWidth(), h = event.getGuiGraphics().guiHeight();
        for (Blast b : BLASTS) {
            float t = b.age(pt) - WHITE_S;
            if (!b.fx.main() || t < 0 || t > FLASH) {
                continue;
            }
            float n = near(b, distance(b)) * (mc.options.hideLightningFlash().get() ? 0.15F : 1);
            float dark = Mth.clamp(1 - Math.abs(t - 0.08F) / 0.08F, 0, 1) * 0.55F;
            float light = Mth.clamp((t - 0.12F) / 0.1F, 0, 1) * (float) Math.pow(1 - t / FLASH, 3) * 0.8F;
            fill(event, w, h, dark * n, 0x001004);
            fill(event, w, h, light * n, 0xC8FFB4);
        }
    }

    private static void fill(RenderGuiEvent.Pre event, int w, int h, float alpha, int rgb) {
        int a = Math.round(alpha * 255);
        if (a > 0) {
            event.getGuiGraphics().fill(0, 0, w, h, a << 24 | rgb);
        }
    }

    private static void shake(ViewportEvent.ComputeCameraAngles event) {
        if (BLASTS.isEmpty() || Minecraft.getInstance().level == null) {
            return;
        }
        for (Blast b : BLASTS) {
            float age = b.age((float) event.getPartialTick()), d = distance(b);
            float t = b.fx.main() ? (age - b.arrival(d)) / SHAKE : age / 0.5F;
            if (t < 0 || t > 1) {
                continue;
            }
            float force = near(b, d) * (1 - t) * (1 - t) * (b.fx.main() ? 3.5F : 1);
            float s = b.seed * 100;
            event.setPitch(event.getPitch() + force * (noise(age * 31, s, 1) - 0.5F));
            event.setYaw(event.getYaw() + force * (noise(age * 29, s, 2) - 0.5F));
            event.setRoll(event.getRoll() + force * 0.6F * (noise(age * 27, s, 3) - 0.5F));
        }
    }
}
