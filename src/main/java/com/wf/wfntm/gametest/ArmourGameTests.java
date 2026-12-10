package com.wf.wfntm.gametest;

import com.hbm.api.data.ArmorDataMaps;
import com.hbm.items.ModDataComponents;
import com.mojang.authlib.GameProfile;
import com.wf.mineassault.pack.ArmorFeatures;
import com.wf.mineassault.pack.PackArmorItem;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.armor.NtmArmour;
import com.wf.wflib.armor.api.ArmorProfiles;
import com.wf.wflib.armor.api.exo.ExoProfiles;
import com.wf.wflib.armor.api.exo.ExoSpec;
import com.wf.wflib.armor.api.exo.ExoStacks;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ArmourGameTests {

    private ArmourGameTests() {
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "armour")
    public static void packPiecesCarryTheSuitStats(GameTestHelper helper) {
        helper.assertTrue(item("wfntm:t51_plate") instanceof PackArmorItem, "wfntm:t51_plate not a pack armour piece");
        ExoSpec t51 = ExoProfiles.of(new ItemStack(item("wfntm:t51_plate")));
        helper.assertTrue(t51 != null && t51.cell() != null && t51.cell().capacity() == 1_000_000L
                && t51.cell().perDamage() == 1_000L, "t51 cell " + t51);
        helper.assertTrue(ArmorProfiles.specFor(new ItemStack(item("wfntm:dns_plate"))).exposureCap() == 1.0,
                "dns exposure cap");
        helper.assertTrue(ArmorProfiles.specFor(new ItemStack(item("wfntm:euphemium_helmet"))).unbreakable(),
                "euphemium not unbreakable");
        helper.assertTrue(NtmArmour.replacements().size() >= 100, "replacements " + NtmArmour.replacements().size());
        helper.assertTrue(!NtmArmour.replacements().containsKey(item("hbm:gas_mask"))
                && !NtmArmour.replacements().containsKey(item("hbm:hazmat_helmet")), "respirator helmets replaced");
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "armour")
    public static void hbmStackConvertsWithChargeAndWear(GameTestHelper helper) {
        ItemStack hbm = new ItemStack(item("hbm:t51_plate"));
        hbm.setDamageValue(100);
        ModDataComponents.ARMOR_CHARGE.set(hbm, 500L);
        ItemStack ours = NtmArmour.convert(hbm);
        helper.assertTrue(ours != null && ours.getItem() == item("wfntm:t51_plate"), "converted " + ours);
        helper.assertTrue(ours.getDamageValue() == 100, "damage " + ours.getDamageValue());
        long charge = ExoStacks.charge(ours, ExoProfiles.of(ours).cell());
        helper.assertTrue(charge == 500L, "charge " + charge);
        helper.assertTrue(!ModDataComponents.ARMOR_CHARGE.has(ours), "NTM charge left on the pack piece");
        helper.assertTrue(NtmArmour.convert(new ItemStack(item("hbm:gas_mask"))) == null, "gas mask converted");
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "armour")
    public static void mobGearConvertsOnSpawn(GameTestHelper helper) {
        Zombie zombie = EntityType.ZOMBIE.create(helper.getLevel());
        zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(item("hbm:steel_helmet")));
        zombie.moveTo(helper.absoluteVec(new net.minecraft.world.phys.Vec3(5, 2, 5)));
        helper.getLevel().addFreshEntity(zombie);
        helper.assertTrue(zombie.getItemBySlot(EquipmentSlot.HEAD).getItem() == item("wfntm:steel_helmet"),
                "zombie helmet " + zombie.getItemBySlot(EquipmentSlot.HEAD));
        zombie.discard();
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "armour")
    public static void fullT51GivesItsSetBonus(GameTestHelper helper) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "t51"));
        String[] pieces = {"t51_helmet", "t51_plate", "t51_legs", "t51_boots"};
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (int i = 0; i < 3; i++) {
            p.setItemSlot(slots[i], new ItemStack(item("wfntm:" + pieces[i])));
        }
        ArmorFeatures.refresh(p);
        helper.assertFalse(p.hasEffect(MobEffects.DAMAGE_BOOST), "strength on 3 of 4");
        p.setItemSlot(slots[3], new ItemStack(item("wfntm:" + pieces[3])));
        ArmorFeatures.refresh(p);
        helper.assertTrue(p.hasEffect(MobEffects.DAMAGE_BOOST), "no strength on the full set");
        helper.succeed();
    }

    private static ServerPlayer suited(GameTestHelper helper, String set, int pieces) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), set));
        String[] names = {set + "_helmet", set + "_plate", set + "_legs", set + "_boots"};
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (int i = 0; i < 4; i++) {
            p.setItemSlot(slots[i], i < pieces ? new ItemStack(item("wfntm:" + names[i])) : ItemStack.EMPTY);
        }
        return p;
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "armour")
    public static void packSetStandsInForItsNtmSuit(GameTestHelper helper) {
        ServerPlayer p = suited(helper, "t51", 4);
        helper.assertTrue(com.hbm.items.armor.ArmorFSB.worn(p, true) == item("hbm:t51_plate"),
                "t51 view " + com.hbm.items.armor.ArmorFSB.worn(p, true));
        helper.assertTrue(com.hbm.items.armor.ArmorFSB.worn(suited(helper, "t51", 3), false) == null, "partial set seen");
        ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
        ExoStacks.setCharge(chest, ExoProfiles.of(chest).cell(), 0);
        helper.assertTrue(com.hbm.items.armor.ArmorFSB.worn(p, true) == null, "dead suit enabled");
        helper.assertTrue(com.hbm.items.armor.ArmorFSB.worn(p, false) == item("hbm:t51_plate"), "dead suit not worn");
        helper.assertTrue(com.hbm.items.armor.ArmorPAWeapons.melee(suited(helper, "rpa", 4)) != null, "rpa melee");
        helper.assertTrue(com.hbm.items.armor.ArmorPAWeapons.melee(p) == null, "t51 melee");
        helper.succeed();
    }

    @SuppressWarnings("unchecked")
    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "armour")
    public static void suitFeaturesFollowTheSet(GameTestHelper helper) {
        ServerPlayer dns = suited(helper, "dns", 4);
        com.wf.mineassault.pack.def.ArmorBonus.Set set = com.wf.wfntm.armor.NtmArmour.wornSet(dns);
        helper.assertTrue(set != null && set.features().containsKey(ResourceLocation.parse("wfntm:dns_flight")),
                "dns set features " + (set == null ? null : set.features().keySet()));
        var shield = (com.wf.mineassault.pack.api.feature.ArmorFeature<Object>) com.wf.mineassault.pack.api.feature
                .Features.REGISTRY.get(ResourceLocation.parse("wfntm:dns_shield"));
        ItemStack plate = dns.getItemBySlot(EquipmentSlot.CHEST);
        var def = ((PackArmorItem) plate.getItem()).def();
        float melee = shield.hurt(dns, plate, def, net.minecraft.util.Unit.INSTANCE,
                helper.getLevel().damageSources().generic(), 10F);
        float blast = shield.hurt(dns, plate, def, net.minecraft.util.Unit.INSTANCE,
                helper.getLevel().damageSources().explosion(null, null), 1000F);
        helper.assertTrue(melee == 0F && Math.abs(blast - 1F) < 1e-4, "dns shield " + melee + " / " + blast);
        ServerPlayer eu = suited(helper, "euphemium", 4);
        ArmorFeatures.refresh(eu);
        var regen = eu.getEffect(MobEffects.REGENERATION);
        helper.assertTrue(regen != null && regen.getAmplifier() == 127, "euphemium regeneration " + regen);
        helper.assertTrue(com.wf.wfntm.armor.NtmArmour.wornSet(suited(helper, "dns", 3)) == null, "partial dns set");
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "armour")
    public static void exactNtmResistancesAreProtectionTypes(GameTestHelper helper) {
        var laser = com.wf.wflib.armor.api.ProtectionType.byName("wfntm:laser");
        var burning = com.wf.wflib.armor.api.ProtectionType.byName("wfntm:burning");
        var fall = com.wf.wflib.armor.api.ProtectionType.byName("wfntm:fall");
        helper.assertTrue(laser != null && laser.parent() == com.wf.wflib.armor.api.ProtectionType.THERMAL
                && burning != null && fall != null && fall.parent() == null, "types " + laser + " " + burning + " " + fall);
        var sources = helper.getLevel().damageSources();
        helper.assertTrue(com.wf.wflib.armor.ArmorProjection.typeFor(sources.onFire()) == burning, "on_fire -> "
                + com.wf.wflib.armor.ArmorProjection.typeFor(sources.onFire()));
        helper.assertTrue(com.wf.wflib.armor.ArmorProjection.typeFor(sources.fall()) == fall, "fall -> "
                + com.wf.wflib.armor.ArmorProjection.typeFor(sources.fall()));
        helper.assertTrue(com.wf.wflib.armor.ArmorProjection.typeFor(sources.inFire())
                == com.wf.wflib.armor.api.ProtectionType.THERMAL, "in_fire stays thermal");
        var hev = ArmorProfiles.specFor(new ItemStack(item("wfntm:hev_plate")));
        helper.assertTrue(hev.row(burning).dr() == 1.0 && hev.row(laser) == hev.row(com.wf.wflib.armor.api.ProtectionType.THERMAL),
                "hev burning " + hev.row(burning) + " laser " + hev.row(laser));
        var trench = ArmorProfiles.specFor(new ItemStack(item("wfntm:trenchmaster_plate")));
        helper.assertTrue(Math.abs(trench.row(laser).dr() - 0.9) < 1e-6, "trenchmaster laser " + trench.row(laser));
        helper.assertTrue(ArmorProfiles.specFor(new ItemStack(item("wfntm:t51_boots"))).row(fall).dr() == 1.0,
                "t51 fall");
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "armour")
    public static void ntmModulesLiveInPackModuleSlots(GameTestHelper helper) {
        ItemStack plate = new ItemStack(item("wfntm:t51_plate"));
        ItemStack kevlar = new ItemStack(item("hbm:insert_kevlar"));
        helper.assertTrue(com.wf.wflib.armor.api.module.ModuleSlots.count(plate) == 5, "t51 plate module slots "
                + com.wf.wflib.armor.api.module.ModuleSlots.of(plate));
        helper.assertTrue(com.wf.wflib.armor.api.module.ModuleSlots.fits(plate, 1, kevlar), "kevlar fits the insert slot");
        helper.assertFalse(com.wf.wflib.armor.api.module.ModuleSlots.fits(plate, 0, kevlar), "kevlar fits plate_only");
        helper.assertTrue(com.hbm.handler.ArmorModHandler.isApplicable(plate, kevlar), "NTM refuses the pack plate");
        com.hbm.handler.ArmorModHandler.applyMod(plate, kevlar);
        helper.assertTrue(com.wf.wflib.armor.api.module.ModuleSlots.get(plate, 1).is(kevlar.getItem()),
                "NTM install not in the WFLib slot");
        helper.assertTrue(com.hbm.handler.ArmorModHandler.hasMods(plate)
                && com.hbm.handler.ArmorModHandler.pryMod(plate, com.hbm.handler.ArmorModHandler.kevlar).is(kevlar.getItem()),
                "NTM does not read it back");
        helper.assertTrue(!com.hbm.items.ModDataComponents.ARMOR_MODS.has(plate), "hbm:armor_mods written too");
        com.hbm.handler.ArmorModHandler.removeMod(plate, com.hbm.handler.ArmorModHandler.kevlar);
        helper.assertTrue(com.wf.wflib.armor.api.module.ModuleSlots.installed(plate).isEmpty(), "removal");
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "armour")
    public static void ntmSeesPackPieceHazardData(GameTestHelper helper) {
        Double rad = ArmorDataMaps.RADIATION_RESISTANCE.get(item("wfntm:t51_plate"));
        helper.assertTrue(rad != null && Math.abs(rad - 0.4) < 1e-9, "t51 plate radiation resistance " + rad);
        helper.assertTrue(ArmorDataMaps.PROTECTION_CLASSES.get(item("wfntm:t51_helmet")) != null,
                "t51 helmet hazard classes");
        helper.assertTrue(ArmorDataMaps.ARMOR_SETS.get(item("wfntm:hazmat_plate")) != null, "hazmat set check");
        helper.succeed();
    }
}
