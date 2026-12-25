package com.wf.wfntm.gametest;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.world.NtmOres;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** NTM's ores in a Warfactory world. The heights themselves need a generated one: the test world has no rock layers. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public class OreGameTests {

    /** An unknown target stops a Warfactory world from loading. */
    @GameTest(template = "empty_80")
    public static void regionalOresExist(GameTestHelper helper) throws Exception {
        var placed = helper.getLevel().registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
        try (var in = new InputStreamReader(OreGameTests.class.getResourceAsStream(
                "/data/wfntm/wflib/resource_allocation/ntm.json"), StandardCharsets.UTF_8)) {
            var file = JsonParser.parseReader(in).getAsJsonObject();
            for (JsonElement rule : file.getAsJsonArray("rules")) {
                for (JsonElement target : rule.getAsJsonObject().getAsJsonArray("targets")) {
                    helper.assertTrue(placed.containsKey(ResourceLocation.parse(target.getAsString())), "no feature " + target);
                }
                for (JsonElement layer : rule.getAsJsonObject().getAsJsonArray("layers")) {
                    helper.assertTrue(file.getAsJsonObject("zones").has(layer.getAsJsonObject().get("zone").getAsString()), "no zone " + layer);
                }
            }
        }
        helper.succeed();
    }

    /** Without rock layers every ore stays where its author put it. */
    @GameTest(template = "empty_80")
    public static void plainWorldKeepsOreHeights(GameTestHelper helper) {
        var level = helper.getLevel();
        PlacedFeature uranium = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE)
                .get(ResourceLocation.parse("hbm:ore_uranium"));
        helper.assertValueEqual(NtmOres.height(level, uranium.feature().value().config(), 0, 12, 0), 12, "uranium height");
        helper.assertValueEqual(NtmOres.lift(level, 0, 0), 0, "lift");
        helper.assertTrue(NtmOres.coltan(level) == null, "coltan moved in a plain world");
        helper.succeed();
    }
}
