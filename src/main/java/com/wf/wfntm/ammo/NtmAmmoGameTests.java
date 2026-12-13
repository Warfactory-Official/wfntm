package com.wf.wfntm.ammo;

import com.hbm.items.weapon.sedna.BulletConfig;
import com.hbm.items.weapon.sedna.BulletConfigs;
import com.hbm.capability.HbmLivingProps;
import com.hbm.inventory.recipes.AmmoPressRecipes;
import com.wf.wflib.ammo.api.Ammo;
import com.wf.wflib.ammo.api.AmmoItems;
import com.wf.wflib.ammo.api.AmmoVariant;
import com.wf.wflib.damage.api.Core;
import com.wf.wflib.round.api.ImpactTrigger;
import com.wf.wflib.round.api.ImpactContext;
import com.wf.wflib.round.api.ImpactEffects;
import com.google.gson.JsonObject;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.convert.NtmConversions;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NtmAmmoGameTests {
    /** NTM cartridge families; every such config's item must have a variant. */
    private static final Pattern CARTRIDGE = Pattern.compile(
            "ammo_standard_(stone|m357|m44|p22|p9|p45|r556|r762|bmg50|b75|g12|g10|g26|g40)(_.*)?");
    private static final float EPS = 1e-4f;

    private NtmAmmoGameTests() {
    }

    @GameTest(template = "empty_80", batch = "ammo_phosphorus")
    public static void phosphorusCartridge(GameTestHelper helper) {
        AmmoVariant round = Ammo.variant(NtmAmmo.PHOSPHORUS_556);
        helper.assertTrue(round.calibre().equals(ResourceLocation.parse("wflib:5.56x45")), "wrong caliber");
        helper.assertTrue(round.effects().stream().anyMatch(e -> e.id().equals(NtmRoundEffects.PHOSPHORUS)
                && e.on() == ImpactTrigger.HIT), "missing phosphorus hit effect");
        LivingEntity target = helper.spawn(EntityType.ZOMBIE, 2, 2, 2);
        var effect = ImpactEffects.bind(NtmRoundEffects.PHOSPHORUS, ImpactTrigger.HIT, 1, new JsonObject());
        var ctx = new ImpactContext(helper.getLevel(), ImpactTrigger.HIT, null, 0L, null, null, null,
                target.position(), Vec3.ZERO, null, target, null, null, null);
        effect.effect().apply(ctx);
        helper.assertTrue(HbmLivingProps.getPhosphorus(target) == 300, "phosphorus duration");
        HbmLivingProps.setPhosphorusAtLeast(target, 400);
        effect.effect().apply(ctx);
        helper.assertTrue(HbmLivingProps.getPhosphorus(target) == 400, "shortened existing phosphorus");
        helper.succeed();
    }

    @GameTest(template = "empty_80", batch = "ammo_phosphorus")
    public static void phosphorusRecipe(GameTestHelper helper) {
        var recipe = AmmoPressRecipes.byId("wfntm:ammo_press/r556_phosphorus");
        helper.assertTrue(recipe != null, "phosphorus ammo press recipe missing");
        helper.assertTrue(recipe.output.getCount() == 16, "wrong cartridge count");
        helper.assertTrue(AmmoItems.variantOf(recipe.output).id().equals(NtmAmmo.PHOSPHORUS_556),
                "recipe returned the wrong cartridge variant");
        for (int slot : new int[] {1, 4, 7}) {
            helper.assertTrue(recipe.input[slot] != null, "missing ingredient at slot " + slot);
        }
        helper.succeed();
    }

    @GameTest(template = "empty_80", batch = "ammo_table")
    public static void tableMatchesNtm(GameTestHelper helper) {
        List<String> bad = new ArrayList<>();
        for (NtmAmmo.Load l : NtmAmmo.LOADS) {
            BulletConfig c = BulletConfigs.get("hbm:" + l.config);
            if (c == null) {
                bad.add(l.config + ": no config");
                continue;
            }
            ResourceLocation item = BuiltInRegistries.ITEM.getKey(c.ammoItem());
            check(bad, l, "item", item.getPath().equals(l.item));
            check(bad, l, "pellets", c.projectilesMin == l.pellets && c.projectilesMax == l.pellets);
            check(bad, l, "damage", Math.abs(c.damageMult * c.projectilesMin - l.dmg) < EPS);
            check(bad, l, "dt", c.armorThresholdNegation == l.dt);
            check(bad, l, "dr", c.armorPiercingPercent == l.dr);
            check(bad, l, "headshot", c.headshotMult == l.head);
            check(bad, l, "black powder", c.blackPowder == l.blackPowder);
            check(bad, l, "spread", l.pellets == 1 || c.spread == l.spread);
            check(bad, l, "impact", (c.onImpact != null) == (l.warhead != null
                    || l.effects.stream().anyMatch(e -> e.on() != ImpactTrigger.FLIGHT)));
            // rocket motor (NTM onUpdate accelerate) = WFLib muzzle speed, no flight effect
            check(bad, l, "update", l.cal == NtmAmmo.Cal.R84 || (c.onUpdate != null)
                    == l.effects.stream().anyMatch(e -> e.on() == ImpactTrigger.FLIGHT));
        }
        for (BulletConfig c : BulletConfigs.all()) {
            Item item = c.ammoItem();
            if (item != null && CARTRIDGE.matcher(BuiltInRegistries.ITEM.getKey(item).getPath()).matches()
                    && !NtmAmmo.itemVariants().containsKey(item)) {
                bad.add(c.id + ": cartridge item " + BuiltInRegistries.ITEM.getKey(item) + " unmapped");
            }
        }
        helper.assertTrue(bad.isEmpty(), String.join("; ", bad));
        helper.succeed();
    }

    private static void check(List<String> bad, NtmAmmo.Load l, String what, boolean ok) {
        if (!ok) {
            bad.add(l.config + ": " + what);
        }
    }

    /** Every {@code wfntm:cartridge_*} ships an item model (missing => magenta icon). */
    @GameTest(template = "empty_80", batch = "ammo_models")
    public static void everyCartridgeHasAModel(GameTestHelper helper) {
        List<String> missing = new ArrayList<>();
        for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
            String model = "/assets/" + id.getNamespace() + "/models/item/" + id.getPath() + ".json";
            if (id.getNamespace().equals(WfNtm.MOD_ID) && id.getPath().startsWith("cartridge_")
                    && NtmAmmoGameTests.class.getResource(model) == null) {
                missing.add(id.toString());
            }
        }
        helper.assertTrue(missing.isEmpty(), "no item model: " + missing);
        helper.succeed();
    }

    @GameTest(template = "empty_80", batch = "ammo_convert")
    public static void hbmAmmoConvertsAndNtmGunsTakeIt(GameTestHelper helper) {
        Item hbm = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("hbm", "ammo_standard_p9_fmj"));
        ItemStack out = NtmConversions.convert(new ItemStack(hbm, 10));
        ResourceLocation fmj = NtmAmmo.rl("9x19/fmj");
        helper.assertTrue(out != null && out.getCount() == 10 && AmmoItems.variantOf(out).id().equals(fmj),
                "converted: " + out);
        BulletConfig c = BulletConfigs.get("hbm:p9_fmj");
        helper.assertTrue(c.matchesAmmo(out), "p9_fmj refuses its cartridge");
        helper.assertTrue(c.matchesAmmo(new ItemStack(hbm)), "p9_fmj refuses its hbm item");
        helper.assertTrue(!c.matchesAmmo(AmmoItems.stack(NtmAmmo.rl("9x19/sp"), 1)), "p9_fmj takes SP");
        helper.assertTrue(!c.matchesAmmo(AmmoItems.stack(ResourceLocation.fromNamespaceAndPath("wflib", "9x19/ball"),
                1)), "p9_fmj takes WFLib ball");
        helper.succeed();
    }

    @GameTest(template = "empty_80", batch = "ammo_table")
    public static void penetratorsRideTheWflibApLoad(GameTestHelper helper) {
        AmmoVariant wflibAp = Ammo.catalogueVariant(ResourceLocation.fromNamespaceAndPath("wflib", "7.62x51/ap"));
        AmmoVariant ap = Ammo.variant(NtmAmmo.rl("7.62x51/ap"));
        AmmoVariant du = Ammo.variant(NtmAmmo.rl("7.62x51/du"));
        AmmoVariant jhp = Ammo.variant(NtmAmmo.rl("7.62x51/jhp"));
        helper.assertTrue(ap.core() == wflibAp.core() && ap.armorPenMm() == wflibAp.armorPenMm()
                && ap.speed() == wflibAp.speed(), "ap " + ap);
        helper.assertTrue(du.core() == Core.TUNGSTEN && du.armorPenMm() == wflibAp.armorPenMm(), "du " + du);
        helper.assertTrue(jhp.pierce() != null && jhp.pierce().dr() == -0.25f, "jhp pierce " + jhp.pierce());
        helper.succeed();
    }

    /** NTM impacts ride WFLib warheads / effects; NTM-only content on {@link NtmRoundEffects}. */
    @GameTest(template = "empty_80", batch = "ammo_table")
    public static void impactsRideWflibEffects(GameTestHelper helper) {
        AmmoVariant he = Ammo.variant(NtmAmmo.rl("7.62x51/he"));
        helper.assertTrue(he.explosive() == null && ids(he).equals(List.of("wflib:explode/hit", "wflib:explode/block"))
                && !he.effects().get(0).params().get("breaksBlocks").getAsBoolean(), "he " + he.effects());
        AmmoVariant heat = Ammo.variant(NtmAmmo.rl("40x46/heat"));
        helper.assertTrue(heat.explosive() != null && heat.explosive().warhead().getPath().equals("shaped_charge")
                && heat.armorPenMm() > 0, "heat " + heat.explosive());
        helper.assertTrue(ids(Ammo.variant(NtmAmmo.rl("26mm_flare/supply")))
                .equals(List.of("wflib:ignite/hit", "wfntm:c130_supplies/flight")), "supply flare");
        helper.assertTrue(ids(Ammo.variant(NtmAmmo.rl("12ga/anthrax")))
                .equals(List.of("wfntm:anthrax/hit")), "anthrax");
        helper.succeed();
    }

    private static List<String> ids(AmmoVariant v) {
        return v.effects().stream().map(e -> e.id() + "/" + e.on().key).toList();
    }
}
