package com.wf.wfntm.spray;

import com.hbm.entity.projectile.EntityChemical;
import com.hbm.inventory.fluid.FluidType;
import com.hbm.inventory.fluid.Fluids;
import com.hbm.inventory.fluid.trait.FluidTraitSimple;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.gun.NtmBlastDamage;
import com.wf.wflib.mist.api.spray.SprayJet;
import com.wf.wflib.mist.api.spray.SprayContact;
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
    private static final Map<Fluid, Optional<SprayPayload>> CACHE = new ConcurrentHashMap<>();

    private static final SprayJet.Hit HIT = new SprayJet.Hit() {
        @Override
        public void entity(ServerLevel level, SprayContact at, Entity target) {
            NtmBlastDamage.spraying(at.owner(), () -> EntityChemical.affect(splash(at), target, at.intensity()));
        }

        @Override
        public void block(ServerLevel level, SprayContact at, BlockHitResult hit) {
            EntityChemical.blockImpact(splash(at), hit);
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
        boolean gas = FluidTraitSimple.isGaseousAny(type);
        int life = EntityChemical.maxAge(style);
        SprayJet base = gas ? SprayJet.GAS : SprayJet.LIQUID;
        SprayJet jet = new SprayJet(SPEED, EntityChemical.gravity(style), EntityChemical.airDrag(style),
                EntityChemical.waterDrag(style), life, base.radius(), gas ? -base.radius() / life : base.growth(),
                SprayJet.Surface.STOP, false, HIT);
        SprayPayload payload = SprayPayload.INERT.jet(jet);
        return EntityChemical.getExtinguishingType(type) != null ? payload.asDousing() : payload;
    }

    /** Carrier = the stream owner: damage's direct entity, ender-juice teleport origin. */
    private static EntityChemical.Splash splash(SprayContact at) {
        return new EntityChemical.Splash(at.owner(), at.owner(), type(at.fluid()), at.random(), at::end);
    }
}
