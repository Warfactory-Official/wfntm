package com.wf.wfntm.gametest;

import com.hbm.blocks.multiblock.MultiblockHandlerXR;
import com.hbm.inventory.RecipesCommon.AStack;
import com.hbm.inventory.recipes.AssemblyMachineRecipes;
import com.hbm.inventory.recipes.loader.GenericRecipe;
import com.wf.combinedassault.vehicle.api.VehicleCatalogue;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.plant.VehiclePlant;
import com.wf.wfntm.plant.VehiclePlantTile;
import com.wf.wfntm.plant.VehicleRecipes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class VehiclePlantGameTests {

    private static final BlockPos CORE = new BlockPos(40, 2, 40);
    private static final String TANK = "wfntm.vehicle.m1a2";

    private VehiclePlantGameTests() {
    }

    private static VehiclePlantTile plant(GameTestHelper helper, VehiclePlant.Kind kind, Direction facing, String recipe) {
        BlockPos core = helper.absolutePos(CORE);
        MultiblockHandlerXR.placeAssembled(helper.getLevel(), core, kind.block().get(), facing);
        VehiclePlantTile plant = (VehiclePlantTile) helper.getLevel().getBlockEntity(core);
        CompoundTag pick = new CompoundTag();
        pick.putInt("index", 0);
        pick.putString("selection", recipe);
        plant.receiveControl(pick);
        return plant;
    }

    private static GenericRecipe supply(GameTestHelper helper, VehiclePlantTile plant) {
        GenericRecipe recipe = plant.module.getRecipe();
        helper.assertTrue(recipe != null, "recipe " + plant.module.recipe + " did not load");
        for (int i = 0; i < recipe.inputItem.length; i++) {
            AStack part = recipe.inputItem[i];
            ItemStack stack = part.getCyclingDisplayStack().copyWithCount(part.stacksize);
            helper.assertTrue(plant.isItemValidForSlot(4 + i, stack), "slot " + i + " refuses its part " + stack);
            plant.setItem(4 + i, stack);
        }
        plant.power = recipe.power * 100;
        return recipe;
    }

    private static List<AbstractVehicle> onBed(GameTestHelper helper) {
        return helper.getLevel().getEntitiesOfClass(AbstractVehicle.class, new AABB(helper.absolutePos(CORE)).inflate(16));
    }

    /** Whole build with every rule on the way, in two directions. */
    private static void build(GameTestHelper helper, VehiclePlant.Kind kind, Direction facing, String vehicle) {
        VehiclePlantTile plant = plant(helper, kind, facing, vehicle);
        GenericRecipe recipe = supply(helper, plant);
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(plant.module.progress > 0, "build did not start");
                    plant.module.progress = 0.5;
                    plant.power = 0;
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(plant.module.progress == 0.5, "power cut: progress " + plant.module.progress);
                    helper.spawnWithNoFreeWill(EntityType.PIG, CORE.above());
                    plant.power = recipe.power * 100;
                    plant.module.progress = 0.99999;
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(plant.blocked && onBed(helper).isEmpty(), "finished onto a pig");
                    helper.killAllEntitiesOfClass(net.minecraft.world.entity.animal.Pig.class);
                    helper.setBlock(CORE.above(2), Blocks.STONE);
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(plant.blocked && onBed(helper).isEmpty(), "finished into a block");
                    helper.setBlock(CORE.above(2), Blocks.AIR);
                    plant.power = recipe.power * 100;
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    List<AbstractVehicle> built = onBed(helper);
                    helper.assertTrue(built.size() == 1, "vehicles on the bed: " + built.size());
                    float turn = net.minecraft.util.Mth.wrapDegrees(built.get(0).getYRot() - facing.toYRot());
                    helper.assertTrue(Math.abs(turn) < 1, "vehicle turned by " + turn);
                    helper.assertTrue(plant.getItem(4).isEmpty(), "parts not used up");
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    double above = onBed(helper).get(0).getY() - plant.getBlockPos().getY() - VehiclePlant.BED;
                    helper.assertTrue(Math.abs(above) < 0.1, "stands " + above + " above the bed");
                    supply(helper, plant);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(plant.blocked && plant.module.progress == 0, "started a second one under the first");
                    onBed(helper).forEach(AbstractVehicle::discard);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "vehicle_plant_south")
    public static void buildsTankSouth(GameTestHelper helper) {
        build(helper, VehiclePlant.Kind.GROUND, Direction.SOUTH, TANK);
    }

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "vehicle_plant_west")
    public static void buildsTankWest(GameTestHelper helper) {
        build(helper, VehiclePlant.Kind.GROUND, Direction.WEST, TANK);
    }

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "aircraft_hall_helicopter")
    public static void buildsHelicopter(GameTestHelper helper) {
        build(helper, VehiclePlant.Kind.AIRCRAFT, Direction.SOUTH, "wfntm.vehicle.uh1d");
    }

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "aircraft_hall_plane")
    public static void buildsPlane(GameTestHelper helper) {
        build(helper, VehiclePlant.Kind.AIRCRAFT, Direction.WEST, "wfntm.vehicle.a10");
    }

    /** Parts by pipe on a long side, HE at the same cell, none on the bed's ends. */
    @GameTest(template = "empty_80", batch = "vehicle_plant_ports")
    public static void takesPartsAndPowerAtTheSides(GameTestHelper helper) {
        ports(helper, VehiclePlant.Kind.GROUND, TANK, 4, 6);
    }

    @GameTest(template = "empty_80", batch = "aircraft_hall_ports")
    public static void hallTakesPartsAndPowerAtTheSides(GameTestHelper helper) {
        ports(helper, VehiclePlant.Kind.AIRCRAFT, "wfntm.vehicle.a10", 18, 12);
    }

    private static void ports(GameTestHelper helper, VehiclePlant.Kind kind, String recipe, int out, int along) {
        VehiclePlantTile plant = plant(helper, kind, Direction.SOUTH, recipe);
        BlockPos side = plant.getBlockPos().relative(Direction.WEST, out).south(3), end = plant.getBlockPos().south(along);
        VehiclePlant block = kind.block().get();
        helper.assertTrue(block.canConnect(helper.getLevel(), side, com.hbm.lib.ForgeDirection.WEST), "no HE port on the side");
        helper.assertTrue(!block.canConnect(helper.getLevel(), end, com.hbm.lib.ForgeDirection.SOUTH), "HE port on the ramp");
        var items = helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, side, Direction.WEST);
        helper.assertTrue(items != null, "no item port on the side");
        AStack part = plant.module.getRecipe().inputItem[0];
        ItemStack left = items.insertItem(0, part.getCyclingDisplayStack().copyWithCount(part.stacksize), false);
        helper.assertTrue(left.isEmpty() && plant.getItem(4).getCount() == part.stacksize, "part not taken: " + left);
        helper.succeed();
    }

    /** The hall whichever way it faces: flat floor, solid sides and workshop, open front and sky; gone whole when a wall breaks. */
    @GameTest(template = "empty_80", batch = "aircraft_hall_shape")
    public static void hallIsSolidWhereItLooksIt(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos core = helper.absolutePos(CORE);
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            VehiclePlant block = VehiclePlant.Kind.AIRCRAFT.block().get();
            MultiblockHandlerXR.placeAssembled(level, core, block, facing);
            Direction left = facing.getCounterClockWise();
            for (int side : new int[]{-1, 1}) {
                shape(helper, facing, core.relative(facing, 12).relative(left, 13 * side), VehiclePlant.BED);
                shape(helper, facing, core.relative(facing, -16).relative(left, 13 * side), VehiclePlant.BED);
                shape(helper, facing, core.relative(facing, 12).relative(left, 18 * side).above(), 1);
                shape(helper, facing, core.relative(facing, 12).relative(left, 14 * side).above(2), 0);
                shape(helper, facing, core.relative(facing, -17).relative(left, 14 * side).above(5), 1);
                shape(helper, facing, core.relative(facing, -24).relative(left, 3 * side).above(3), 1);
                shape(helper, facing, core.relative(facing, -14).relative(left, 14 * side), 0);
                BlockPos port = core.relative(facing, 5).relative(left, 18 * side);
                helper.assertTrue(block.canConnect(level, port, com.hbm.lib.ForgeDirection.getOrientation(side > 0 ? left : left.getOpposite())),
                        facing + ": no HE port on side " + side);
            }
            shape(helper, facing, core.above(), 0);
            shape(helper, facing, core.relative(facing, 13), 0);
            level.destroyBlock(core.relative(facing, -20).above(5), false);
            for (BlockPos pos : BlockPos.betweenClosed(core.offset(-25, 0, -25), core.offset(25, 6, 25))) {
                helper.assertTrue(!level.getBlockState(pos).is(block), facing + ": left over at " + pos);
            }
        }
        helper.succeed();
    }

    /** {@code height} 0 = nothing of the hall there. */
    private static void shape(GameTestHelper helper, Direction facing, BlockPos pos, double height) {
        var state = helper.getLevel().getBlockState(pos);
        boolean hall = state.is(VehiclePlant.Kind.AIRCRAFT.block().get());
        double is = hall ? state.getCollisionShape(helper.getLevel(), pos).max(Direction.Axis.Y) : 0;
        helper.assertTrue(is == height, facing + " " + pos.subtract(helper.absolutePos(CORE)) + ": " + is + " high, not " + height);
    }

    /** Every part: made by NTM's assembly machine out of things that exist. */
    @GameTest(template = "empty_80", batch = "vehicle_plant_parts")
    public static void partsAreMadeAndUsed(GameTestHelper helper) {
        for (var part : VehiclePlant.PARTS) {
            GenericRecipe recipe = AssemblyMachineRecipes.INSTANCE.getRecipe("wfntm." + part.getId().getPath());
            helper.assertTrue(recipe != null && recipe.outputItem[0].is(part.get()), "no recipe makes " + part.getId());
            for (AStack material : recipe.inputItem) {
                ItemStack stack = material.getCyclingDisplayStack();
                helper.assertTrue(!stack.isEmpty() && material.stacksize <= stack.getMaxStackSize()
                        && !stack.is(net.minecraft.world.item.Items.BARRIER)
                        && material.matchesRecipe(stack.copyWithCount(material.stacksize), false), part.getId() + ": material " + stack);
            }
        }
        helper.assertTrue(VehiclePlant.PARTS.size() == 102, "parts: " + VehiclePlant.PARTS.size());
        helper.succeed();
    }

    /** Every row: a known vehicle that fits, parts that exist and fit their slots. */
    @GameTest(template = "empty_80", batch = "vehicle_plant_recipes")
    public static void recipesAreWhole(GameTestHelper helper) {
        List<GenericRecipe> plant = VehicleRecipes.GROUND.typedRows(), hall = VehicleRecipes.AIRCRAFT.typedRows();
        List<GenericRecipe> ntm = AssemblyMachineRecipes.INSTANCE.typedRows().stream()
                .filter(r -> r.getInternalName().startsWith("wfntm.vehicle.")).toList();
        helper.assertTrue(plant.size() == 27 && hall.size() == 18 && ntm.size() == 16,
                "rows: " + plant.size() + ", " + hall.size() + ", " + ntm.size());
        for (GenericRecipe recipe : java.util.stream.Stream.of(plant, hall, ntm).flatMap(List::stream).toList()) {
            ResourceLocation vehicle = VehicleRecipes.vehicle(recipe);
            helper.assertTrue(vehicle != null && VehicleCatalogue.isKnown(vehicle), recipe.getInternalName() + ": no vehicle " + vehicle);
            VehiclePlant.Kind kind = plant.contains(recipe) ? VehiclePlant.Kind.GROUND : VehiclePlant.Kind.AIRCRAFT;
            helper.assertTrue(ntm.contains(recipe) || kind.block().get().origin(BlockPos.ZERO, Direction.SOUTH, vehicle) != null,
                    vehicle + " does not fit the bed");
            helper.assertTrue(recipe.inputItem.length <= 12, vehicle + ": too many parts");
            for (AStack part : recipe.inputItem) {
                ItemStack stack = part.getCyclingDisplayStack();
                helper.assertTrue(!stack.isEmpty() && part.stacksize <= stack.getMaxStackSize() && !stack.is(net.minecraft.world.item.Items.BARRIER)
                                && part.matchesRecipe(stack.copyWithCount(part.stacksize), false),
                        vehicle + ": part " + stack + " x" + part.stacksize);
            }
        }
        helper.assertTrue(AssemblyMachineRecipes.INSTANCE.getRecipe("wfntm.vehicle_plant") != null
                && AssemblyMachineRecipes.INSTANCE.getRecipe("wfntm.aircraft_hall") != null, "no recipe for a plant");
        helper.succeed();
    }
}
