package com.wf.wfntm.gametest;

import com.hbm.blocks.ModFluidNetBlocks;
import com.hbm.blocks.bomb.ModBombBlocks;
import com.hbm.capability.HbmLivingProps;
import com.hbm.entity.ModNtmEntities;
import com.hbm.entity.logic.EntityBalefire;
import com.hbm.entity.logic.EntityNukeExplosionMK5;
import com.hbm.inventory.fluid.Fluids;
import com.hbm.tileentity.machine.storage.TileEntityBarrel;
import com.mojang.logging.LogUtils;
import com.wf.wflib.explosion.api.ExplosionAEF;
import com.wf.wflib.round.api.KineticPresets;
import com.wf.wflib.round.api.Rounds;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.balefire.NtmBalefire;
import com.wf.wfntm.convert.NtmConversions;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Balefire detonations ({@code NtmBalefire}), each on its own ground far from the other tests. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BalefireGameTests {
    private static final int Y = 100;

    private BalefireGameTests() {
    }

    /** The front: a pull inward, then hits that arrive with it, throw outward and stop at twice the radius. */
    @GameTest(template = "empty_80", timeoutTicks = 300, batch = "balefire_front")
    public static void frontPullsHitsAndThrows(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos c = ground(level, 0, 52, 3);
        IronGolem near = golem(level, c, 14), far = golem(level, c, 34), out = golem(level, c, 45);
        EntityBalefire b = NtmBalefire.detonate(level, Vec3.atCenterOf(c), 20, null);
        double nearAt = near.getX(), farAt = far.getX();
        int[] firstHit = {-1};
        double[] thrown = {0};
        boolean[] pulled = {false};
        h.onEachTick(() -> {
            int age = b.age;
            pulled[0] |= age > 0 && age <= NtmBalefire.PULL_TICKS && near.getX() < nearAt - 0.1;
            thrown[0] = Math.max(thrown[0], near.getX() - nearAt);
            if (firstHit[0] < 0 && far.getHealth() < far.getMaxHealth()) {
                firstHit[0] = age;
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(b.isRemoved(), "still running");
            h.assertTrue(pulled[0], "nothing was pulled in");
            int due = NtmBalefire.PULL_TICKS + (int) (34 / NtmBalefire.FRONT_SPEED);
            h.assertTrue(firstHit[0] >= due && firstHit[0] <= due + 3, "front due at " + due + ", hit at " + firstHit[0]);
            h.assertTrue(far.getHealth() < far.getMaxHealth() - 50, "only " + (far.getMaxHealth() - far.getHealth()) + " damage");
            h.assertTrue(thrown[0] > 3 && far.getX() > farAt + 0.5, "thrown " + thrown[0] + " and " + (far.getX() - farAt));
            h.assertTrue(HbmLivingProps.getRadiation(far) > 0, "no radiation");
            h.assertTrue(out.getHealth() == out.getMaxHealth(), "hit beyond twice the radius");
            List.of(near, far, out).forEach(IronGolem::discard);
        });
    }

    /** The mini nuke's hole against an NTM nuke's of the same radius, and opened in a few seconds. */
    @GameTest(template = "empty_80", timeoutTicks = 400, batch = "balefire_crater")
    public static void craterMatchesNukeAndOpensFast(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int r = NtmBalefire.MINI_NUKE_RADIUS;
        BlockPos c = ground(level, 1, 55, 34), other = ground(level, 5, 55, 34);
        EntityBalefire b = NtmBalefire.detonate(level, Vec3.atCenterOf(c), r, null);
        Vec3 at = Vec3.atCenterOf(other);
        EntityNukeExplosionMK5 nuke = EntityNukeExplosionMK5.statFac(level, r, at.x, at.y, at.z);
        level.addFreshEntity(nuke);
        int[] age = {0};
        h.onEachTick(() -> age[0] = b.isRemoved() ? age[0] : b.age);
        h.succeedWhen(() -> {
            h.assertTrue(b.isRemoved() && nuke.isRemoved(), "still running");
            h.assertTrue(age[0] < 90, "took " + age[0] + " ticks");
            int ours = gone(level, c), theirs = gone(level, other);
            LogUtils.getLogger().info("balefire {} blocks, nuke {}, radius {}, {} ticks", ours, theirs, r, age[0]);
            h.assertTrue(ours >= theirs, "balefire took " + ours + " blocks, a nuke " + theirs);
        });
    }

    private static int gone(ServerLevel level, BlockPos c) {
        int gone = 0;
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-55, -34, -55), c.offset(55, -1, 55))) {
            BlockState state = level.getBlockState(p);
            gone += state.isAir() || state.is(ModBombBlocks.balefire.get()) ? 1 : 0;
        }
        return gone;
    }

    /** Another mod's variant (NTM: Space's antimatter) keeps NTM's own spiral and timing. */
    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "balefire_variant")
    public static void variantsAreLeftAlone(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos c = ground(level, 2, 30, 3);
        EntityBalefire b = new EntityBalefire(ModNtmEntities.BALEFIRE.get(), level);
        b.setPos(Vec3.atCenterOf(c));
        b.destructionRange = 12;
        b.variant = ResourceLocation.fromNamespaceAndPath("wfntm_test", "none");
        level.addFreshEntity(b);
        h.runAfterDelay(10, () -> {
            h.assertTrue(b.speed > 5, "its spiral was slowed: " + b.speed);
            h.succeed();
        });
    }

    /** NTM's round becomes ours, and ours goes off as a full balefire detonation. */
    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "balefire_round")
    public static void miniNukeRound(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ItemStack ntm = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("hbm", "ammo_standard_nuke_balefire")));
        ItemStack ours = NtmConversions.convert(ntm);
        h.assertTrue(ours != null && !ours.isEmpty(), "NTM's balefire mini nuke is not converted");
        BlockPos c = ground(level, 3, 20, 3);
        Rounds.launch(level, KineticPresets.get(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_nuke/balefire")),
                Vec3.atCenterOf(c.above(20)), new Vec3(0, -2, 0), null, null);
        detonates(h, c, NtmBalefire.MINI_NUKE_RADIUS);
    }

    /** A blast beside a balefire barrel sets off balefire, sized by what is in it. */
    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "balefire_barrel")
    public static void barrelGoesUpAsBalefire(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos c = ground(level, 4, 30, 3);
        level.setBlockAndUpdate(c, ModFluidNetBlocks.barrel_steel.get().defaultBlockState());
        TileEntityBarrel barrel = (TileEntityBarrel) level.getBlockEntity(c);
        barrel.tank.setTankType(Fluids.BALEFIRE);
        barrel.tank.setFill(16000);
        new ExplosionAEF(level, c.west(2), 4F).makeStandard().explode();
        detonates(h, c, 15);
    }

    private static void detonates(GameTestHelper h, BlockPos c, int radius) {
        h.succeedWhen(() -> {
            List<EntityBalefire> blasts = h.getLevel().getEntitiesOfClass(EntityBalefire.class, new AABB(c).inflate(20));
            h.assertTrue(blasts.size() == 1, blasts.size() + " detonations");
            h.assertTrue(blasts.getFirst().destructionRange == radius, "radius " + blasts.getFirst().destructionRange);
            blasts.forEach(EntityBalefire::discard);
        });
    }

    /** Stone with grass on top, {@code half} blocks each way; the first free block at its centre. */
    private static BlockPos ground(ServerLevel level, int slot, int half, int deep) {
        BlockPos c = new BlockPos(40_000 + slot * 1000, Y, 40_000);
        for (int x = (c.getX() - half >> 4) - 1; x <= (c.getX() + half >> 4) + 1; x++) {
            for (int z = (c.getZ() - half >> 4) - 1; z <= (c.getZ() + half >> 4) + 1; z++) {
                level.setChunkForced(x, z, true);
            }
        }
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-half, -deep, -half), c.offset(half, -1, half))) {
            level.setBlock(p, (p.getY() == Y - 1 ? Blocks.GRASS_BLOCK : Blocks.STONE).defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        return c;
    }

    private static IronGolem golem(ServerLevel level, BlockPos c, int east) {
        IronGolem g = EntityType.IRON_GOLEM.create(level);
        g.setPos(Vec3.atBottomCenterOf(c.east(east)));
        g.goalSelector.removeAllGoals(x -> true);
        g.targetSelector.removeAllGoals(x -> true);
        g.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024);
        g.setHealth(1024);
        level.addFreshEntity(g);
        return g;
    }
}
