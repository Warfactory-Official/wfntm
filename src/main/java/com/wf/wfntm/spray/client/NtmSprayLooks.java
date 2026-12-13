package com.wf.wfntm.spray.client;

import com.hbm.entity.projectile.EntityChemical;
import com.hbm.inventory.fluid.FluidType;
import com.hbm.inventory.fluid.Fluids;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.spray.NtmSprays;
import com.wf.wflib.mist.api.spray.SprayLook;
import com.wf.wflib.mist.api.spray.client.SprayLooks;
import net.minecraft.resources.ResourceLocation;

/**
 * NTM fluids' parcels as {@code RenderChemical} sizes / colours. AMAT / LIGHTNING beams -> small glow: parcels carry no
 * nozzle origin to draw a beam from.
 */
public final class NtmSprayLooks {

    /** NTM GAS: half-extent {@code 10p}, alpha {@code 0.5(1-p)}. */
    private static final float GAS_SIZE = 10F;
    /** NTM GASFLAME: HSB(60deg, 1, 1) -> HSB(0, 0.75, 0.5), half-extent {@code 2p}. */
    private static final SprayLook GASFLAME = new SprayLook(0xFFFF00, 0x802020, 1F, 0F, 0F, 2F, true);
    /** Burning parcels (the flamers): half-extent 0.08 -> 0.5, not WFLib's default 0.2 -> 1.4 (a 2.8 block wide puff). */
    private static final SprayLook FLAMER = new SprayLook(0xFFE08A, 0xB02008, 0.9F, 0F, 0.08F, 0.5F, true);
    private static final SprayLook BEAM = new SprayLook(0xFFFFFF, 0xFFFFFF, 0.3F, 0F, 0.1F, 0.1F, true);
    private static final SprayLook BALEFIRE = new SprayLook(0xB0FF90, 0x20A020, 0.9F, 0F, 0.2F, 1.4F, true);

    private NtmSprayLooks() {
    }

    public static void init() {
        SprayLooks.RESOLVERS.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_fluids"), 0,
                (fluid, burning) -> {
                    FluidType type = Fluids.fromVanilla(fluid);
                    if (burning) {
                        return type == Fluids.BALEFIRE ? BALEFIRE : FLAMER;
                    }
                    type = NtmSprays.type(fluid);
                    if (type == Fluids.NONE) {
                        return null;
                    }
                    int rgb = type.clientMetadata().getColor() & 0xFFFFFF;
                    return switch (EntityChemical.getStyleFromType(type)) {
                        case LIQUID -> SprayLook.drops(rgb);
                        case BURNING -> SprayLook.FLAME;
                        case GAS -> new SprayLook(rgb, rgb, 0.5F, 0F, 0F, GAS_SIZE, false);
                        case GASFLAME -> GASFLAME;
                        case AMAT, LIGHTNING -> BEAM;
                        case NULL -> null;
                    };
                });
    }
}
