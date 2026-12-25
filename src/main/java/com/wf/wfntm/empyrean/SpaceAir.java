package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.space.AirModifiers;
import com.golem.spacemod.space.CelestialBody.Atmosphere;
import com.golem.spacemod.space.Universe;
import com.ntmspace.trait.CBT_Atmosphere;
import com.ntmspace.trait.CelestialTraits;
import com.ntmspace.world.Atmospheres;
import com.wf.wfntm.WfNtm;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Empyrean's planets have the air NTM: Space gives them as it changes: terraforming, released gas, an atmosphere blown away.
 * Space sends its gases to clients itself. A planet still on its first air keeps what its data file says.
 */
public final class SpaceAir {
    /** Less than this is a leak, not an atmosphere (Space's own least for a compressor). */
    private static final double LEAST = 0.01;

    /** How a gas looks, and the pressure from which it looks so. */
    private record Gas(double height, double scaleHeight, Vector3f rayleigh, float mie, double full) {
    }

    private static final Gas EARTH = new Gas(2000, 400, new Vector3f(0.0464F, 0.108F, 0.265F), 0.025F, 1);
    private static final Gas DUNA = new Gas(1400, 280, new Vector3f(0.075F, 0.042F, 0.022F), 0.05F, 0.1);
    // the planets' data files (tools/planets.py) taken apart: a planet's first change must not make its sky jump
    private static final Map<String, Gas> GASES = Map.of(
            Atmospheres.EARTHAIR, EARTH, Atmospheres.OXYGEN, EARTH, Atmospheres.NITROGEN, EARTH,
            Atmospheres.DUNAAIR, DUNA, Atmospheres.CARBONDIOXIDE, DUNA,
            Atmospheres.EVEAIR, new Gas(3000, 600, new Vector3f(0.13F, 0.075F, 0.19F), 0.09F, 5),
            Atmospheres.TEKTOAIR, new Gas(2600, 520, new Vector3f(0.055F, 0.15F, 0.1F), 0.08F, 1.5),
            Atmospheres.XENON, new Gas(1200, 240, new Vector3f(0.1008F, 0.016F, 0.165F), 0.045F, 0.27));

    /** Only the bodies whose air has changed; replaced whole, as any thread may ask. */
    private static volatile Map<String, Optional<Atmosphere>> server = Map.of();
    private static volatile Map<String, Optional<Atmosphere>> client = Map.of();

    private SpaceAir() {
    }

    static void init(boolean onClient) {
        AirModifiers.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntmspace"),
                (body, side, air) -> (side ? client : server).getOrDefault(name(body), air));
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> server = changed(false));
        if (onClient) {
            Client.init();
        }
    }

    /** What NTM: Space calls a body of Empyrean's. */
    public static String name(Universe.Entry body) {
        ResourceLocation id = body.id();
        return id.getNamespace().equals("ntmspace") ? id.getPath() : switch (id.toString()) {
            case "spacemod:sun" -> CelestialTraits.KERBOL;
            case "spacemod:earth" -> CelestialTraits.KERBIN;
            case "spacemod:moon" -> "mun";
            default -> id.toString();
        };
    }

    private static Map<String, Optional<Atmosphere>> changed(boolean onClient) {
        Map<String, Optional<Atmosphere>> changed = new HashMap<>();
        for (String body : CelestialTraits.allBodies()) {
            List<Atmospheres.Entry> gases = Atmospheres.of(body, onClient);
            if (!isFirst(body, gases)) {
                changed.put(body, air(gases));
            }
        }
        return changed;
    }

    private static boolean isFirst(String body, List<Atmospheres.Entry> gases) {
        CBT_Atmosphere first = CelestialTraits.getDefaultTrait(body, CBT_Atmosphere.class);
        if (first == null) {
            return gases.isEmpty();
        }
        return first.fluids.size() == gases.size() && first.fluids.stream().allMatch(gas -> gases.stream().anyMatch(now ->
                now.fluid().equals(gas.fluid.getRegistryName()) && Math.abs(now.pressure() - gas.pressure) < 1.0E-5));
    }

    /**
     * Gases mixed by their pressure, thinner as there is less of them.
     * shortcut: air thicker than a gas's usual looks no thicker, when a planet with too much air should look it raise the 1 here
     */
    static Optional<Atmosphere> air(List<Atmospheres.Entry> gases) {
        double pressure = 0, strength = 0;
        for (Atmospheres.Entry gas : gases) {
            pressure += gas.pressure();
            strength += gas.pressure() / look(gas.fluid()).full();
        }
        if (pressure < LEAST) {
            return Optional.empty();
        }
        double height = 0, scaleHeight = 0;
        float mie = 0;
        Vector3f rayleigh = new Vector3f();
        boolean breathable = false;
        for (Atmospheres.Entry gas : gases) {
            Gas look = look(gas.fluid());
            double share = gas.pressure() / pressure;
            float thick = (float) (share * Math.min(1, strength));
            height += share * look.height();
            scaleHeight += share * look.scaleHeight();
            mie += thick * look.mie();
            rayleigh.fma(thick, look.rayleigh());
            breathable |= gas.fluid().equals(Atmospheres.EARTHAIR) || gas.fluid().equals(Atmospheres.OXYGEN);
        }
        return Optional.of(new Atmosphere(height, scaleHeight, rayleigh, mie, pressure, breathable));
    }

    /** Any other gas scatters its own colour. */
    private static Gas look(String fluid) {
        Gas known = GASES.get(fluid);
        if (known != null) {
            return known;
        }
        int color = Atmospheres.color(fluid);
        return new Gas(2000, 400, new Vector3f(color >> 16 & 255, color >> 8 & 255, color & 255).mul(0.25F / 255), 0.05F, 1);
    }

    private static final class Client {
        private static void init() {
            NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> client = changed(true));
        }
    }
}
