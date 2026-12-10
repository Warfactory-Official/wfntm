package com.wf.wfntm.gametest;

import com.hbm.api.data.ArmorDataMaps;
import com.hbm.util.DamageResistanceHandler;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.armor.ArmorProjection;
import com.wf.wflib.armor.api.ArmorProfiles;
import com.wf.wflib.armor.api.ArmorSpec;
import com.wf.wflib.armor.api.ProtectionType;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DamageGameTests {

    private DamageGameTests() {
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "damage_types")
    public static void ntmDamageTypesClassified(GameTestHelper helper) {
        Map<String, ProtectionType> expected = new java.util.HashMap<>();
        expected.put("bullet_physical", ProtectionType.KINETIC);
        expected.put("laser", ProtectionType.byName("wfntm:laser"));
        expected.put("bullet_electric", ProtectionType.ELECTRIC);
        expected.put("acid", ProtectionType.CHEMICAL);
        expected.put("nuclear_blast", ProtectionType.BLAST);
        expected.put("radiation", null);
        Zombie zombie = helper.spawn(EntityType.ZOMBIE, 5, 2, 5);
        expected.forEach((type, want) -> {
            DamageSource source = source(helper, type);
            helper.assertTrue(ArmorProjection.typeFor(source) == want,
                    "hbm:" + type + " -> " + ArmorProjection.typeFor(source) + ", want " + want);
            helper.assertTrue(owned(zombie, source) == (want != null),
                    "NTM DT/DR ownership wrong for hbm:" + type);
        });
        zombie.discard();
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "damage_armour")
    public static void ntmArmourIsWflibArmour(GameTestHelper helper) {
        String chest = ArmorDataMaps.ARMOR_SETS.byId().entrySet().stream()
                .filter(e -> e.getValue().resistance().isPresent()).map(Map.Entry::getKey).findFirst().orElseThrow();
        ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(chest)));
        ArmorSpec spec = ArmorProfiles.specFor(stack);
        helper.assertTrue(spec != null && spec.covers().contains(ProtectionType.KINETIC),
                chest + " has no WFLib profile from its NTM set stats");
        helper.succeed();
    }

    private static boolean owned(Zombie zombie, DamageSource source) {
        for (DamageResistanceHandler.ResistanceOwner owner : DamageResistanceHandler.RESISTANCE_OWNER) {
            if (owner.owns(zombie, source)) {
                return true;
            }
        }
        return false;
    }

    private static DamageSource source(GameTestHelper helper, String type) {
        return helper.getLevel().damageSources().source(ResourceKey.create(Registries.DAMAGE_TYPE,
                ResourceLocation.fromNamespaceAndPath("hbm", type)));
    }
}
