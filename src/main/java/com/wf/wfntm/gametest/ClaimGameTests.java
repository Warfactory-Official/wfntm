package com.wf.wfntm.gametest;

import com.hbm.entity.effect.EntityFalloutRain;
import com.hbm.entity.logic.EntityNukeExplosionMK5;
import com.hbm.entity.ModEntities;
import com.hbm.entity.projectile.EntityBulletBaseMK4;
import com.hbm.items.weapon.sedna.factory.XFactory12ga;
import com.hbm.items.weapon.sedna.factory.XFactoryAccelerator;
import com.hbm.items.weapon.sedna.factory.XFactoryWarhead;
import com.hbm.explosion.vanillant.ExplosionVNT;
import com.hbm.explosion.vanillant.standard.BlockAllocatorStandard;
import com.hbm.explosion.vanillant.standard.BlockProcessorStandard;
import com.wf.wfntm.gun.NtmImfe;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * NTM's nuclear effects against real WarForge claims ({@code runGameTestServer -PwithWarforge}). Each run sets the same
 * three patches: open land, another faction's claim and a safe zone. WarForge is reached by reflection, so the class
 * loads without it and the namespace is only enabled with it.
 */
@GameTestHolder("wfntm_claims")
@PrefixGameTestTemplate(false)
public final class ClaimGameTests {

    private static final int Y = 100;

    private ClaimGameTests() {
    }

    @GameTest(template = "empty_80", timeoutTicks = 1200, batch = "claim_nuke")
    public static void nukeSparesClaims(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Patches p = patches(level, 700, Blocks.STONE);
        EntityNukeExplosionMK5 nuke = EntityNukeExplosionMK5.statFacNoRad(level, 40, p.x(), Y + 3, p.z());
        level.addFreshEntity(nuke);
        nuke.startChunkLoading();
        helper.succeedWhen(() -> {
            helper.assertTrue(nuke.isRemoved(), "the blast is still running");
            p.assertProtected(helper, level, Blocks.STONE, "nuke blast");
        });
    }

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "claim_vnt")
    public static void smallBlastSparesClaims(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Patches p = patches(level, 740, Blocks.STONE);
        // the mini nuke / Fat Man path: a VNT blast, run through WFLib by wfntm
        new ExplosionVNT(level, p.x(), Y + 3, p.z(), 25F)
                .setBlockAllocator(new BlockAllocatorStandard(64))
                .setBlockProcessor(new BlockProcessorStandard().setNoDrop())
                .explode();
        helper.runAfterDelay(20, () -> {
            p.assertProtected(helper, level, Blocks.STONE, "small nuke blast");
            helper.succeed();
        });
    }

    @GameTest(template = "empty_80", timeoutTicks = 1200, batch = "claim_fallout")
    public static void falloutSparesClaims(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Patches p = patches(level, 780, Blocks.GRASS_BLOCK);
        EntityFalloutRain rain = new EntityFalloutRain(ModEntities.FALLOUT_RAIN.get(), level);
        rain.setPos(p.x(), Y + 3, p.z());
        rain.setScale(60);
        level.addFreshEntity(rain);
        rain.startChunkLoading();
        helper.succeedWhen(() -> {
            helper.assertTrue(rain.isRemoved(), "the fallout is still falling");
            p.assertProtected(helper, level, Blocks.GRASS_BLOCK, "fallout");
        });
    }

    /** NTM bullet hooks that cut blocks on their own, fired by nobody: the outsider's case. */
    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "claim_hooks")
    public static void gunHooksSpareClaims(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Patches p = patches(level, 820, Blocks.GLASS);
        Map<String, BiConsumer<EntityBulletBaseMK4, BlockPos>> hooks = new LinkedHashMap<>();
        hooks.put("shredder ricochet", (bullet, pos) -> XFactory12ga.LAMBDA_SHREDDER_RICOCHET.accept(bullet, hit(pos)));
        hooks.put("turbine blade", (bullet, pos) -> XFactoryWarhead.warhead_turbine.onImpact.accept(bullet, hit(pos)));
        hooks.put("coilgun slug", (bullet, pos) -> XFactoryAccelerator.breakInPath(bullet, 10F));
        hooks.put("ZOMG beam", (bullet, pos) -> {
            for (int i = 0; i < 100; i++) {
                NtmImfe.burn(level, null, pos, Vec3.atCenterOf(pos), new Vec3(1, 0, 0));
            }
        });
        hooks.put("ZOMG shot", (bullet, pos) -> NtmImfe.burst(level, null, Vec3.atCenterOf(pos).add(-0.5, 0, 0), new Vec3(1, 0, 0), 1));
        List<String> failed = new ArrayList<>();
        hooks.forEach((name, hook) -> {
            for (BlockPos pos : List.of(p.open(), p.claim(), p.safe())) {
                level.setBlockAndUpdate(pos, Blocks.GLASS.defaultBlockState());
                EntityBulletBaseMK4 bullet = new EntityBulletBaseMK4(ModEntities.BULLET_MK4.get(), level);
                Vec3 at = Vec3.atCenterOf(pos);
                bullet.setPos(at);
                bullet.xo = at.x - 0.4;
                bullet.yo = at.y;
                bullet.zo = at.z;
                hook.accept(bullet, pos);
            }
            try {
                p.assertProtected(helper, level, Blocks.GLASS, name);
            } catch (GameTestAssertException e) {
                failed.add(e.getMessage());
            }
        });
        helper.assertTrue(failed.isEmpty(), String.join("; ", failed));
        helper.succeed();
    }

    /** Crater, stripped land around it and the detonations in it. */
    @GameTest(template = "empty_80", timeoutTicks = 1200, batch = "claim_balefire")
    public static void balefireSparesClaims(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Patches p = patches(level, 900, Blocks.GLASS);
        var blast = com.wf.wfntm.balefire.NtmBalefire.detonate(level, new Vec3(p.x(), Y + 3, p.z()), 40, null);
        helper.succeedWhen(() -> {
            helper.assertTrue(blast.isRemoved(), "the blast is still running");
            p.assertProtected(helper, level, Blocks.GLASS, "balefire");
        });
    }

    /** A grenade beside a fuel barrel, and a bullet into one, on each kind of land. */
    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "claim_fuel")
    public static void fuelBarrelsInClaimsStaySafe(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Block drum = com.hbm.blocks.ModFluidNetBlocks.red_barrel.get();
        Patches p = patches(level, 860, drum);
        for (BlockPos pos : List.of(p.open(), p.claim(), p.safe())) {
            Vec3 at = Vec3.atCenterOf(pos);
            new com.wf.wflib.explosion.api.ExplosionAEF(level, at.x - 2, at.y, at.z, 2.5F)
                    .setEntityProcessor(new com.wf.wflib.explosion.api.EntityProcessorCross())
                    .setPlayerProcessor(new com.wf.wflib.explosion.api.PlayerProcessorStandard()).explode();
            com.wf.wflib.round.api.Rounds.fire(level, com.wf.wflib.round.api.KineticPresets.get(
                    net.minecraft.resources.ResourceLocation.parse("wflib:9x19/ball")), at.add(-4, 0, 0),
                    new Vec3(1, 0, 0), 0, Vec3.ZERO, null, null);
        }
        helper.runAfterDelay(40, () -> {
            p.assertProtected(helper, level, drum, "grenade and bullet");
            helper.succeed();
        });
    }

    private static BlockHitResult hit(BlockPos pos) {
        return new BlockHitResult(Vec3.atCenterOf(pos), Direction.WEST, pos, false);
    }

    /** Open land one chunk west of the source, a claim one chunk east, a safe zone one chunk south. */
    private record Patches(BlockPos open, BlockPos claim, BlockPos safe, double x, double z) {

        void assertProtected(GameTestHelper helper, ServerLevel level, Block was, String what) {
            helper.assertTrue(!level.getBlockState(open).is(was), what + " did nothing on open land");
            List<String> changed = new ArrayList<>();
            if (!level.getBlockState(safe).is(was)) {
                changed.add("safe zone -> " + level.getBlockState(safe).getBlock());
            }
            if (!level.getBlockState(claim).is(was)) {
                changed.add("faction claim -> " + level.getBlockState(claim).getBlock());
            }
            helper.assertTrue(changed.isEmpty(), what + " changed protected land: " + changed);
        }
    }

    private static Patches patches(ServerLevel level, int chunk, Block block) {
        for (int cx = chunk - 5; cx <= chunk + 5; cx++) {
            for (int cz = chunk - 5; cz <= chunk + 5; cz++) {
                level.setChunkForced(cx, cz, true);
            }
        }
        BlockPos source = new ChunkPos(chunk, chunk).getMiddleBlockPosition(Y);
        Patches p = new Patches(source.west(16), source.east(16), source.south(16), source.getX() + 0.5,
                source.getZ() + 0.5);
        for (BlockPos pos : List.of(p.open(), p.claim(), p.safe())) {
            level.setBlockAndUpdate(pos, block.defaultBlockState());
        }
        claim(level, p.claim(), p.safe());
        return p;
    }

    private static void claim(ServerLevel level, BlockPos claim, BlockPos safe) {
        try {
            Object storage = Class.forName("com.flansmod.warforge.common.WarForgeMod").getField("FACTIONS").get(null);
            Object registry = storage.getClass().getField("registry").get(storage);
            Object claims = storage.getClass().getField("claims").get(storage);
            Class<?> faction = Class.forName("com.flansmod.warforge.server.Faction");
            Class<?> dimPos = Class.forName("com.flansmod.warforge.common.util.DimBlockPos");
            Class<?> type = Class.forName("com.flansmod.warforge.common.faction.ClaimType");
            Constructor<?> at = dimPos.getConstructor(net.minecraft.resources.ResourceKey.class, int.class, int.class,
                    int.class);
            Constructor<?> create = faction.getDeclaredConstructor(UUID.class, String.class, int.class, dimPos);
            create.setAccessible(true);
            UUID id = UUID.randomUUID();
            Object owner = create.newInstance(id, "Test-" + id, 0, at.newInstance(level.dimension(), 0, Y, 0));
            Method register = registry.getClass().getDeclaredMethod("register", faction);
            register.setAccessible(true);
            register.invoke(registry, owner);
            Method add = claims.getClass().getDeclaredMethod("claim", faction, dimPos, type);
            add.setAccessible(true);
            Object basic = type.getField("BASIC").get(null);
            add.invoke(claims, owner, at.newInstance(level.dimension(), claim.getX(), Y, claim.getZ()), basic);
            add.invoke(claims, registry.getClass().getMethod("getSafeZone").invoke(registry),
                    at.newInstance(level.dimension(), safe.getX(), Y, safe.getZ()), basic);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("WarForge internals changed", e);
        }
    }
}
