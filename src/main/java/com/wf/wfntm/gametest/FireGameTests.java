package com.wf.wfntm.gametest;

import com.hbm.capability.HbmLivingProps;
import com.hbm.entity.effect.EntityFireLingering;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.fire.NtmFire;
import com.wf.wflib.fire.api.FireLingeringEntity;
import com.wf.wflib.fire.api.WFFire;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** NTM burns on WFLib fire ({@link NtmFire}). */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FireGameTests {
    private static final BlockPos AT = new BlockPos(40, 2, 40);

    private FireGameTests() {
    }

    /** {@code HbmLivingProps} setters land on WFLib counters; NTM's own stay 0; black fire 200 then +5. */
    @GameTest(template = "empty_80", timeoutTicks = 20, batch = "fire_store")
    public static void ntmBurnsAreWflibBurns(GameTestHelper helper) {
        Mob golem = helper.spawnWithNoFreeWill(EntityType.IRON_GOLEM, AT);
        HbmLivingProps.setBalefireAtLeast(golem, 100);
        HbmLivingProps.setFireAtLeast(golem, 40);
        HbmLivingProps.igniteBlackFire(golem);
        HbmLivingProps.igniteBlackFire(golem);
        var fire = WFFire.get(golem);
        helper.assertTrue(fire.getTicks(NtmFire.BALEFIRE) == 100, "balefire " + fire.getTicks(NtmFire.BALEFIRE));
        helper.assertTrue(HbmLivingProps.getFire(golem) == 40, "fire read back " + HbmLivingProps.getFire(golem));
        helper.assertTrue(fire.getTicks(NtmFire.BLACK_FIRE) == 205, "black " + fire.getTicks(NtmFire.BLACK_FIRE));
        helper.assertTrue(HbmLivingProps.getData(golem).getBalefire() == 0, "NTM counter written");
        golem.discard();
        helper.succeed();
    }

    /** NTM balefire patch joins as a WFLib balefire patch. */
    @GameTest(template = "empty_80", timeoutTicks = 20, batch = "fire_patch")
    public static void ntmPatchBecomesWflibPatch(GameTestHelper helper) {
        Vec3 at = helper.absoluteVec(Vec3.atBottomCenterOf(AT));
        EntityFireLingering ntm = new EntityFireLingering(helper.getLevel()).setArea(3F, 1F).setDuration(100)
                .setFireType(EntityFireLingering.TYPE_BALEFIRE);
        ntm.setPos(at);
        helper.getLevel().addFreshEntity(ntm);
        AABB around = new AABB(at, at).inflate(2);
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(EntityFireLingering.class, around).isEmpty(),
                "NTM patch joined");
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(FireLingeringEntity.class, around,
                f -> f.getFireType() == NtmFire.BALEFIRE).size() == 1, "no WFLib balefire patch");
        helper.getLevel().getEntitiesOfClass(FireLingeringEntity.class, around).forEach(FireLingeringEntity::discard);
        helper.succeed();
    }

    /** Balefire under water: burns on, hurts, irradiates. */
    @GameTest(template = "empty_80", timeoutTicks = 60, batch = "fire_balefire")
    public static void balefireBurnsUnderWater(GameTestHelper helper) {
        helper.setBlock(AT, Blocks.WATER);
        Mob golem = helper.spawnWithNoFreeWill(EntityType.IRON_GOLEM, AT);
        float full = golem.getHealth();
        HbmLivingProps.setBalefireAtLeast(golem, 100);
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(WFFire.get(golem).isBurning(NtmFire.BALEFIRE), "balefire put out");
            helper.assertTrue(full - golem.getHealth() >= 5F, "hurt " + (full - golem.getHealth()));
            helper.assertTrue(HbmLivingProps.getRadiation(golem) > 0, "no radiation");
            golem.discard();
            helper.succeed();
        });
    }
}
