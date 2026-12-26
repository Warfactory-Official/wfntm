package com.wf.wfntm.ammo;

import com.hbm.items.weapon.sedna.BulletConfig;
import com.hbm.items.weapon.sedna.BulletConfigs;
import com.hbm.entity.logic.EntityC130;
import com.hbm.items.weapon.sedna.factory.GunFactory;
import com.google.gson.JsonParser;
import com.wf.wflib.ammo.AmmoCatalogue;
import com.wf.wflib.ammo.api.Ammo;
import com.wf.wflib.ammo.api.AmmoItems;
import com.wf.wflib.ammo.api.AmmoVariant;
import com.wf.wflib.ammo.api.Calibre;
import com.wf.wflib.ammo.api.CalibreKind;
import com.wf.wflib.ammo.api.CartridgeLook;
import com.wf.wflib.ammo.api.ProjectileLook;
import com.wf.wflib.ammo.api.CaseMaterial;
import com.wf.wflib.ammo.api.Casing;
import com.wf.wflib.core.api.WFLibContent;
import com.wf.wflib.damage.api.Core;
import com.wf.wflib.round.api.ImpactEffects;
import com.wf.wflib.round.api.ImpactTrigger;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.convert.NtmConversions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import org.jetbrains.annotations.Nullable;

/**
 * NTM cartridges -> WFLib variants {@code wfntm:<calibre path>/<role>}; hbm ammo stacks -> WFLib cartridges
 * ({@link NtmConversions}); NTM guns accept the cartridge of their config's variant ({@code BulletConfig.ammoTest}).
 * <ul>
 * <li>Flight: WFLib's real load of the calibre ({@link Cal#base}); own calibres: NTM flight (200 m/s, flares 40 m/s).</li>
 * <li>NTM modifiers: {@code damagePerKJ x damageMult} (pellets: x total / count, scaled to the base pellet count),
 * pierce = NTM DT / DR negation, headshot x NTM / 1.25 (NTM default), pellet pattern = 2
 * sigma of NTM spread. Ricochet: WFLib's (NTM caps / skip angles dropped).</li>
 * <li>Pen + core: the base load's; {@link #PENETRATORS} roles: WFLib {@code ap} load of the calibre when it has one,
 * DU / starmetal core {@link Core#TUNGSTEN}.</li>
 * <li>NTM {@code onImpact} / {@code onUpdate} -> WFLib warheads / impact effects; NTM-only content:
 * {@link NtmRoundEffects}. Blast size = NTM range x {@link #BLAST_PER_RANGE}; NTM blast damage, arming guards,
 * phosphorus / NTM fire status (-> {@code ignite}) dropped.</li>
 * </ul>
 */
public final class NtmAmmo {
    static final String SOURCE = WfNtm.MOD_ID;
    /** WFLib 40x46 HE size 2 = NTM 40 mm HE range 5. */
    static final float BLAST_PER_RANGE = 0.4f;
    static final ResourceLocation STANDARD = wflib("standard");
    static final ResourceLocation PHOSPHORUS_556 = rl("5.56x45/phosphorus");
    static final Set<String> PENETRATORS = Set.of("ap", "du", "sm", "black");
    static final Set<String> TUNGSTEN_ROLES = Set.of("du", "sm");
    static final int TIP_BLACK = 0x1A1A1A;
    static final int TIP_DU = 0x5CCD41;
    static final int TIP_HE = 0xD8CA00;
    static final int TIP_EXPRESS = 0x9E082E;
    static final int TIP_INC = 0xB22222;

    /** NTM calibre -> WFLib calibre; {@code own} => registered here with its own base load. */
    enum Cal {
        STONE(null, "stone/stone"),
        M357("9x33r", "ball"),
        M44("10.9x33r", "ball"),
        P22(null, "22lr/sp"),
        P9("9x19", "ball"),
        P45("11.43x23", "ball"),
        R556("5.56x45", "ball"),
        R762("7.62x51", "ball"),
        BMG50("12.7x99", "ball"),
        B75(null, "75_bolt/b75"),
        G12("12ga", "buck"),
        G10(null, "10ga/g10"),
        G26(null, "26mm_flare/flare"),
        G40("40x46", "he"),
        S240(null, "240mm/base"),
        A406(null, "406mm/base"),
        /** NTM sedna rocket: motor -> muzzle speed (NTM accelerates to 7 b/t), no gravity. */
        R84(null, "ntm_rocket/base"),
        H227(null, "227mm/base"),
        /** NTM capacitor: one per laser / tesla / lacunae shot, weightless beam. */
        CAP(null, "capacitor/base");

        @Nullable
        final String wflib;
        final String baseRole;

        Cal(@Nullable String wflib, String baseRole) {
            this.wflib = wflib;
            this.baseRole = baseRole;
        }

        ResourceLocation id() {
            return wflib != null ? ResourceLocation.fromNamespaceAndPath("wflib", wflib) : rl(baseRole.substring(0,
                    baseRole.indexOf('/')));
        }

        AmmoVariant base() {
            return wflib != null ? Ammo.catalogueVariant(ResourceLocation.fromNamespaceAndPath("wflib",
                    wflib + "/" + baseRole)) : OWN_BASE.get(this);
        }
    }

    /** One NTM cartridge item. {@code dmg}: NTM damageMult, pellets: x count (total). */
    static final class Load {
        final String config;
        final String item;
        final Cal cal;
        final String role;
        final String name;
        @Nullable
        String base;
        float dmg = 1;
        float dt;
        float dr;
        float head = 1.25f;
        boolean blackPowder;
        int pellets = 1;
        float spread;
        int tip = AmmoVariant.NONE;
        final List<AmmoVariant.Effect> effects = new ArrayList<>();
        @Nullable
        ResourceLocation warhead;
        float warheadSize;
        /** Beam colour, -1 = a ballistic round. */
        int beam = -1;

        Load(String config, String item, Cal cal, String role, String name) {
            this.config = config;
            this.item = item;
            this.cal = cal;
            this.role = role;
            this.name = name;
        }

        ResourceLocation id() {
            return rl(cal.id().getPath() + "/" + role);
        }

        Load dmg(float v) { dmg = v; return this; }
        Load pierce(float t, float r) { dt = t; dr = r; return this; }
        Load head(float v) { head = v; return this; }
        Load bp() { blackPowder = true; return this; }
        Load pellets(int n, float sigma) { pellets = n; spread = sigma; return this; }
        Load tip(int rgb) { tip = rgb; return this; }
        Load fx(ResourceLocation effect, ImpactTrigger on, String params) {
            effects.add(new AmmoVariant.Effect(effect, on, 1f, JsonParser.parseString(params).getAsJsonObject()));
            return this;
        }
        /** NTM standard / tiny explode: no block damage, hit + block. */
        Load blast(float ntmRange) {
            String p = "{\"warhead\": \"" + STANDARD + "\", \"size\": " + ntmRange * BLAST_PER_RANGE
                    + ", \"breaksBlocks\": false}";
            return fx(ImpactEffects.EXPLODE, ImpactTrigger.HIT, p).fx(ImpactEffects.EXPLODE, ImpactTrigger.BLOCK, p);
        }
        Load warhead(ResourceLocation w, float ntmRange) {
            warhead = w;
            warheadSize = ntmRange * BLAST_PER_RANGE;
            return this;
        }
        Load ignite(float seconds) {
            return fx(ImpactEffects.IGNITE, ImpactTrigger.HIT, "{\"seconds\": " + seconds + "}");
        }
        Load drop(String entity, @Nullable String sound) {
            String p = "{\"entity\": \"hbm:" + entity + "\""
                    + (sound == null ? "" : ", \"sound\": \"hbm:" + sound + "\"") + "}";
            return fx(NtmRoundEffects.DROP_FROM_SKY, ImpactTrigger.HIT, p)
                    .fx(NtmRoundEffects.DROP_FROM_SKY, ImpactTrigger.BLOCK, p);
        }
        Load base(String wflibRole) { base = wflibRole; return this; }
        Load beam(int rgb) { beam = rgb; return this; }
    }

    static final List<Load> LOADS = new ArrayList<>();
    static final Map<Cal, AmmoVariant> OWN_BASE = new HashMap<>();
    /** Energy rounds -> beam colour: the client draws the whole beam, so none has a WFLib tracer. */
    static final Map<ResourceLocation, Integer> BEAMS = new LinkedHashMap<>();
    private static final Map<ResourceLocation, Load> BY_VARIANT = new LinkedHashMap<>();
    /** hbm ammo item path -> variant of a pack gun's own calibre ({@link NtmGunAmmo}): the NTM item converts like any other. */
    private static final Map<String, ResourceLocation> ALIASES = new LinkedHashMap<>();
    @Nullable
    private static Map<Item, ResourceLocation> byItem;

    private NtmAmmo() {
    }

    public static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path);
    }

    private static ResourceLocation wflib(String path) {
        return ResourceLocation.fromNamespaceAndPath("wflib", path);
    }

    private static Load std(String config, Cal cal, String role, String name) {
        Load l = new Load(config, "ammo_standard_" + config, cal, role, name);
        LOADS.add(l);
        return l;
    }

    private static Load secret(String config, String item, Cal cal, String role, String name) {
        Load l = new Load(config, "ammo_secret_" + item, cal, role, name);
        LOADS.add(l);
        return l;
    }

    /** Turret-fed: the config's own item name. */
    private static Load turret(String config, String item, Cal cal, String role, String name) {
        Load l = new Load(config, item, cal, role, name);
        LOADS.add(l);
        return l;
    }

    private static void quartet(String prefix, Cal cal, float fmjDt, float apDt) {
        std(prefix + "_sp", cal, "sp", "Soft point (NTM)");
        std(prefix + "_fmj", cal, "fmj", "FMJ (NTM)").dmg(0.8f).pierce(fmjDt, 0.1f);
        std(prefix + "_jhp", cal, "jhp", "JHP (NTM)").dmg(1.5f).head(1.5f).pierce(0, -0.25f);
        std(prefix + "_ap", cal, "ap", "AP (NTM)").dmg(1.25f).pierce(apDt, 0.15f).tip(TIP_BLACK);
    }

    static {
        std("stone", Cal.STONE, "stone", "Stone ball").bp().head(1f);
        std("stone_ap", Cal.STONE, "flint", "Flint ball").bp().head(1f).dmg(1.5f);
        std("stone_iron", Cal.STONE, "iron", "Iron ball").bp().head(1f).dmg(1.5f);
        std("stone_shot", Cal.STONE, "shot", "Shot").bp().head(1f).pellets(6, 0.1f);

        std("m357_bp", Cal.M357, "bp", "Black powder (NTM)").dmg(0.75f).bp();
        quartet("m357", Cal.M357, 2, 5);
        std("m357_express", Cal.M357, "express", "Express (NTM)").dmg(1.5f).pierce(2, 0.1f)
                .tip(TIP_EXPRESS);
        std("m44_bp", Cal.M44, "bp", "Black powder (NTM)").dmg(0.75f).bp();
        quartet("m44", Cal.M44, 3, 7.5f);
        std("m44_express", Cal.M44, "express", "Express (NTM)").dmg(1.5f).pierce(3, 0.1f)
                .tip(TIP_EXPRESS);
        secret("m44_equestrian_pip", "m44_equestrian", Cal.M44, "equestrian", "Equestrian").dmg(0).drop("boxcar", "alarm.train_horn");

        quartet("p22", Cal.P22, 1, 2.5f);
        quartet("p9", Cal.P9, 2, 5);
        quartet("p45", Cal.P45, 2, 5);
        std("p45_du", Cal.P45, "du", "DU (NTM)").dmg(2.5f).pierce(15, 0.25f).tip(TIP_DU);
        quartet("r556", Cal.R556, 4, 10);
        quartet("r762", Cal.R762, 5, 12.5f);
        std("r762_du", Cal.R762, "du", "DU (NTM)").dmg(1.5f).pierce(15, 0.25f).tip(TIP_DU);
        std("r762_he", Cal.R762, "he", "HE (NTM)").dmg(1.75f).blast(1.5f).tip(TIP_HE);
        quartet("bmg50", Cal.BMG50, 7, 17.5f);
        std("bmg50_du", Cal.BMG50, "du", "DU (NTM)").dmg(1.5f).pierce(21, 0.25f).tip(TIP_DU);
        std("bmg50_he", Cal.BMG50, "he", "HE (NTM)").dmg(1.75f).blast(2f).tip(TIP_HE);
        std("bmg50_sm", Cal.BMG50, "sm", "Starmetal (NTM)").dmg(2.5f).pierce(30, 0.35f)
                .tip(TIP_EXPRESS);
        secret("bmg50_black", "bmg50_black", Cal.BMG50, "black", "Black lightning").dmg(1.5f).head(3f)
                .pierce(30, 0.35f).tip(TIP_BLACK);
        secret("bmg50_equestrian", "bmg50_equestrian", Cal.BMG50, "equestrian", "Equestrian").dmg(0).drop("falling_building", null);

        std("b75", Cal.B75, "b75", "Bolt").blast(2f);
        std("b75_inc", Cal.B75, "inc", "Incendiary bolt").dmg(0.8f).pierce(0, 0.1f).ignite(15).tip(TIP_INC);
        std("b75_exp", Cal.B75, "exp", "Explosive bolt").dmg(1.5f).pierce(0, -0.25f).blast(5f).tip(TIP_HE);

        float buck = 0.035f;
        float magnum = 0.015f;
        std("g12_bp", Cal.G12, "bp", "Black powder buck (NTM)").bp().pellets(8, buck).dmg(0.75f);
        std("g12_bp_magnum", Cal.G12, "bp_magnum", "Black powder magnum (NTM)").bp().pellets(4, buck).dmg(0.75f);
        std("g12_bp_slug", Cal.G12, "bp_slug", "Black powder slug (NTM)").bp().base("slug").dmg(0.75f);
        std("g12", Cal.G12, "buck", "Buckshot (NTM)").pellets(8, buck).pierce(2, 0);
        std("g12_slug", Cal.G12, "slug", "Slug (NTM)").base("slug").head(1.5f).pierce(4, 0.15f);
        std("g12_flechette", Cal.G12, "flechette", "Flechette (NTM)").pellets(8, 0.025f).pierce(5, 0.2f);
        std("g12_magnum", Cal.G12, "magnum", "Magnum buck (NTM)").pellets(4, magnum).dmg(2f).pierce(4, 0);
        std("g12_explosive", Cal.G12, "explosive", "Explosive slug (NTM)").base("slug").dmg(2.5f).blast(2f)
                .tip(TIP_HE);
        std("g12_phosphorus", Cal.G12, "phosphorus", "Phosphorus buck (NTM)").pellets(8, magnum).ignite(15)
                .tip(TIP_INC);
        std("g12_anthrax", Cal.G12, "anthrax", "Anthrax buck (NTM)").pellets(8, magnum).dmg(0.5f)
                .fx(NtmRoundEffects.ANTHRAX, ImpactTrigger.HIT, "{}")
                .tip(TIP_DU);
        secret("g12_equestrian_bj", "g12_equestrian", Cal.G12, "equestrian", "Equestrian").base("slug").dmg(0)
                .drop("duchessgambit", "weapon.boat");

        std("g10", Cal.G10, "g10", "Buckshot").pellets(10, buck).pierce(5, 0);
        std("g10_shrapnel", Cal.G10, "shrapnel", "Shrapnel").pellets(10, buck).pierce(5, 0);
        std("g10_du", Cal.G10, "du", "DU buckshot").pellets(10, buck).dmg(2.5f).pierce(10, 0.2f)
                .tip(TIP_DU);
        std("g10_slug", Cal.G10, "slug", "Slug").base("slug").pierce(10, 0.1f);
        std("g10_explosive", Cal.G10, "explosive", "Explosive buckshot").pellets(10, buck).dmg(2.5f).blast(1.5f)
                .tip(TIP_HE);

        std("g26_flare", Cal.G26, "flare", "Flare").ignite(10);
        std("g26_flare_supply", Cal.G26, "supply", "Supply drop flare").ignite(10)
                .fx(NtmRoundEffects.c130(EntityC130.C130PayloadType.SUPPLIES), ImpactTrigger.FLIGHT, "{}");
        std("g26_flare_weapon", Cal.G26, "weapon", "Weapon drop flare").ignite(10)
                .fx(NtmRoundEffects.c130(EntityC130.C130PayloadType.WEAPONS), ImpactTrigger.FLIGHT, "{}");

        std("g40_he", Cal.G40, "he", "HE (NTM)").warhead(STANDARD, 5f).tip(TIP_HE);
        std("g40_heat", Cal.G40, "heat", "HEAT (NTM)").dmg(0.5f).warhead(wflib("shaped_charge"), 3.5f).tip(TIP_BLACK);
        std("g40_demo", Cal.G40, "demo", "Demolition (NTM)").dmg(0.75f).warhead(STANDARD, 5f).tip(TIP_EXPRESS);
        std("g40_inc", Cal.G40, "inc", "Incendiary (NTM)").dmg(0.75f).warhead(wflib("fire"), 3f).tip(TIP_INC);
        std("g40_phosphorus", Cal.G40, "phosphorus", "Phosphorus (NTM)").dmg(0.75f).warhead(wflib("fire"), 3f).tip(TIP_INC);

        // Jeremy
        turret("shell_normal", "ammo_shell", Cal.S240, "normal", "240mm HE").blast(10f).tip(TIP_HE);
        turret("shell_explosive", "ammo_shell_explosive", Cal.S240, "explosive", "240mm HE (demolition)").dmg(1.5f)
                .warhead(STANDARD, 10f).tip(TIP_EXPRESS);
        turret("shell_ap", "ammo_shell_apfsds_t", Cal.S240, "ap", "240mm APFSDS-T").dmg(2f).tip(TIP_BLACK);
        turret("shell_du", "ammo_shell_apfsds_du", Cal.S240, "du", "240mm APFSDS-DU").dmg(2.5f).tip(TIP_DU);
        turret("shell_w9", "ammo_shell_w9", Cal.S240, "w9", "240mm W9").dmg(2.5f).warhead(wflib("mininuke"), 10f);

        // Richard (and every NTM rocket launcher: shared items)
        std("rocket_he", Cal.R84, "he", "HE rocket (NTM)").warhead(STANDARD, 5f).tip(TIP_HE);
        std("rocket_heat", Cal.R84, "heat", "HEAT rocket (NTM)").dmg(0.5f).warhead(wflib("shaped_charge"), 3.5f)
                .tip(TIP_BLACK);
        std("rocket_demo", Cal.R84, "demo", "Demolition rocket (NTM)").dmg(0.75f).warhead(STANDARD, 5f).tip(TIP_EXPRESS);
        std("rocket_inc", Cal.R84, "inc", "Incendiary rocket (NTM)").dmg(0.75f).warhead(wflib("fire"), 3f).tip(TIP_INC);
        std("rocket_phosphorus", Cal.R84, "phosphorus", "Phosphorus rocket (NTM)").dmg(0.75f).warhead(wflib("fire"), 3f)
                .tip(TIP_INC);

        LOADS.stream().filter(l -> l.cal == Cal.R84).forEach(l -> l.fx(NtmRoundEffects.STEER, ImpactTrigger.FLIGHT, "{}"));

        // capacitors: every laser and the lacunae (NTM shares the items; configs: the laser's); the tesla cannon: gun.NtmTesla
        turret("energy_las", "ammo_standard_capacitor", Cal.CAP, "standard", "Capacitor").beam(0xFF3020);
        turret("energy_las_overcharge", "ammo_standard_capacitor_overcharge", Cal.CAP, "overcharge",
                "Capacitor (overcharge)").beam(0xFFA020);
        turret("energy_las_ir", "ammo_standard_capacitor_ir", Cal.CAP, "ir", "Capacitor (low wavelength)")
                .beam(0x801010);
    }

    public static void init(IEventBus modBus) {
        NtmRoundEffects.register();
        defineOwn();
        NtmGunAmmo.register();
        List<String> catalogue = new ArrayList<>();
        for (Cal c : Cal.values()) {
            if (c.wflib != null) {
                catalogue.add(c.wflib);
            }
        }
        WFLibContent.calibres(SOURCE, catalogue.toArray(String[]::new));
        for (Load l : LOADS) {
            AmmoVariant v = variant(l);
            Ammo.register(v, SOURCE);
            BY_VARIANT.put(v.id(), l);
        }
        Load phosphorus = new Load("r556_sp", "ammo_standard_r556_sp", Cal.R556, "phosphorus", "Phosphorus")
                .tip(TIP_INC).fx(NtmRoundEffects.PHOSPHORUS, ImpactTrigger.HIT, "{}");
        Ammo.register(variant(phosphorus), SOURCE);
        NtmConversions.register(NtmAmmo::convert);
        NtmShells.init();
        NtmRockets.init();
        modBus.addListener((FMLCommonSetupEvent e) -> e.enqueueWork(NtmAmmo::acceptCartridges));
        modBus.addListener(NtmAmmo::onTabs);
    }

    /** NTM config id of a wfntm variant, null = not ours. */
    @Nullable
    public static ResourceLocation config(ResourceLocation variant) {
        Load l = BY_VARIANT.get(variant);
        return l == null ? null : ResourceLocation.fromNamespaceAndPath("hbm", l.config);
    }

    /** Variants owed NTM's black powder discharge. */
    public static List<ResourceLocation> blackPowder() {
        return BY_VARIANT.values().stream().filter(l -> l.blackPowder).map(Load::id).toList();
    }

    public static Map<ResourceLocation, ResourceLocation> configs() {
        Map<ResourceLocation, ResourceLocation> out = new LinkedHashMap<>();
        BY_VARIANT.keySet().forEach(v -> out.put(v, config(v)));
        return out;
    }

    /** Energy rounds -> beam colour. */
    public static Map<ResourceLocation, Integer> beams() {
        return BEAMS;
    }

    /** Bullets and pellets -> the colour NTM glows them in (its light end, {@code TracerRegistry}). */
    public static Map<ResourceLocation, Integer> tracers() {
        Map<ResourceLocation, Integer> out = new LinkedHashMap<>();
        BY_VARIANT.forEach((id, l) -> {
            switch (l.cal) {
                case STONE, M357, M44, P22, P9, P45, R556, R762, BMG50, G12, G10 -> out.put(id, switch (l.role) {
                    case "ap" -> 0xFF8A30;
                    case "du", "anthrax" -> 0x8CF060;
                    case "express", "explosive" -> 0xFF5A48;
                    case "he" -> 0xFFE860;
                    case "sm" -> 0x70C8FF;
                    case "black" -> 0xB030A0;
                    case "equestrian" -> 0xFF7FED;
                    case "phosphorus" -> 0xFFB060;
                    default -> 0xFFD080;
                });
                default -> { }
            }
        });
        return out;
    }

    /** Rockets every launcher shares. */
    public static List<ResourceLocation> rockets() {
        return BY_VARIANT.values().stream().filter(l -> l.cal == Cal.R84).map(Load::id).toList();
    }

    private static void own(Cal cal, String name, CalibreKind kind, float bullet, float caseLen, float caseD,
                            float rim, float oal, float projLen, CaseMaterial mat, float cartGrams, float speed,
                            float grams, float cd, float dpk) {
        ResourceLocation id = cal.id();
        Ammo.register(new Calibre(id, name, kind, bullet, caseLen, caseD, caseD, rim, oal, projLen, mat,
                Calibre.defaultCasing(kind, bullet, mat), cartGrams / 1000f, Calibre.defaultStack(kind)), SOURCE);
        double joules = 0.5 * grams / 1000.0 * speed * speed;
        float pen = Math.round(31.58 * Math.pow(joules / 1000.0 / bullet, 0.8517) * 2) / 2f;
        OWN_BASE.put(cal, AmmoVariant.builder(rl(cal.baseRole), id, "base").flight(speed, grams / 1000f,
                AmmoCatalogue.quadDrag(bullet, grams, cd)).damagePerKJ(dpk).blockPen(pen).build());
    }

    /** .22 LR: CCI Mini-Mag 40 gr at 1235 fps. 10 ga: 00 buck pellet / 1.75 oz slug. Fictional: NTM flight. */
    /** Shell: no block pen (NTM shells burst on contact); dpk = NTM base damage / muzzle KE. */
    private static void shell(Cal cal, String name, float bore, float speed, float kg, float ntmDamage) {
        ResourceLocation id = cal.id();
        Ammo.register(new Calibre(id, name, CalibreKind.TANK, bore, bore * 4, bore * 1.05f, bore * 1.05f, bore * 1.1f,
                bore * 8, bore * 4, CaseMaterial.BRASS, Calibre.defaultCasing(CalibreKind.TANK, bore, CaseMaterial.BRASS),
                kg * 1.3f, Calibre.defaultStack(CalibreKind.TANK)), SOURCE);
        double kj = 0.5 * kg * speed * speed / 1000.0;
        OWN_BASE.put(cal, AmmoVariant.builder(rl(cal.baseRole), id, "base").flight(speed, kg,
                AmmoCatalogue.quadDrag(bore, kg * 1000, 0.3f)).damagePerKJ((float) (ntmDamage / kj)).blockPen(0).build());
    }


    /** NTM rocket body: no block pen (warhead does the work). */
    private static void rocket(Cal cal, String name, float bore, float speed, float kg, float gravity, float ntmDamage) {
        ResourceLocation id = cal.id();
        Ammo.register(new Calibre(id, name, CalibreKind.ROCKET, bore, bore * 10, bore, bore, bore, bore * 12, bore * 10,
                CaseMaterial.ALUMINIUM, Calibre.defaultCasing(CalibreKind.ROCKET, bore, CaseMaterial.ALUMINIUM), kg,
                Calibre.defaultStack(CalibreKind.ROCKET)), SOURCE);
        double kj = 0.5 * kg * speed * speed / 1000.0;
        OWN_BASE.put(cal, AmmoVariant.builder(rl(cal.baseRole), id, "base").flight(speed, kg,
                        AmmoCatalogue.quadDrag(bore, kg * 1000, 0.3f)).gravity(gravity)
                .damagePerKJ((float) (ntmDamage / kj)).blockPen(0).build());
    }

    private static void defineOwn() {
        rocket(Cal.R84, "NTM rocket", 84f, 140f, 3.5f, 0f, 30f);
        // NTM HIMARS rocket 25 b/t; GMLRS 227 mm, 300 kg
        rocket(Cal.H227, "227mm rocket", 227f, 500f, 300f,
                Ammo.catalogueVariant(wflib("12.7x99/ball")).gravity(), 50f);
        // M1 240 mm howitzer 160 kg at 701 m/s; Mk 8 16" HC 862 kg at 762 m/s
        shell(Cal.S240, "240mm shell", 240f, 701f, 160f, 50f);
        shell(Cal.A406, "16 inch shell", 406f, 762f, 862f, 50f);
        float pistolDpk = Ammo.catalogueVariant(ResourceLocation.fromNamespaceAndPath("wflib", "5.6x27r/ball"))
                .damagePerKJ();
        own(Cal.STONE, "Pepperbox ball", CalibreKind.PISTOL, 11f, 1f, 11f, 11f, 11f, 11f, CaseMaterial.NONE, 6f, 200f,
                3f, 0.47f, 12.5f);
        own(Cal.P22, ".22 Long Rifle", CalibreKind.PISTOL, 5.7f, 15.6f, 5.7f, 7f, 25.4f, 10f, CaseMaterial.BRASS,
                3.3f, 376f, 2.6f, 0.25f, pistolDpk);
        own(Cal.B75, ".75 bolt", CalibreKind.RIFLE, 19f, 30f, 20f, 20f, 60f, 35f, CaseMaterial.BRASS, 80f, 200f,
                50f, 0.3f, 7f);
        own(Cal.G10, "10 gauge", CalibreKind.SHOTSHELL, 19.7f, 89f, 21.2f, 23.6f, 89f, 20f, CaseMaterial.POLYMER,
                60f, 370f, 3.5f, 0.47f, 27.75f);
        // NTM beam: instant (flat 3000 m/s, weightless), base laser damage 25
        Ammo.register(new Calibre(Cal.CAP.id(), "Capacitor", CalibreKind.RIFLE, 6f, 12f, 6f, 6f, 6f, 18f, 12f,
                CaseMaterial.NONE, Casing.NONE, 0.05f,
                Calibre.defaultStack(CalibreKind.RIFLE)), SOURCE);
        OWN_BASE.put(Cal.CAP, AmmoVariant.builder(rl(Cal.CAP.baseRole), Cal.CAP.id(), "base").flight(3000f, 0.001f, 0f)
                .gravity(0f).damagePerKJ((float) (25 / (0.5 * 0.001 * 3000 * 3000 / 1000.0))).blockPen(0).build());
        own(Cal.G26, "26.5mm flare", CalibreKind.GRENADE, 26.5f, 60f, 27f, 29f, 110f, 50f, CaseMaterial.ALUMINIUM,
                120f, 40f, 50f, 0.8f, 5f);
    }

    private static AmmoVariant variant(Load l) {
        AmmoVariant ball = l.base != null ? slug(l) : l.cal.base();
        AmmoVariant base = penetrator(l, ball);
        AmmoVariant.Builder b = AmmoVariant.builder(l.id(), l.cal.id(), l.name)
                .flight(base.speed(), base.projectileMassKg(), base.quadraticDrag()).drag(base.drag())
                .gravity(l.cal == Cal.G26 ? 6f : base.gravity())
                .damagePerKJ(ball.damagePerKJ() * l.dmg * ball.pellets() / l.pellets)
                .pellets(l.pellets).blockPen(base.blockPen())
                .core(TUNGSTEN_ROLES.contains(l.role) ? Core.TUNGSTEN : base.core())
                .tip(l.tip);
        if (l.cal != Cal.G40 || l.warhead != null && l.warhead.getPath().equals("shaped_charge")) {
            b.armorPen(base.armorPenMm());
        }
        if (l.warhead != null) {
            b.explosive(l.warhead, l.warheadSize);
        }
        if (l.pellets > 1) {
            b.pattern((float) Math.toDegrees(2 * l.spread));
        }
        if (l.dt != 0 || l.dr != 0) {
            b.pierce(l.dt, l.dr);
        }
        if (l.head != 1.25f) {
            b.headshot(l.head / 1.25f);
        }
        if (l.cal == Cal.G40) {
            b.look(switch (l.role) {
                case "heat" -> grenade(ProjectileLook.Shape.FUZED, 0x2E3033, l.tip);
                case "demo" -> grenade(ProjectileLook.Shape.GRENADE, 0x9A8A5C, l.tip);
                case "inc" -> grenade(ProjectileLook.Shape.CANISTER, 0x4B5320, l.tip);
                case "phosphorus" -> grenade(ProjectileLook.Shape.CANISTER, 0xB9BDC2, l.tip);
                default -> grenade(ProjectileLook.Shape.GRENADE, 0x4B5320, 0xB9BDC2);
            });
        }
        if (l.cal == Cal.G26) {
            b.light(32).look(ProjectileLook.Override.NONE.withShape(ProjectileLook.Shape.CANISTER, null, null));
            // the flare shell as NTM's item draws it: its colour on the body and cap (red flare, blue supply, green weapon drop)
            int body = switch (l.role) {
                case "supply" -> 0x1E4FE2;
                case "weapon" -> 0x278400;
                default -> 0xB52B2B;
            };
            b.tip(body).cartridge(CartridgeLook.Override.NONE.withCase(body).withHead(0x70737A).withJacket(body).withTip(body).withBand(0xE8E8E8));
        }
        if (l.beam >= 0) {
            BEAMS.put(l.id(), l.beam);
        }
        l.effects.forEach(b::effect);
        return b.build();
    }

    private static ProjectileLook.Override grenade(ProjectileLook.Shape shape, int body, int band) {
        return ProjectileLook.Override.NONE.withShape(shape, null, null).withBody(body).withBand(band);
    }

    /** {@link #PENETRATORS} role: the calibre's WFLib {@code ap} load, else {@code ball}. */
    private static AmmoVariant penetrator(Load l, AmmoVariant ball) {
        if (!PENETRATORS.contains(l.role) || l.cal.wflib == null || l.pellets > 1) {
            return ball;
        }
        AmmoVariant ap = Ammo.catalogueVariant(ResourceLocation.fromNamespaceAndPath("wflib", l.cal.wflib + "/ap"));
        return ap != null ? ap : ball;
    }

    /** Slug base: WFLib 12 ga slug; 10 ga slug 49.6 g at 390 m/s. */
    private static AmmoVariant slug(Load l) {
        AmmoVariant slug = Ammo.catalogueVariant(ResourceLocation.fromNamespaceAndPath("wflib", "12ga/" + l.base));
        if (l.cal == Cal.G12) {
            return slug;
        }
        return AmmoVariant.builder(rl("10ga/slug_base"), l.cal.id(), "base")
                .flight(390, 0.0496f, AmmoCatalogue.quadDrag(19.7f, 49.6f, 0.5f)).damagePerKJ(slug.damagePerKJ())
                .blockPen(slug.blockPen()).build();
    }

    @Nullable
    private static ItemStack convert(ItemStack stack) {
        ResourceLocation v = itemVariants().get(stack.getItem());
        return v == null ? null : AmmoItems.stack(v, stack.getCount());
    }

    /** The hbm item {@code hbm:<item>} stands for {@code variant}; call before the first {@link #itemVariants}. */
    static void alias(String item, ResourceLocation variant) {
        ALIASES.put(item, variant);
    }

    /** hbm ammo item -> variant. */
    public static Map<Item, ResourceLocation> itemVariants() {
        Map<Item, ResourceLocation> m = byItem;
        if (m == null) {
            m = new HashMap<>();
            for (Load l : LOADS) {
                Item item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("hbm", l.item));
                if (item == Items.AIR) {
                    throw new IllegalStateException("NTM ammo item hbm:" + l.item + " missing");
                }
                m.put(item, l.id());
            }
            for (Map.Entry<String, ResourceLocation> a : ALIASES.entrySet()) {
                Item item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("hbm", a.getKey()));
                if (item == Items.AIR) {
                    throw new IllegalStateException("NTM ammo item hbm:" + a.getKey() + " missing");
                }
                m.put(item, a.getValue());
            }
            byItem = m;
        }
        return m;
    }

    /** Every NTM config whose item has a variant also takes that variant's cartridge. */
    private static void acceptCartridges() {
        GunFactory.init();
        Map<Item, ResourceLocation> items = itemVariants();
        for (BulletConfig c : BulletConfigs.all()) {
            Item hbm = c.ammoItem();
            ResourceLocation v = hbm == null ? null : items.get(hbm);
            if (v == null) {
                continue;
            }
            Item cartridge = AmmoItems.item(Ammo.variant(v).calibre());
            c.setAmmoTest(s -> s.getItem() == hbm || s.getItem() == cartridge && v.equals(AmmoItems.variantOf(s).id()));
        }
    }

    /** hbm ammo -> its cartridge in the same tab slot (WFLib tab lists {@code wflib:} variants only). */
    private static void onTabs(BuildCreativeModeTabContentsEvent e) {
        for (Map.Entry<Item, ResourceLocation> entry : itemVariants().entrySet()) {
            ItemStack stack = new ItemStack(entry.getKey());
            if (e.getParentEntries().contains(stack) || e.getSearchEntries().contains(stack)) {
                e.insertAfter(stack, AmmoItems.stack(entry.getValue(), 1), CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
                if (entry.getValue().equals(rl("5.56x45/sp"))) {
                    e.insertAfter(stack, AmmoItems.stack(PHOSPHORUS_556, 1), CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
                }
                e.remove(stack, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
            }
        }
    }
}
