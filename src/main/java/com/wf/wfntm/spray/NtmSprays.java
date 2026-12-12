package com.wf.wfntm.spray;

import com.hbm.entity.projectile.EntityChemical;
import com.hbm.inventory.fluid.FluidType;
import com.hbm.inventory.fluid.Fluids;
import com.hbm.inventory.fluid.trait.FluidTraitSimple;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.mist.api.spray.SprayJet;
import com.wf.wflib.mist.api.spray.SprayJetEntity;
import com.wf.wflib.mist.api.spray.SprayPayload;
import com.wf.wflib.mist.api.spray.SprayPayloads;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Every NTM fluid with a chemthrower style sprays as a WFLib jet: NTM physics + {@code EntityChemical} splash. */
public final class NtmSprays {

    /** Chemthrower muzzle speed, b/t. */
    private static final float SPEED = 1F;
    /** EntityChemical gas reach at full intensity. */
    private static final double GAS_REACH = 2.5D;

    private static final Map<Fluid, Optional<SprayPayload>> CACHE = new ConcurrentHashMap<>();

    private static final SprayJet.Hit HIT = new SprayJet.Hit() {
        @Override
        public void entity(ServerLevel level, SprayJetEntity jet, Entity target, double intensity) {
            EntityChemical.affect(splash(jet), target, intensity);
        }

        @Override
        public void block(ServerLevel level, SprayJetEntity jet, BlockHitResult hit) {
            EntityChemical.blockImpact(splash(jet), hit);
        }
    };

    private NtmSprays() {
    }

    public static void init() {
        SprayPayloads.RESOLVERS.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_fluids"), 0,
                fluid -> CACHE.computeIfAbsent(fluid, f -> Optional.ofNullable(resolve(f))).orElse(null));
    }

    /** NTM type of a sprayed fluid; NONE when NTM gives it no chemthrower style. */
    public static FluidType type(Fluid fluid) {
        FluidType type = Fluids.fromVanilla(fluid);
        return EntityChemical.getStyleFromType(type) == EntityChemical.ChemicalStyle.NULL ? Fluids.NONE : type;
    }

    @Nullable
    private static SprayPayload resolve(Fluid fluid) {
        FluidType type = type(fluid);
        if (type == Fluids.NONE) {
            return null;
        }
        EntityChemical.ChemicalStyle style = EntityChemical.getStyleFromType(type);
        double cloud = FluidTraitSimple.isGaseousAny(type) ? GAS_REACH : 0D;
        SprayJet jet = new SprayJet(SPEED, EntityChemical.gravity(style), EntityChemical.airDrag(style),
                EntityChemical.waterDrag(style), EntityChemical.maxAge(style), cloud, HIT);
        return SprayPayload.INERT.jet(jet);
    }

    private static EntityChemical.Splash splash(SprayJetEntity jet) {
        return new EntityChemical.Splash(jet, jet.owner(), type(jet.fluid()), jet.getRandom(), jet::discard);
    }
}
