package com.wf.wfntm.gametest;

import com.hbm.entity.effect.EntityFireLingering;
import com.hbm.inventory.fluid.Fluids;
import com.hbm.items.ModAmmoItems;
import com.hbm.items.ModFluidItems;
import com.wf.mineassault.gun.Cells;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.gun.NtmFlamers;
import com.wf.wflib.mist.api.spray.SprayStream;
import com.wf.wflib.mist.api.spray.Sprays;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** NTM flamer canisters + jets and NTM fluid containers on WFLib spray parcels / MA fluid cells. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SprayGameTests {

    private static final BlockPos AT = new BlockPos(40, 2, 40);

    private SprayGameTests() {
    }

    /** A diesel canister = 500 rounds, drained per round to empty. */
    @GameTest(template = "empty_80", timeoutTicks = 20, batch = "spray_cells")
    public static void canisterDrainsToEmpty(GameTestHelper helper) {
        ItemStack can = new ItemStack(ModAmmoItems.flame_diesel.get());
        FluidStack in = contents(can);
        helper.assertTrue(in.getAmount() == NtmFlamers.CANISTER && in.getFluid() == Fluids.DIESEL.getFluid(),
                "canister holds " + in);
        ItemStack after = Cells.FLUID.get(id("flame_canister")).drained(can, 300);
        helper.assertTrue(contents(after).getAmount() == 200, "after 300: " + contents(after));
        ItemStack dry = Cells.FLUID.get(id("flame_canister")).drained(after, 200);
        helper.assertTrue(contents(dry).isEmpty(), "dry: " + contents(dry));
        helper.succeed();
    }

    /** NTM fluid tank of water feeds an MA fluid cell, drained per mB. */
    @GameTest(template = "empty_80", timeoutTicks = 20, batch = "spray_cells")
    public static void ntmTankIsAFluidCell(GameTestHelper helper) {
        ItemStack s = ModFluidItems.fluid_tank.get().make(Fluids.WATER, 1000);
        FluidStack in = contents(s);
        helper.assertTrue(in.getAmount() == 1000 && in.getFluid() == Fluids.WATER.getFluid(), "tank holds " + in);
        ItemStack after = Cells.FLUID.get(id("ntm_container")).drained(s, 5);
        helper.assertTrue(contents(after).getAmount() == 995, "after 5 mB: " + contents(after));
        helper.succeed();
    }

    /** Flamer diesel jet through a husk: NTM bullet damage + NTM fire. */
    @GameTest(template = "empty_80", timeoutTicks = 80, batch = "spray_flamer")
    public static void flamerDieselBurnsAHusk(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Entity owner = mob(helper, EntityType.PIG, AT.west(5));
        Husk husk = (Husk) mob(helper, EntityType.HUSK, AT);
        float full = husk.getHealth();
        helper.startSequence()
                .thenExecuteFor(10, () -> Sprays.jet(level, new SprayStream(owner, 0, id("flame_flamer_diesel"), true,
                        null), Fluids.DIESEL.getFluid(), owner.position().add(0, 0.8, 0), new Vec3(1, 0, 0), 0F, 1))
                .thenWaitUntil(() -> helper.assertTrue(husk.getHealth() < full || !husk.isAlive(),
                        "husk unhurt: " + husk.getHealth()))
                .thenExecute(() -> {
                    owner.discard();
                    husk.discard();
                    helper.succeed();
                });
    }

    /** Daybreaker diesel canister onto the floor: blast + lingering diesel patch. */
    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "spray_daybreaker")
    public static void daybreakerCanisterLeavesAFirePatch(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos floor = AT.below();
        helper.setBlock(floor, Blocks.STONE);
        Entity owner = mob(helper, EntityType.PIG, AT.west(8));
        Vec3 from = helper.absoluteVec(Vec3.atCenterOf(AT.above(4)));
        Sprays.jet(level, new SprayStream(owner, 0, id("flame_daybreaker_diesel"), true, null),
                Fluids.DIESEL.getFluid(), from, new Vec3(0, -1, 0), 0F, 1);
        helper.succeedWhen(() -> {
            AABB around = new AABB(helper.absolutePos(AT)).inflate(4);
            helper.assertFalse(level.getEntitiesOfClass(EntityFireLingering.class, around).isEmpty(),
                    "no lingering fire under the canister");
            owner.discard();
        });
    }

    private static FluidStack contents(ItemStack s) {
        for (Cells.FluidSource f : Cells.FLUID.values()) {
            FluidStack c = f.contents(s);
            if (c != null) {
                return c;
            }
        }
        throw new AssertionError("no fluid source answers " + s);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path);
    }

    /** On the arena ground under {@code at}. */
    private static Entity mob(GameTestHelper helper, EntityType<? extends Mob> type, BlockPos at) {
        BlockPos abs = helper.absolutePos(at);
        int y = helper.getLevel().getHeight(Heightmap.Types.MOTION_BLOCKING, abs.getX(), abs.getZ());
        Mob mob = type.create(helper.getLevel());
        mob.moveTo(abs.getX() + 0.5, y, abs.getZ() + 0.5, 0F, 0F);
        mob.setNoAi(true);
        helper.getLevel().addFreshEntity(mob);
        return mob;
    }
}
