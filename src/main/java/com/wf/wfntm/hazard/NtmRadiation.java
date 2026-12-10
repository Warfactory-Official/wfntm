package com.wf.wfntm.hazard;

import com.hbm.capability.HbmLivingProps;
import com.hbm.handler.EntityEffectHandler;
import com.hbm.handler.HazmatRegistry;
import com.hbm.handler.radiation.RadiationSystemNT;
import com.hbm.util.ContaminationUtil;
import com.wf.wflib.hazard.HazardProtection;
import com.wf.wflib.hazard.api.ContaminationUtil.ContaminationType;
import com.wf.wflib.hazard.api.ContaminationUtil.HazardType;
import com.wf.wflib.radiation.api.RadiationProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;

/** NTM owns radiation: WFLib field and dose delegate here; WFLib armour/masks add NTM hazmat resistance. */
public final class NtmRadiation implements RadiationProvider {

    /** NTM resistance r => dose x 10^-r. */
    private static final double MIN_PASS = 1.0E-6D;

    private NtmRadiation() {
    }

    public static void init() {
        RadiationProvider.install(new NtmRadiation());
        HazmatRegistry.CONTRIBUTIONS.register(entity ->
                (float) -Math.log10(Math.max(MIN_PASS, HazardProtection.radiationMod(entity))));
    }

    @Override
    public double at(ServerLevel level, BlockPos pos) {
        return RadiationSystemNT.getRadForCoord(level, pos);
    }

    @Override
    public double dose(ServerLevel level, BlockPos pos) {
        return EntityEffectHandler.fieldDose(level, pos, null);
    }

    @Override
    public void add(ServerLevel level, BlockPos pos, double amount, double saturation) {
        RadiationSystemNT.incrementRad(level, pos, amount, saturation);
    }

    @Override
    public void set(ServerLevel level, BlockPos pos, double rad) {
        RadiationSystemNT.setRadForCoord(level, pos, rad);
    }

    @Override
    public double get(LivingEntity entity, Quantity quantity) {
        return switch (quantity) {
            case RADIATION -> HbmLivingProps.getRadiation(entity);
            case RAD_ENV -> HbmLivingProps.getRadEnv(entity);
            case RAD_BUF -> HbmLivingProps.getRadBuf(entity);
            case DIGAMMA -> HbmLivingProps.getDigamma(entity);
        };
    }

    @Override
    public void set(LivingEntity entity, Quantity quantity, double value) {
        switch (quantity) {
            case RADIATION -> HbmLivingProps.setRadiation(entity, value);
            case RAD_ENV -> HbmLivingProps.setRadEnv(entity, value);
            case RAD_BUF -> HbmLivingProps.setRadBuf(entity, value);
            case DIGAMMA -> HbmLivingProps.setDigamma(entity, value);
        }
    }

    @Override
    public boolean contaminate(LivingEntity entity, HazardType hazard, ContaminationType cont, double amount) {
        return ContaminationUtil.contaminate(entity, ContaminationUtil.HazardType.valueOf(hazard.name()),
                ContaminationUtil.ContaminationType.valueOf(cont.name()), amount);
    }

    @Override
    public double radiationMod(LivingEntity entity) {
        return ContaminationUtil.calculateRadiationMod(entity);
    }
}
