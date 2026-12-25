package com.wf.wfntm.ammo;

import com.hbm.capability.HbmLivingProps;
import com.hbm.entity.ModNtmEntities;
import com.hbm.entity.logic.EntityC130;
import com.hbm.sound.ModSounds;
import com.wf.ahf.stance.AhfStance;
import com.wf.ahf.stance.StanceState;
import com.wf.mineassault.gun.GunItem;
import com.wf.wflib.round.api.ImpactContext;
import com.wf.wflib.round.api.ImpactEffect;
import com.wf.wflib.round.api.ImpactEffects;
import com.wf.wflib.round.api.ImpactTrigger;
import com.wf.wflib.round.api.Rounds;
import dev.golem.core.world.Effects;
import java.util.Locale;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * NTM-only round effects (no WFLib counterpart).
 * | id | params | triggers |
 * |---|---|---|
 * | {@code drop_from_sky} | {@code entity}, {@code sound} (none) | all: entity 50 b above |
 * | {@code c130_<payload>} | - | FLIGHT, age 40: C-130 drop over the round's column |
 * | {@code steer} | - | FLIGHT: a rocket of the quad launcher follows its aiming shooter's crosshair |
 * | {@code anthrax} | - | HIT: NTM anthrax buck's |
 */
public final class NtmRoundEffects {
    public static final ResourceLocation DROP_FROM_SKY = NtmAmmo.rl("drop_from_sky");
    public static final ResourceLocation ANTHRAX = NtmAmmo.rl("anthrax");
    public static final ResourceLocation PHOSPHORUS = NtmAmmo.rl("phosphorus");
    public static final ResourceLocation STEER = NtmAmmo.rl("steer");
    private static final ResourceLocation QUADRO = NtmAmmo.rl("gun_quadro");
    static final int C130_AGE = 40;
    /** NTM {@code XFactoryRocket.steeringAccelerate}: guided out to 100 blocks at 4 b/t (7 unguided, +-0.4 a tick). */
    private static final double STEER_RANGE = 100, STEER_SPEED = 4, FREE_SPEED = 7, STEER_ACCEL = 0.4;
    /** NTM snaps the rocket round in one tick; an arc reads better. */
    private static final double STEER_TURN = Math.toRadians(30);

    private NtmRoundEffects() {
    }

    public static ResourceLocation c130(EntityC130.C130PayloadType payload) {
        return NtmAmmo.rl("c130_" + payload.name().toLowerCase(Locale.ROOT));
    }

    static void register() {
        ImpactEffects.registerFactory(DROP_FROM_SKY, (on, p) -> {
            ResourceLocation type = p.reqRl("entity");
            @Nullable ResourceLocation sound = p.rl("sound", null);
            return new ImpactEffect() {
                @Override
                public void apply(ImpactContext ctx) {
                    dropFromSky(ctx, type, sound);
                }

                @Override
                public void check(RegistryAccess registries) {
                    if (!BuiltInRegistries.ENTITY_TYPE.containsKey(type)) {
                        throw new IllegalStateException("drop_from_sky: entity " + type + " not registered");
                    }
                    if (sound != null && registries.registryOrThrow(Registries.SOUND_EVENT).getHolder(
                            ResourceKey.create(Registries.SOUND_EVENT, sound)).isEmpty()) {
                        throw new IllegalStateException("drop_from_sky: sound " + sound + " not registered");
                    }
                }
            };
        });
        for (EntityC130.C130PayloadType payload : EntityC130.C130PayloadType.values()) {
            ImpactEffects.registerFactory(c130(payload), (on, p) -> {
                if (on != ImpactTrigger.FLIGHT) {
                    throw new IllegalArgumentException("needs on: flight, got " + on.key);
                }
                return ctx -> {
                    if (ctx.age() == C130_AGE) {
                        callC130(ctx, payload);
                    }
                };
            });
        }
        com.wf.wfntm.gun.NtmGrapple.registerEffect();
        ImpactEffects.registerFactory(STEER, (on, p) -> {
            if (on != ImpactTrigger.FLIGHT) {
                throw new IllegalArgumentException("needs on: flight, got " + on.key);
            }
            return NtmRoundEffects::steer;
        });
        ImpactEffects.register(ANTHRAX, ctx -> {
            if (ctx.entity() instanceof LivingEntity living) {
                HbmLivingProps.applyAnthrax(living);
                Effects.add(living, MobEffects.POISON, 15 * 20, 1);
            }
        });
        ImpactEffects.register(PHOSPHORUS, ctx -> {
            if (ctx.entity() instanceof LivingEntity living) {
                HbmLivingProps.setPhosphorusAtLeast(living, 300);
            }
        });
    }

    private static void steer(ImpactContext ctx) {
        if (!(ctx.shooter() instanceof ServerPlayer p) || !(ctx.key() instanceof Long key)
                || !(p.getMainHandItem().getItem() instanceof GunItem g) || !g.def().id().equals(QUADRO)) {
            return;
        }
        double speed = ctx.velocity().length();
        StanceState stance = AhfStance.get(p);
        Vec3 dir = ctx.velocity().scale(1 / Math.max(speed, 1e-6));
        boolean guided = stance != null && stance.ads() && ctx.at().distanceTo(p.position()) <= STEER_RANGE;
        Vec3 turned = dir;
        if (guided) {
            Vec3 eye = p.getEyePosition();
            Vec3 aim = ctx.level().clip(new ClipContext(eye, eye.add(p.getViewVector(1).scale(200)),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getLocation();
            turned = turn(dir, aim.subtract(ctx.at()));
        }
        double wanted = guided ? Math.max(STEER_SPEED, speed - STEER_ACCEL) : Math.min(FREE_SPEED, speed + STEER_ACCEL);
        if (speed < 1e-6 || turned == dir && Math.abs(wanted - speed) < 0.05) {
            return;
        }
        Rounds.deflect(ctx.level(), key, ctx.at(), turned.scale(wanted));
    }

    /** Unit {@code dir} turned toward {@code to} by at most {@link #STEER_TURN}; unchanged within 3 blocks of the point. */
    static Vec3 turn(Vec3 dir, Vec3 to) {
        double d = to.length();
        if (d < 3) {
            return dir;
        }
        Vec3 want = to.scale(1 / d);
        double angle = Math.acos(Mth.clamp(dir.dot(want), -1, 1));
        if (angle <= STEER_TURN) {
            return want;
        }
        Vec3 side = want.subtract(dir.scale(dir.dot(want)));
        // dead astern: any side will do
        side = side.lengthSqr() < 1e-9 ? dir.cross(Math.abs(dir.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)) : side;
        return dir.scale(Math.cos(STEER_TURN)).add(side.normalize().scale(Math.sin(STEER_TURN)));
    }

    private static void dropFromSky(ImpactContext ctx, ResourceLocation type, @Nullable ResourceLocation sound) {
        Entity e = BuiltInRegistries.ENTITY_TYPE.get(type).create(ctx.level());
        if (e == null) {
            throw new IllegalStateException("drop_from_sky: " + type + " not creatable");
        }
        Vec3 at = ctx.at().add(0, 50, 0);
        e.setPos(at);
        ctx.level().addFreshEntity(e);
        if (sound != null) {
            ctx.level().playSound(null, at.x, at.y, at.z, BuiltInRegistries.SOUND_EVENT.get(sound),
                    SoundSource.PLAYERS, 100F, 1F);
        }
    }

    private static void callC130(ImpactContext ctx, EntityC130.C130PayloadType payload) {
        Entity shooter = ctx.shooter();
        if (shooter != null) {
            ctx.level().playSound(null, shooter.getX(), shooter.getY(), shooter.getZ(), ModSounds.TECH_BLEEP.get(),
                    SoundSource.PLAYERS, 1F, 1F);
        }
        int x = (int) Math.floor(ctx.at().x);
        int z = (int) Math.floor(ctx.at().z);
        EntityC130 c130 = new EntityC130(ModNtmEntities.C130.get(), ctx.level());
        c130.fac(ctx.level(), x, ctx.level().getHeight(Heightmap.Types.WORLD_SURFACE, x, z), z, payload);
        c130.addToLevel();
    }
}
