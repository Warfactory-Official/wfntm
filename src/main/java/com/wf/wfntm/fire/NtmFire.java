package com.wf.wfntm.fire;

import com.hbm.capability.HbmLivingProps;
import com.hbm.entity.effect.EntityFireLingering;
import com.hbm.util.ContaminationUtil;
import com.hbm.util.ContaminationUtil.ContaminationType;
import com.hbm.util.ContaminationUtil.HazardType;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.fire.api.FireLingeringEntity;
import com.wf.wflib.fire.api.FireType;
import com.wf.wflib.fire.api.FireTypes;
import com.wf.wflib.fire.api.WFFire;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * NTM burns on WFLib fire: {@code HbmLivingProps} counters stored as WFLib {@link FireType}s (fire -> NORMAL,
 * phosphorus -> PHOSPHORUS at WFLib rates; balefire / black fire registered here with NTM's), NTM lingering fire
 * replaced by {@link FireLingeringEntity} on join. Damage: WFLib {@code DamageClass.FIRE}.
 */
public final class NtmFire {
    /** NTM: 5 per 20 t + 5 RAD/t; water, fire immunity no help. */
    public static final FireType BALEFIRE = FireTypes.register(FireType.builder(id("balefire"))
            .damage(5F).interval(20).burnTicks(100).survivesWater().hurtsFireImmune().noVanillaFire()
            .flames(0x30FF60, true).light(0x50FF70, 18F).burn(new Radiating()).build());
    /** NTM 358.00 BL: 10 per 10 t + 5 RAD/t; caught: 200, else +5. */
    public static final FireType BLACK_FIRE = FireTypes.register(FireType.builder(id("black_fire"))
            .damage(10F).interval(10).burnTicks(200).survivesWater().hurtsFireImmune().noVanillaFire()
            .flames(0x30105A, true).light(0x8040E0, 10F).burn(new Radiating() {
                @Override
                public int ignite(int current, int ticks) {
                    return current < 200 ? 200 : current + 5;
                }
            }).build());

    private NtmFire() {
    }

    public static void init() {
        HbmLivingProps.FIRE_STORE.register(new HbmLivingProps.FireStore() {
            @Override
            public int get(LivingEntity entity, HbmLivingProps.Burn burn) {
                return WFFire.get(entity).getTicks(type(burn));
            }

            @Override
            public void set(LivingEntity entity, HbmLivingProps.Burn burn, int ticks) {
                WFFire.get(entity).setTicks(type(burn), ticks);
            }
        });
        NeoForge.EVENT_BUS.addListener(NtmFire::replaceLingering);
    }

    static FireType type(HbmLivingProps.Burn burn) {
        return switch (burn) {
            case FIRE -> FireType.NORMAL;
            case PHOSPHORUS -> FireType.PHOSPHORUS;
            case BALEFIRE -> BALEFIRE;
            case BLACK -> BLACK_FIRE;
        };
    }

    /** NTM patch -> WFLib patch, same area / life / what it sets alight. OXY ignites nothing: left alone. */
    private static void replaceLingering(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof EntityFireLingering ntm)) {
            return;
        }
        FireType type;
        int ignite;
        switch (ntm.getFireType()) {
            case EntityFireLingering.TYPE_DIESEL -> {
                type = FireType.NORMAL;
                ignite = 60;
            }
            case EntityFireLingering.TYPE_PHOSPHORUS -> {
                type = FireType.NORMAL;
                ignite = 300;
            }
            case EntityFireLingering.TYPE_BALEFIRE -> {
                type = BALEFIRE;
                ignite = 100;
            }
            case EntityFireLingering.TYPE_BLACK -> {
                type = BLACK_FIRE;
                ignite = 200;
            }
            default -> {
                return;
            }
        }
        event.setCanceled(true);
        FireLingeringEntity.spawn(event.getLevel(), ntm.getX(), ntm.getY(), ntm.getZ(), ntm.getAreaWidth(),
                ntm.getAreaHeight(), ntm.maxAge, type).setIgniteTicks(ignite);
    }

    /** NTM balefire / black fire: 5 RAD per burning tick. */
    private static class Radiating implements FireType.Burn {
        @Override
        public void tick(LivingEntity entity, int remaining) {
            ContaminationUtil.contaminate(entity, HazardType.RADIATION, ContaminationType.CREATIVE, 5F);
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path);
    }
}
