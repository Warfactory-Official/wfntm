package com.wf.wfntm.ammo;

import com.wf.wflib.ammo.AmmoCatalogue;
import com.wf.wflib.ammo.api.Ammo;
import com.wf.wflib.ammo.api.AmmoVariant;
import com.wf.wflib.ammo.api.Calibre;
import com.wf.wflib.ammo.api.CalibreKind;
import com.wf.wflib.ammo.api.CaseMaterial;
import com.google.gson.JsonObject;
import com.wf.wfntm.balefire.NtmBalefire;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.gun.NtmGrapple;
import com.wf.wflib.ammo.api.Casing;
import com.wf.wflib.ammo.api.ProjectileLook;
import com.wf.wflib.round.api.ImpactTrigger;
import com.wf.wflib.damage.api.Core;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Pack-gun loads NTM has no cartridge bridge for ({@link NtmAmmo} covers the hbm ammo items): calibre
 * {@code wfntm:<cal>}, variant {@code wfntm:<cal>/<role>}. dpk = NTM base damage / muzzle KE. Energy shots: weightless,
 * no drop, flat 3000 m/s (NTM beams are instant). TODO: hbm items (capacitors, coil slugs, mini nukes, charge thrower
 * ammo) not converted to these cartridges.
 */
public final class NtmGunAmmo {
    private static final float ENERGY_SPEED = 3000f;
    private static final float ENERGY_KG = 0.001f;

    private NtmGunAmmo() {
    }

    static void register() {
        ResourceLocation energy = calibre("ntm_energy", "Energy charge", CalibreKind.RIFLE, 6f, 0.001f, CaseMaterial.NONE);
        energy(energy, "laser", "Laser", 25f, 0xFF3020);
        energy(energy, "laser_overcharge", "Laser (overcharge)", 37.5f, 0xFFA020);
        energy(energy, "laser_ir", "Laser (infrared)", 25f, 0x801010);
        energy(energy, "lacunae", "Lacunae laser", 12f, 0xFF3060);
        energy(energy, "tesla", "Tesla arc", 35f, 0x80C0FF);
        energy(energy, "arc", "Arc", 35f, 0xC080FF);
        energy(energy, "tau", "Tau", 25f, 0xFFC040, 0.02f, 2000f);
        energy(energy, "aberrator", "Aberration", 100f, 0x40FF80);

        ResourceLocation coil = calibre("coil", "Coilgun slug", CalibreKind.RIFLE, 12f, 0.05f, CaseMaterial.NONE);
        kinetic(coil, "tungsten", "Tungsten slug", 1500f, 0.05f, 12f, 35f, 4f, Core.TUNGSTEN, null, 0);
        kinetic(coil, "ferrouranium", "Ferrouranium slug", 1500f, 0.05f, 12f, 45f, 4f, Core.TUNGSTEN, null, 0);
        NtmAmmo.alias("ammo_standard_coil_tungsten", NtmAmmo.rl("coil/tungsten"));
        NtmAmmo.alias("ammo_standard_coil_ferrouranium", NtmAmmo.rl("coil/ferrouranium"));

        ResourceLocation nuke = calibre("ntm_nuke", "Mini nuke", CalibreKind.GRENADE, 150f, 12f, CaseMaterial.NONE);
        kinetic(nuke, "standard", "Mini nuke", 40f, 10f, 150f, 100f, 0f, Core.SOFT, mininuke(), 4f,
                b -> b.look(model("mini_nuke", 295f, 152f)));
        kinetic(nuke, "balefire", "Balefire mini nuke", 40f, 10f, 150f, 100f, 0f, Core.SOFT, NtmBalefire.WARHEAD, 4f,
                b -> b.look(model("balefire_nuke", 295f, 152f)));
        NtmAmmo.alias("ammo_standard_nuke_standard", NtmAmmo.rl("ntm_nuke/standard"));
        NtmAmmo.alias("ammo_standard_nuke_balefire", NtmAmmo.rl("ntm_nuke/balefire"));

        ResourceLocation folly = calibre("folly", "Folly shell", CalibreKind.TANK, 200f, 40f, CaseMaterial.BRASS);
        kinetic(folly, "sm", "Starmetal slug", 900f, 30f, 200f, 1000f, 20f, Core.TUNGSTEN, null, 0);
        kinetic(folly, "nuke", "Nuclear shell", 900f, 30f, 200f, 1000f, 0f, Core.SOFT, mininuke(), 8f);
        NtmAmmo.alias("ammo_secret_folly_sm", NtmAmmo.rl("folly/sm"));
        NtmAmmo.alias("ammo_secret_folly_nuke", NtmAmmo.rl("folly/nuke"));

        ResourceLocation ct = calibre("ct", "Charge thrower charge", CalibreKind.GRENADE, 60f, 2f, CaseMaterial.NONE);
        kinetic(ct, "hook", "Grappling hook", 60f, 1f, 60f, 10f, 0f, Core.SOFT, null, 0,
                b -> {
                    b.look(model("ct_hook", 342f, 227f));
                    for (ImpactTrigger on : new ImpactTrigger[]{ImpactTrigger.BLOCK, ImpactTrigger.HIT}) {
                        b.effect(new AmmoVariant.Effect(NtmGrapple.GRAPPLE, on, 1f, new JsonObject()));
                    }
                });
        kinetic(ct, "mortar", "Mortar charge", 60f, 1.5f, 60f, 10f, 0f, Core.SOFT, NtmAmmo.STANDARD, 2f,
                b -> b.look(model("ct_mortar", 430f, 117f)));
        kinetic(ct, "mortar_charge", "Heavy mortar charge", 60f, 2f, 60f, 10f, 0f, Core.SOFT, NtmAmmo.STANDARD, 4f,
                b -> b.look(model("ct_mortar", 430f, 117f)));
        NtmAmmo.alias("ammo_standard_ct_hook", NtmAmmo.rl("ct/hook"));
        NtmAmmo.alias("ammo_standard_ct_mortar", NtmAmmo.rl("ct/mortar"));
        NtmAmmo.alias("ammo_standard_ct_mortar_charge", NtmAmmo.rl("ct/mortar_charge"));

        ResourceLocation imfe = calibre("imfe", "IMFE", CalibreKind.GRENADE, 50f, 1.5f, CaseMaterial.NONE);
        kinetic(imfe, "canister", "canister", 60f, 1.5f, 50f, 10f, 0f, Core.SOFT, null, 0,
                b -> b.look(model("imfe_canister", 138f, 52f)));  // never flies: the ZOMG's cell (NtmCells)

        ResourceLocation p35 = calibre("35_800", ".35-800", CalibreKind.RIFLE, 9f, 0.04f, CaseMaterial.BRASS);
        kinetic(p35, "ball", ".35-800", 800f, 0.02f, 9f, 100f, 3f, Core.HARD, null, 0);
        NtmAmmo.alias("ammo_secret_p35_800", NtmAmmo.rl("35_800/ball"));
    }

    /** NTM's own model of the round (tools/obj_ammo_glb.py): drawn as the cartridge, the held round and the item of a caseless load. */
    private static ProjectileLook.Override model(String name, float lengthMm, float diameterMm) {
        return ProjectileLook.Override.NONE.withModel(
                ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "models/ammo/" + name + ".glb"), lengthMm, diameterMm);
    }

    private static ResourceLocation mininuke() {
        return ResourceLocation.fromNamespaceAndPath("wflib", "mininuke");
    }

    private static ResourceLocation calibre(String path, String name, CalibreKind kind, float bore, float kg,
                                            CaseMaterial mat) {
        ResourceLocation id = NtmAmmo.rl(path);
        Ammo.register(new Calibre(id, name, kind, bore, bore * 2, bore, bore, bore, bore * 3, bore * 2, mat,
                casing(kind, bore, mat), kg, Calibre.defaultStack(kind)), NtmAmmo.SOURCE);
        return id;
    }

    /** WFLib's default, but no case at all for caseless loads (WFLib gives every pistol / rifle one). */
    static Casing casing(CalibreKind kind, float bore, CaseMaterial mat) {
        return mat == CaseMaterial.NONE ? Casing.NONE : Calibre.defaultCasing(kind, bore, mat);
    }

    private static void energy(ResourceLocation cal, String role, String name, float ntmDamage, int rgb) {
        energy(cal, role, name, ntmDamage, rgb, ENERGY_KG, ENERGY_SPEED);
    }

    /**
     * {@code kg} / {@code speed} are the round's momentum for the gun's recoil (the beam itself is instant and the damage comes from
     * {@code ntmDamage}): a laser is weightless, the tau cannon kicks like a 20 g slug at 2000 m/s (40 N s, a .50 BMG's).
     */
    private static void energy(ResourceLocation cal, String role, String name, float ntmDamage, int rgb, float kg, float speed) {
        Ammo.register(AmmoVariant.builder(NtmAmmo.rl(cal.getPath() + "/" + role), cal, name)
                .flight(speed, kg, 0f).gravity(0f).damagePerKJ(ntmDamage / ke(ENERGY_SPEED, ENERGY_KG))
                .blockPen(0).build(), NtmAmmo.SOURCE);
        NtmAmmo.BEAMS.put(NtmAmmo.rl(cal.getPath() + "/" + role), rgb);
    }

    private static void kinetic(ResourceLocation cal, String role, String name, float speed, float kg, float bore,
                                float ntmDamage, float blockPen, Core core, @Nullable ResourceLocation warhead,
                                float size) {
        kinetic(cal, role, name, speed, kg, bore, ntmDamage, blockPen, core, warhead, size, b -> {
        });
    }

    private static void kinetic(ResourceLocation cal, String role, String name, float speed, float kg, float bore,
                                float ntmDamage, float blockPen, Core core, @Nullable ResourceLocation warhead,
                                float size, java.util.function.Consumer<AmmoVariant.Builder> more) {
        AmmoVariant.Builder b = AmmoVariant.builder(NtmAmmo.rl(cal.getPath() + "/" + role), cal, name)
                .flight(speed, kg, AmmoCatalogue.quadDrag(bore, kg * 1000, 0.3f))
                .damagePerKJ(ntmDamage / ke(speed, kg)).blockPen(blockPen).core(core);
        if (warhead != null) {
            b.explosive(warhead, size);
        }
        more.accept(b);
        Ammo.register(b.build(), NtmAmmo.SOURCE);
    }

    private static float ke(float speed, float kg) {
        return (float) (0.5 * kg * speed * speed / 1000.0);
    }
}
