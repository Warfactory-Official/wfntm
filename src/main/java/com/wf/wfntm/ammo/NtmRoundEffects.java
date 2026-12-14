package com.wf.wfntm.ammo;

import com.hbm.capability.HbmLivingProps;
import com.hbm.entity.ModNtmEntities;
import com.hbm.entity.logic.EntityC130;
import com.hbm.sound.ModSounds;
import com.wf.wflib.round.api.ImpactContext;
import com.wf.wflib.round.api.ImpactEffect;
import com.wf.wflib.round.api.ImpactEffects;
import com.wf.wflib.round.api.ImpactTrigger;
import dev.golem.core.world.Effects;
import java.util.Locale;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * NTM-only round effects (no WFLib counterpart).
 * | id | params | triggers |
 * |---|---|---|
 * | {@code drop_from_sky} | {@code entity}, {@code sound} (none) | all: entity 50 b above |
 * | {@code c130_<payload>} | - | FLIGHT, age 40: C-130 drop over the round's column |
 * | {@code anthrax} | - | HIT: NTM anthrax buck's |
 */
public final class NtmRoundEffects {
    public static final ResourceLocation DROP_FROM_SKY = NtmAmmo.rl("drop_from_sky");
    public static final ResourceLocation ANTHRAX = NtmAmmo.rl("anthrax");
    public static final ResourceLocation PHOSPHORUS = NtmAmmo.rl("phosphorus");
    static final int C130_AGE = 40;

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
