package com.wf.wfntm.hazard;

import com.hbm.handler.ArmorUtil;
import com.hbm.util.ArmorRegistry;
import com.hbm.util.ArmorRegistry.HazardClass;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.respiration.api.AirThreats;
import com.wf.wflib.respiration.api.Respiration;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;

/** NTM gas masks protect in WFLib and WFLib masks protect in NTM; filters wear on both sides. */
public final class NtmRespiration {

    /** WFLib's boolean gate: filters stopping at least half count as protection. */
    private static final double PROTECTS = 0.5D;

    private static final Map<String, ResourceLocation> THREAT_OF = Map.of(
            "GAS_LUNG", AirThreats.GAS, "GAS_MONOXIDE", AirThreats.GAS, "GAS_INERT", AirThreats.GAS,
            "PARTICLE_COARSE", AirThreats.PARTICLE, "PARTICLE_FINE", AirThreats.PARTICLE,
            "BACTERIA", AirThreats.PARTICLE, "SAND", AirThreats.PARTICLE,
            "GAS_BLISTERING", AirThreats.BATTLE_GAS, "NERVE_AGENT", AirThreats.NERVE);
    private static final Map<ResourceLocation, HazardClass> CLASS_OF = Map.of(
            AirThreats.GAS, HazardClass.GAS_LUNG, AirThreats.PARTICLE, HazardClass.PARTICLE_FINE,
            AirThreats.BATTLE_GAS, HazardClass.GAS_BLISTERING, AirThreats.NERVE, HazardClass.NERVE_AGENT);

    /** Inside a cross call: the other side's bridge stays out => no NTM <-> WFLib recursion. */
    private static final ThreadLocal<Boolean> BRIDGING = ThreadLocal.withInitial(() -> false);

    private NtmRespiration() {
    }

    public static void init() {
        Respiration.SOURCES.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_masks"), 0,
                new Respiration.Source() {
                    @Override
                    public double pass(LivingEntity wearer, ResourceLocation threat) {
                        HazardClass clazz = CLASS_OF.get(threat);
                        return clazz != null && bridged(() -> ArmorRegistry.hasProtection(wearer, EquipmentSlot.HEAD,
                                clazz)) ? 0D : 1D;
                    }

                    @Override
                    public void wear(LivingEntity wearer, ResourceLocation threat, double ticks) {
                        int damage = (int) Math.ceil(ticks);
                        bridged(() -> {
                            ArmorUtil.damageGasMaskFilter(wearer, damage);
                            return true;
                        });
                    }
                });
        ArmorRegistry.EXTRA_PROTECTION.register((entity, slot, clazz) -> {
            ResourceLocation threat = THREAT_OF.get(clazz.name());
            return !BRIDGING.get() && slot == EquipmentSlot.HEAD && threat != null
                    && bridged(() -> Respiration.maskPass(entity, threat) <= PROTECTS);
        });
        ArmorUtil.EXTRA_RESPIRATOR.register(new ArmorUtil.ExtraRespirator() {
            @Override
            public boolean isEmpty(LivingEntity entity) {
                return !BRIDGING.get() && Respiration.maskWorn(entity)
                        && Respiration.maskPass(entity, AirThreats.GAS) >= 1D
                        && Respiration.maskPass(entity, AirThreats.PARTICLE) >= 1D;
            }

            @Override
            public void damageFilter(LivingEntity entity, int damage) {
                if (!BRIDGING.get()) {
                    bridged(() -> {
                        Respiration.wear(entity, AirThreats.GAS, damage);
                        return true;
                    });
                }
            }
        });
    }

    private static boolean bridged(BooleanSupplier call) {
        if (BRIDGING.get()) {
            return false;
        }
        BRIDGING.set(true);
        try {
            return call.getAsBoolean();
        } finally {
            BRIDGING.set(false);
        }
    }
}
