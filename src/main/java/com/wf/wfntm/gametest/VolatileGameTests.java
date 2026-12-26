package com.wf.wfntm.gametest;

import com.hbm.blocks.ModFluidNetBlocks;
import com.hbm.blocks.machine.ModMachineBlocks;
import com.hbm.blocks.multiblock.BlockMultiblockCore;
import com.hbm.entity.explosive.EntityPrimedExplosive;
import com.hbm.entity.projectile.EntityChemical;
import com.hbm.inventory.fluid.FluidType;
import com.hbm.inventory.fluid.Fluids;
import com.hbm.tileentity.machine.TileEntityMachineFluidTank;
import com.hbm.tileentity.machine.TileEntityMachineGiantTank;
import com.hbm.tileentity.machine.storage.TileEntityBarrel;
import com.wf.wflib.explosion.api.EntityProcessorCross;
import com.wf.wflib.explosion.api.ExplosionAEF;
import com.wf.wflib.explosion.api.PlayerProcessorStandard;
import com.wf.wflib.fire.api.FireLingeringEntity;
import com.wf.wflib.round.api.KineticPresets;
import com.wf.wflib.round.api.Rounds;
import com.wf.wfntm.WfNtm;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Fuel drums, barrels and tanks against every kind of explosive ({@code NtmVolatile}). */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class VolatileGameTests {
    /** One above the template's barrier floor. */
    private static final BlockPos AT = new BlockPos(40, 3, 40);

    private VolatileGameTests() {
    }

    //: explosives --------------------------------------------------------------------------------

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "volatile_frag")
    public static void grenadeSetsOffDrum(GameTestHelper h) {
        floor(h);
        h.setBlock(AT, ModFluidNetBlocks.red_barrel.get());
        noBlockBlast(h, Vec3.atCenterOf(h.absolutePos(AT.west(2))), 2.5F);
        burst(h, ModFluidNetBlocks.red_barrel.get());
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "volatile_aef")
    public static void blastBurstsDieselBarrel(GameTestHelper h) {
        floor(h);
        barrel(h, AT, Fluids.DIESEL, 16000);
        new ExplosionAEF(h.getLevel(), h.absolutePos(AT.west(2)), 4F).makeStandard().explode();
        burst(h, ModFluidNetBlocks.barrel_steel.get());
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "volatile_vanilla")
    public static void vanillaBlastBurstsDieselBarrel(GameTestHelper h) {
        floor(h);
        barrel(h, AT, Fluids.DIESEL, 16000);
        Vec3 c = Vec3.atCenterOf(h.absolutePos(AT.west(2)));
        h.getLevel().explode(null, c.x, c.y, c.z, 4F, Level.ExplosionInteraction.TNT);
        burst(h, ModFluidNetBlocks.barrel_steel.get());
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "volatile_shot")
    public static void bulletSetsOffDrum(GameTestHelper h) {
        floor(h);
        h.setBlock(AT, ModFluidNetBlocks.red_barrel.get());
        Vec3 to = Vec3.atCenterOf(h.absolutePos(AT)), from = to.add(-10, 0, 0);
        Rounds.fire(h.getLevel(), KineticPresets.get(ResourceLocation.parse("wflib:9x19/ball")), from, to.subtract(from), 0,
                Vec3.ZERO, null, null);
        burst(h, ModFluidNetBlocks.red_barrel.get());
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "volatile_inc")
    public static void incendiaryRoundBurstsBarrel(GameTestHelper h) {
        floor(h);
        barrel(h, AT, Fluids.DIESEL, 16000);
        Vec3 to = Vec3.atCenterOf(h.absolutePos(AT)), from = to.add(-10, 0, 0);
        Rounds.fire(h.getLevel(), KineticPresets.get(ResourceLocation.parse("wflib:12.7x99/m1")), from,
                to.subtract(from), 0, Vec3.ZERO, null, null);
        burst(h, ModFluidNetBlocks.barrel_steel.get());
    }

    //: containers --------------------------------------------------------------------------------

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "volatile_tank")
    public static void tankTearsThenGoesUp(GameTestHelper h) {
        floor(h);
        ServerLevel level = h.getLevel();
        BlockPos core = machine(h, ModMachineBlocks.machine_fluidtank.get());
        TileEntityMachineFluidTank tank = (TileEntityMachineFluidTank) level.getBlockEntity(core);
        tank.tank.setTankType(Fluids.GASOLINE);
        tank.tank.setFill(200_000);
        noBlockBlast(h, Vec3.atCenterOf(core).add(-4, 1, 0), 3F);
        h.runAfterDelay(20, () -> {
            h.assertTrue(level.getBlockEntity(core) == tank, "the torn tank did not survive its own blast");
            h.assertTrue(tank.hasExploded && tank.onFire, "the tank is not torn open and burning");
            h.assertTrue(tank.tank.getFill() > 40_000 && tank.tank.getFill() <= 50_000,
                    "a quarter should stay in: " + tank.tank.getFill());
            h.assertTrue(count(h, EntityChemical.class) + count(h, FireLingeringEntity.class) > 8, "no fuel thrown out");
            noBlockBlast(h, Vec3.atCenterOf(core).add(-4, 1, 0), 3F);
            h.assertTrue(!level.getBlockState(core).is(ModMachineBlocks.machine_fluidtank.get()), "second hit left it standing");
            h.runAfterDelay(20, () -> done(h));
        });
    }

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "volatile_bat")
    public static void bat9000GoesUpWhole(GameTestHelper h) {
        floor(h);
        ServerLevel level = h.getLevel();
        Block bat = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("hbm:machine_bat9000"));
        BlockPos core = machine(h, (BlockMultiblockCore) bat);
        TileEntityMachineGiantTank tank = (TileEntityMachineGiantTank) level.getBlockEntity(core);
        tank.tankNew.setTankType(Fluids.OIL);
        tank.tankNew.setFill(1_000_000);
        new ExplosionAEF(level, core.west(4).above(), 5F).makeStandard().explode();
        h.assertTrue(!level.getBlockState(core).is(bat), "the BAT-9000 still stands");
        List<Block> left = BlockPos.betweenClosedStream(core.offset(-3, 0, -3), core.offset(3, 5, 3))
                .map(p -> level.getBlockState(p).getBlock()).filter(b -> b != Blocks.AIR && b != Blocks.FIRE).toList();
        h.assertTrue(left.isEmpty(), "cells left behind: " + left);
        h.runAfterDelay(15, () -> {
            h.assertTrue(count(h, EntityChemical.class) + count(h, FireLingeringEntity.class) > 20, "no oil thrown out");
            done(h);
        });
    }

    /** TNT does not break the tank's wall; the fuel goes up all the same. */
    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "volatile_tnt_tank")
    public static void tntTearsTank(GameTestHelper h) {
        floor(h);
        BlockPos core = machine(h, ModMachineBlocks.machine_fluidtank.get());
        TileEntityMachineFluidTank tank = (TileEntityMachineFluidTank) h.getLevel().getBlockEntity(core);
        tank.tank.setTankType(Fluids.GASOLINE);
        tank.tank.setFill(200_000);
        Vec3 c = Vec3.atCenterOf(core).add(-4, 0, 0);
        h.getLevel().explode(null, c.x, c.y, c.z, 4F, Level.ExplosionInteraction.TNT);
        h.assertTrue(tank.hasExploded && tank.onFire, "TNT did nothing to the tank");
        h.runAfterDelay(20, () -> {
            h.assertTrue(count(h, FireLingeringEntity.class) > 3, "no fuel thrown out");
            done(h);
        });
    }

    /** Hydrogen: a blast and a fireball, nothing left burning on the ground. */
    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "volatile_gas")
    public static void gasLeavesNoPools(GameTestHelper h) {
        floor(h);
        barrel(h, AT, Fluids.HYDROGEN, 16000);
        noBlockBlast(h, Vec3.atCenterOf(h.absolutePos(AT.west(2))), 3F);
        h.runAfterDelay(10, () -> h.assertTrue(count(h, FireLingeringEntity.class) == 1, "no fireball"));
        h.runAfterDelay(80, () -> {
            h.assertTrue(count(h, FireLingeringEntity.class) == 0, "gas left burning pools");
            done(h);
        });
    }

    //: chains, and what must not happen ------------------------------------------------------------

    @GameTest(template = "empty_80", timeoutTicks = 300, batch = "volatile_chain")
    public static void drumsChain(GameTestHelper h) {
        floor(h);
        for (int i = 0; i < 12; i++) {
            h.setBlock(AT.offset(i * 3 - 18, 0, 0), ModFluidNetBlocks.red_barrel.get());
        }
        noBlockBlast(h, Vec3.atCenterOf(h.absolutePos(AT.offset(-20, 0, 0))), 2.5F);
        h.succeedWhen(() -> {
            for (int i = 0; i < 12; i++) {
                h.assertBlockNotPresent(ModFluidNetBlocks.red_barrel.get(), AT.offset(i * 3 - 18, 0, 0));
            }
            clear(h);
        });
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "volatile_tnt")
    public static void ntmTntIsPrimedByOurBlasts(GameTestHelper h) {
        floor(h);
        Block tnt = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("hbm:tnt_ntm"));
        h.assertTrue(tnt instanceof com.hbm.blocks.bomb.BlockTNTBase, "no NTM TNT: " + tnt);
        h.setBlock(AT, tnt);
        new ExplosionAEF(h.getLevel(), h.absolutePos(AT.west(2)), 4F).makeStandard().explode();
        h.assertBlockNotPresent(tnt, AT);
        h.assertTrue(count(h, EntityPrimedExplosive.class) == 1, "NTM TNT was deleted, not primed");
        h.runAfterDelay(60, () -> done(h));
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "volatile_water")
    public static void waterAndEmptyBarrelsDoNotBurst(GameTestHelper h) {
        floor(h);
        barrel(h, AT, Fluids.WATER, 16000);
        barrel(h, AT.north(1), Fluids.DIESEL, 0);
        noBlockBlast(h, Vec3.atCenterOf(h.absolutePos(AT.west(2))), 4F);
        h.assertBlockPresent(ModFluidNetBlocks.barrel_steel.get(), AT);
        h.assertBlockPresent(ModFluidNetBlocks.barrel_steel.get(), AT.north(1));
        new ExplosionAEF(h.getLevel(), h.absolutePos(AT.west(2)), 4F).makeStandard().explode();
        h.assertBlockNotPresent(ModFluidNetBlocks.barrel_steel.get(), AT);
        h.runAfterDelay(15, () -> {
            h.assertTrue(count(h, EntityChemical.class) + count(h, FireLingeringEntity.class) == 0, "water burned");
            done(h);
        });
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "volatile_wall")
    public static void wallShieldsDrum(GameTestHelper h) {
        floor(h);
        h.setBlock(AT, ModFluidNetBlocks.red_barrel.get());
        for (int y = 0; y < 5; y++) {
            for (int z = -5; z <= 5; z++) {
                h.setBlock(AT.offset(-2, y, z), Blocks.OBSIDIAN);
            }
        }
        noBlockBlast(h, Vec3.atCenterOf(h.absolutePos(AT.west(4))), 6F);
        h.runAfterDelay(20, () -> {
            h.assertBlockPresent(ModFluidNetBlocks.red_barrel.get(), AT);
            done(h);
        });
    }

    //: helpers -----------------------------------------------------------------------------------

    private static void floor(GameTestHelper h) {
        clear(h);
        for (BlockPos p : BlockPos.betweenClosed(AT.offset(-30, -1, -30), AT.offset(30, -1, 30))) {
            h.setBlock(p, Blocks.OBSIDIAN);
        }
    }

    private static void barrel(GameTestHelper h, BlockPos at, FluidType fluid, int fill) {
        h.setBlock(at, ModFluidNetBlocks.barrel_steel.get());
        TileEntityBarrel barrel = h.getBlockEntity(at);
        barrel.tank.setTankType(fluid);
        barrel.tank.setFill(fill);
    }

    private static BlockPos machine(GameTestHelper h, BlockMultiblockCore block) {
        BlockPos core = h.absolutePos(AT);
        h.setBlock(AT, block.defaultBlockState().setValue(BlockMultiblockCore.FACING, Direction.NORTH));
        block.fillSpace(h.getLevel(), core, Direction.NORTH);
        return core;
    }

    /** As the frag grenade: hurts, breaks no blocks. */
    private static void noBlockBlast(GameTestHelper h, Vec3 at, float size) {
        new ExplosionAEF(h.getLevel(), at.x, at.y, at.z, size).setEntityProcessor(new EntityProcessorCross())
                .setPlayerProcessor(new PlayerProcessorStandard()).explode();
    }

    private static void burst(GameTestHelper h, Block container) {
        int[] most = new int[2];
        h.onEachTick(() -> {
            most[0] = Math.max(most[0], count(h, EntityChemical.class));
            most[1] = Math.max(most[1], count(h, FireLingeringEntity.class));
        });
        h.runAfterDelay(60, () -> {
            h.assertBlockNotPresent(container, AT);
            h.assertTrue(most[0] >= 6, "fuel thrown out in " + most[0] + " globs");
            h.assertTrue(most[1] >= 5, "burning pools: " + most[1]);
            done(h);
        });
    }

    private static <T extends Entity> int count(GameTestHelper h, Class<T> type) {
        return h.getLevel().getEntitiesOfClass(type, box(h)).size();
    }

    private static AABB box(GameTestHelper h) {
        return new AABB(h.absolutePos(AT)).inflate(45);
    }

    private static void clear(GameTestHelper h) {
        List<Entity> left = h.getLevel().getEntitiesOfClass(Entity.class, box(h),
                e -> e instanceof EntityChemical || e instanceof FireLingeringEntity || e instanceof EntityPrimedExplosive);
        left.forEach(Entity::discard);
    }

    private static void done(GameTestHelper h) {
        clear(h);
        h.succeed();
    }
}
