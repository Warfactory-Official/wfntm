package com.wf.wfntm.armor;

import com.hbm.handler.ArmorModEvents;
import com.hbm.handler.JetpackHandler;
import com.hbm.items.armor.ArmorDNT;
import com.hbm.items.armor.SuitFlight;
import com.hbm.lib.ModDamageSources;
import com.hbm.util.TickPhase;
import com.mojang.serialization.Codec;
import com.wf.mineassault.pack.api.feature.ArmorFeature;
import com.wf.mineassault.pack.api.feature.Features;
import com.wf.mineassault.pack.api.feature.PackFeature;
import com.wf.mineassault.pack.def.ArmorBonus;
import com.wf.mineassault.pack.def.ArmorDef;
import com.wf.wfntm.WfNtm;
import dev.golem.core.world.Compat;
import com.hbm.api.environment.Environment;
import dev.golem.core.world.Sounds;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Unit;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * NTM per-suit behaviour (1.7 ArmorDNT / ArmorTrenchmaster / ArmorEnvsuit / ArmorBJ / ArmorEuphemium) as pack armour
 * features, active while the set is complete and powered (= NTM {@code hasFSBArmor}). MA feature ticks are server-only
 * => motion features ({@link #MOTION}) are markers, run from a both-sides player tick (player motion is client-owned).
 * Divergences: hurt hooks act at {@code LivingIncomingDamageEvent} (MA), cancel = 0; envsuit drops only its own
 * (non-ambient, <= 15 s) night vision.
 */
public final class NtmSuitFeatures {
    static final ResourceLocation ENVSUIT_SPRINT = id("envsuit_sprint");
    static final ResourceLocation DNS_FLIGHT = id("dns_flight");
    static final ResourceLocation ENVSUIT_WATER = id("envsuit_water");
    static final ResourceLocation SLOW_FALL = id("slow_fall");
    static final Set<ResourceLocation> MOTION = Set.of(DNS_FLIGHT, ENVSUIT_WATER, SLOW_FALL);

    private NtmSuitFeatures() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path);
    }

    private abstract static class Flag implements ArmorFeature<Unit> {
        @Override
        public Codec<Unit> codec() {
            return Codec.unit(Unit.INSTANCE);
        }

        @Override
        public Set<Target> targets() {
            return Set.of(PackFeature.Target.ARMOR);
        }
    }

    public static void init() {
        for (ResourceLocation marker : MOTION) {
            Features.REGISTRY.register(marker, new Flag() {
            });
        }
        Features.REGISTRY.register(id("dns_shield"), new Flag() {
            @Override
            public float hurt(LivingEntity wearer, ItemStack stack, ArmorDef def, Unit config, DamageSource source,
                              float amount) {
                if (source.is(DamageTypeTags.IS_EXPLOSION)) {
                    return amount * 0.001F;
                }
                if (amount > 0F && !ArmorDNT.SILENT_ATTACK.invoker().test(source)) {
                    plink(wearer);
                }
                return 0F;
            }
        });
        Features.REGISTRY.register(id("trench_guard"), new Flag() {
            @Override
            public float hurt(LivingEntity wearer, ItemStack stack, ArmorDef def, Unit config, DamageSource source,
                              float amount) {
                if (source.is(DamageTypeTags.IS_EXPLOSION)
                        && (source.getEntity() == wearer || source.getDirectEntity() == wearer)) {
                    return 0F;
                }
                if (wearer.getRandom().nextInt(3) == 0) {
                    plink(wearer);
                    return 0F;
                }
                return amount;
            }
        });
        // piece feature (helmet): runs whenever worn; NTM ejects it once the full set is out of power
        Features.REGISTRY.register(id("bj_lunar"), new Flag() {
            @Override
            public void tick(LivingEntity wearer, ItemStack stack, ArmorDef def, Unit config) {
                if (wearer instanceof Player p && p.level() instanceof ServerLevel server
                        && NtmArmour.view(p, false) != null && NtmArmour.view(p, true) == null) {
                    ItemStack helmet = p.getItemBySlot(EquipmentSlot.HEAD);
                    if (!p.getInventory().add(helmet)) {
                        p.drop(helmet, false);
                    }
                    p.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
                    Compat.hurt(p, server, ModDamageSources.lunar(server), 1000F);
                }
            }
        });
        NeoForge.EVENT_BUS.addListener(NtmSuitFeatures::motion);
    }

    private static void motion(PlayerTickEvent.Pre e) {
        Player p = e.getEntity();
        ArmorBonus.Set set = NtmArmour.worn(p, true);
        AttributeInstance speed = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (set == null || !set.features().containsKey(ENVSUIT_WATER)) {
            if (speed.hasModifier(ENVSUIT_SPRINT)) {
                speed.removeModifier(ENVSUIT_SPRINT);
            }
        } else {
            envsuit(p, speed);
        }
        if (set == null) {
            return;
        }
        if (set.features().containsKey(DNS_FLIGHT)) {
            dnsFlight(p);
        }
        if (set.features().containsKey(SLOW_FALL)) {
            Vec3 motion = p.getDeltaMovement();
            if (!p.isFallFlying() && motion.y < -0.25D) {
                p.setDeltaMovement(motion.x, -0.25D, motion.z);
                p.fallDistance = 0;
            }
        }
    }

    private static void plink(LivingEntity wearer) {
        ArmorModEvents.plink(wearer, Sounds.minecraft("entity.item.break"), 0.5F,
                1F + wearer.getRandom().nextFloat() * 0.5F);
    }

    private static void dnsFlight(Player player) {
        JetpackHandler.resetFlightTime(player);
        float gravity = (float) Environment.gravity(player);
        boolean backpack = JetpackHandler.isBackpackEnabled(player);
        if (JetpackHandler.isJetpackActive(player)) {
            double y = player.getDeltaMovement().y;
            if (y < 0.6D) {
                y += 0.2D;
            }
            y = SuitFlight.dnsDescent(player, y, backpack, gravity);
            player.setDeltaMovement(player.getDeltaMovement().x, y, player.getDeltaMovement().z);
            player.fallDistance = 0;
            exhaust(player);
        } else if (!player.isFallFlying()) {
            float forward = JetpackHandler.getForwardInput(player);
            float strafe = JetpackHandler.getStrafeInput(player);
            player.setDeltaMovement(SuitFlight.dnsGlide(player, player.getDeltaMovement(), backpack, forward, strafe,
                    gravity));
            if (SuitFlight.shows(player.isShiftKeyDown(), player.onGround(), backpack, forward != 0F || strafe != 0F,
                    player.isSprinting(), gravity)) {
                exhaust(player);
            }
        }
    }

    private static void exhaust(Player player) {
        if (TickPhase.every(player, 4)) {
            ArmorDNT.playThrustSound(player.level(), player);
        }
        if (!player.level().isClientSide()) {
            JetpackHandler.sendExhaust(player, JetpackHandler.EXHAUST_DNS);
        }
    }

    private static void envsuit(Player player, AttributeInstance speed) {
        if (player.isSprinting()) {
            speed.addOrUpdateTransientModifier(new AttributeModifier(ENVSUIT_SPRINT, 0.1D,
                    AttributeModifier.Operation.ADD_VALUE));
        } else {
            speed.removeModifier(ENVSUIT_SPRINT);
        }
        if (player.isInWater()) {
            if (!player.level().isClientSide()) {
                player.setAirSupply(300);
                player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 15 * 20, 0));
            }
            player.setDeltaMovement(player.getDeltaMovement().add(player.getLookAngle().scale(0.1D * player.zza)));
        } else if (!player.level().isClientSide()
                && player.getEffect(MobEffects.NIGHT_VISION) instanceof MobEffectInstance nv
                && nv.getDuration() <= 15 * 20 && !nv.isAmbient()) {
            player.removeEffect(MobEffects.NIGHT_VISION);
        }
    }
}
