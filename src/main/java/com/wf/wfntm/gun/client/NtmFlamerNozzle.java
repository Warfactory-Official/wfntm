package com.wf.wfntm.gun.client;

import com.wf.gemrender.particle.GemRenderParticleTypes;
import com.wf.gemrender.particle.ParticleBuffer;
import com.wf.gemrender.particle.ParticleEmitter;
import com.wf.gemrender.particle.ParticleLook;
import com.wf.gemrender.particle.ParticleModels;
import com.wf.gemrender.particle.ParticlePool;
import com.wf.gemrender.particle.ParticleStyle;
import com.wf.mineassault.fx.client.GunFx;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.mineassault.pack.def.Mechanics;
import com.wf.mineassault.view.GunDrawObservers;
import com.wf.wflib.fx.api.FlywheelEffectManager;
import com.wf.wflib.fx.api.WFFlywheelEffect;
import com.wf.wfntm.WfNtm;
import dev.engine_room.flywheel.api.model.Model;
import dev.engine_room.flywheel.api.visual.EffectVisual;
import dev.engine_room.flywheel.api.visualization.VisualizationContext;
import dev.engine_room.flywheel.lib.visual.AbstractVisual;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Random;

/**
 * Flamers at the drawn muzzle: a pilot flame always lit, and while firing a jet that leaves the nozzle as blue gas and
 * catches into orange flame a hand's width out.
 */
@EventBusSubscriber(modid = WfNtm.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class NtmFlamerNozzle implements GunDrawObservers {
    /** Pilot flame / jet, particles per second. */
    private static final float PILOT_RATE = 40, JET_RATE = 240;
    /** Jet speed along the bore, blocks per second; gas until {@code CATCH} blocks out. */
    private static final float JET_SPEED = 6, CATCH = 0.25F;
    private static final int GAS = 0x4A7CFF, FIRE = 0xFF8A2A, PILOT = 0xFFB040;
    private static final Random RANDOM = new Random();
    private static final Int2LongOpenHashMap LAST = new Int2LongOpenHashMap();
    @Nullable
    private static Flames flames;

    private NtmFlamerNozzle() {
    }

    @SubscribeEvent
    static void setup(FMLClientSetupEvent event) {
        GunDrawObservers.OBSERVERS.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "flamer_nozzle"), 0,
                new NtmFlamerNozzle());
    }

    @Override
    public void muzzle(Entity shooter, GunDef def, Vec3 muzzle, Vec3 dir) {
        if (!def.id().getNamespace().equals(WfNtm.MOD_ID)
                || !(def.mechanics().delivery() instanceof Mechanics.Delivery.Spray s) || s.ignite() == null) {
            return;
        }
        long nowNs = System.nanoTime();
        long last = LAST.put(shooter.getId(), nowNs);
        float dt = last == 0 ? 0 : Math.min((nowNs - last) / 1e9F, 0.1F);
        if (dt <= 0 || !FlywheelEffectManager.isAvailable(shooter.level())) {
            return;
        }
        ParticleEmitter e = Flames.at(shooter.level(), muzzle);
        // a grounded player carries one tick of gravity it never falls by
        Vec3 m = shooter.getDeltaMovement();
        Vec3 u = new Vec3(m.x, shooter.onGround() ? 0 : m.y, m.z).scale(20);
        // gun-up: world up off the bore (flamers are carried upright)
        Vec3 up = dir.scale(-dir.y).add(0, 1, 0);
        up = up.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : up.normalize();
        Vec3 side = dir.cross(up);
        for (int i = count(PILOT_RATE * dt); i > 0; i--) {
            double j = 0.006;
            e.spawn(muzzle.x + up.x * 0.02 + RANDOM.nextGaussian() * j, muzzle.y + up.y * 0.02 + RANDOM.nextGaussian() * j,
                    muzzle.z + up.z * 0.02 + RANDOM.nextGaussian() * j, u.x + up.x * 0.25, u.y + up.y * 0.25,
                    u.z + up.z * 0.25, 0.15F + RANDOM.nextFloat() * 0.1F, 0.06F, RANDOM.nextFloat() * 6.28F, 1,
                    ParticleLook.of(PILOT));
        }
        if (!GunFx.isHeldFiring(shooter)) {
            return;
        }
        // jet leaves the bore centre, ~6 cm above the pilot light the muzzle socket sits on
        Vec3 bore = muzzle.add(up.scale(0.06));
        for (int i = count(JET_RATE * dt); i > 0; i--) {
            double a = RANDOM.nextDouble() * Math.PI * 2, r = RANDOM.nextDouble() * 0.05;
            Vec3 spread = up.scale(Math.cos(a) * r).add(side.scale(Math.sin(a) * r));
            float speed = JET_SPEED * (0.8F + RANDOM.nextFloat() * 0.4F);
            Vec3 v = dir.scale(speed).add(spread.scale(20)).add(u);
            boolean gas = RANDOM.nextFloat() < 0.4F;
            float life = gas ? CATCH / speed * 1.5F : 0.12F + RANDOM.nextFloat() * 0.12F;
            double out = gas ? 0 : CATCH * RANDOM.nextFloat();
            e.spawn(bore.x + dir.x * out, bore.y + dir.y * out, bore.z + dir.z * out, v.x, v.y, v.z, life,
                    gas ? 0.09F : 0.12F + RANDOM.nextFloat() * 0.12F, RANDOM.nextFloat() * 6.28F, gas ? 0.6F : 1,
                    ParticleLook.of(gas ? GAS : FIRE));
        }
    }

    /** {@code rate} as a whole count, the fraction rounded at random. */
    private static int count(float rate) {
        int n = (int) rate;
        return n + (RANDOM.nextFloat() < rate - n ? 1 : 0);
    }

    /** Every flamer's particles around one origin; gone once no flamer was drawn for {@link #IDLE_TICKS}. */
    private static final class Flames implements WFFlywheelEffect {
        private static final int CAPACITY = 512, IDLE_TICKS = 40;
        /** Emitter offsets are floats: farther from the origin => a new one. */
        private static final double RECENTRE = 512;
        private static int style = -1;

        private final Level level;
        private final Vec3 origin;
        private final ParticleEmitter emitter;
        private final Model model = ParticleModels.glowing(
                ResourceLocation.fromNamespaceAndPath("mineassault", "textures/particle/flash.png"));
        private int idle;

        private Flames(Level level, Vec3 at) {
            this.level = level;
            origin = at;
            emitter = ParticleEmitter.create(style(), CAPACITY, at.x, at.y, at.z);
        }

        static ParticleEmitter at(Level level, Vec3 at) {
            Flames f = flames;
            if (f == null || f.level != level || f.origin.distanceToSqr(at) > RECENTRE * RECENTRE) {
                f = flames = new Flames(level, at);
                FlywheelEffectManager.spawn(f);
            }
            f.idle = 0;
            return f.emitter;
        }

        /** 256 styles per JVM, never released. */
        private static int style() {
            if (style < 0) {
                style = ParticleBuffer.getInstance().registerStyle(ParticleStyle.builder()
                        .drag(ParticleStyle.dragFromPerTickFactor(0.9F))
                        .gravity(-1.5F)
                        .size(1, 2.5F)
                        .alpha(1, 1.5F)
                        .glow(1)
                        .spin(1.5F)
                        .build());
            }
            return style;
        }

        @Override
        public LevelAccessor level() {
            return level;
        }

        @Override
        public EffectVisual<?> visualize(VisualizationContext ctx, float partialTick) {
            return new Visual(ctx, this, partialTick);
        }

        @Override
        public void tickEffect() {
            idle++;
        }

        @Override
        public boolean isExpired() {
            return idle > IDLE_TICKS;
        }

        @Override
        public void disposeEffect() {
            if (flames == this) {
                flames = null;
            }
            emitter.close();
        }
    }

    private static final class Visual extends AbstractVisual implements EffectVisual<Flames> {
        private final ParticlePool pool;

        Visual(VisualizationContext ctx, Flames f, float partialTick) {
            super(ctx, f.level, partialTick);
            pool = new ParticlePool(ctx, f.emitter, GemRenderParticleTypes.BILLBOARD, f.model);
        }

        @Override
        protected void _delete() {
            pool.delete();
        }
    }
}
