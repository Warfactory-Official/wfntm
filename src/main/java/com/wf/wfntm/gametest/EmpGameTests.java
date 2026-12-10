package com.wf.wfntm.gametest;

import com.hbm.api.energymk2.EnergyLocks;
import com.hbm.api.energymk2.IBatteryItem;
import com.hbm.blocks.machine.ModMachineBlocks;
import com.hbm.entity.logic.EntityEMP;
import com.hbm.explosion.ExplosionNukeGeneric;
import com.hbm.gametest.FoldedTestSupport;
import com.hbm.gametest.PortedBattery;
import com.hbm.inventory.recipes.ChemicalPlantRecipes;
import com.hbm.items.ModFinalConsumableItems;
import com.hbm.module.machine.ModuleMachineBase;
import com.hbm.tileentity.machine.TileEntityMachineBattery;
import com.hbm.tileentity.machine.TileEntityMachineChemicalFactory;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.warhead.api.EMPWarhead;
import dev.golem.core.world.Protection;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EmpGameTests {

    private static final BlockPos FACTORY = new BlockPos(10, 1, 10);
    private static final BlockPos BATTERY = new BlockPos(4, 1, 4);

    private EmpGameTests() {
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "emp_pulse")
    public static void wflibEmpHitsNtmMachines(GameTestHelper helper) {
        ChemicalPlantRecipes.INSTANCE.registerRecipes();
        TileEntityMachineChemicalFactory factory = factory(helper);
        factory.power = 1_000_000L;
        for (ModuleMachineBase module : factory.chemplantModule) {
            module.recipe = "chem.hydrogen";
            module.progress = 0.5D;
        }
        TileEntityMachineBattery battery = battery(helper);
        battery.power = 1_000_000L;
        ItemStack cell = chargedPotato();
        battery.inventory.setStackInSlot(0, cell);

        EMPWarhead.pulse(helper.getLevel(), Vec3.atCenterOf(helper.absolutePos(FACTORY)), 24, 1);

        helper.assertTrue(factory.power == 0L, "factory power not drained: " + factory.power);
        for (ModuleMachineBase module : factory.chemplantModule) {
            helper.assertTrue("null".equals(module.recipe) && module.progress == 0D,
                    "lane " + module.index + " kept recipe " + module.recipe + " at " + module.progress);
        }
        helper.assertTrue(battery.power == 0L, "battery block not drained: " + battery.power);
        ItemStack held = battery.inventory.getStackInSlot(0);
        helper.assertTrue(((IBatteryItem) held.getItem()).getCharge(held) == 0L, "battery item not drained");
        helper.assertTrue(EnergyLocks.locked(factory) && EnergyLocks.locked(battery), "charge not locked");
        helper.runAfterDelay(25, () -> {
            helper.assertFalse(EnergyLocks.locked(factory), "1 s charge lock still held after 25 ticks");
            helper.succeed();
        });
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "emp_blast")
    public static void ntmEmpBlastIsWflibEmp(GameTestHelper helper) {
        TileEntityMachineBattery battery = battery(helper);
        battery.power = 1_000_000L;

        ExplosionNukeGeneric.empBlast(helper.getLevel(), Protection.Source.NONE, helper.absolutePos(BATTERY.above()), 20);

        helper.assertTrue(battery.power == 0L, "empBlast did not drain: " + battery.power);
        helper.assertTrue(EnergyLocks.locked(battery), "empBlast did not lock charging");
        helper.assertBlockPresent(ModMachineBlocks.machine_battery.get(), BATTERY);
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "emp_field")
    public static void ntmEmpFieldIsTakenOver(GameTestHelper helper) {
        TileEntityMachineBattery battery = battery(helper);
        battery.power = 1_000_000L;
        EntityEMP field = new EntityEMP(helper.getLevel());
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(BATTERY.above(2)));
        field.setPos(at.x, at.y, at.z);
        helper.getLevel().addFreshEntity(field);

        helper.runAfterDelay(3, () -> {
            helper.assertTrue(field.isRemoved(), "NTM EMP field kept running");
            helper.assertTrue(battery.power == 0L, "field takeover did not drain: " + battery.power);
            helper.assertTrue(EnergyLocks.locked(battery), "field takeover did not lock charging");
            helper.succeed();
        });
    }

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "emp_lock")
    public static void lockedMachineGetsNoNetworkPower(GameTestHelper helper) {
        for (int x = 6; x <= 14; x++) helper.setBlock(new BlockPos(x, 1, 6), ModMachineBlocks.red_cable.get());
        TileEntityMachineBattery source = PortedBattery.place(helper.getLevel(), helper.absolutePos(new BlockPos(6, 1, 5)));
        source.redLow = (short) TileEntityMachineBattery.MODE_OUTPUT;
        source.redHigh = (short) TileEntityMachineBattery.MODE_OUTPUT;
        source.power = source.getMaxPower();
        BlockPos sinkAt = new BlockPos(14, 1, 7);
        TileEntityMachineBattery sink = PortedBattery.place(helper.getLevel(), helper.absolutePos(sinkAt));
        sink.redLow = (short) TileEntityMachineBattery.MODE_INPUT;
        sink.redHigh = (short) TileEntityMachineBattery.MODE_INPUT;
        sink.power = 0L;

        EMPWarhead.pulse(helper.getLevel(), Vec3.atCenterOf(helper.absolutePos(sinkAt)), 1, 2);

        helper.runAfterDelay(20, () -> helper.assertTrue(sink.power == 0L, "locked receiver took " + sink.power + " HE"));
        helper.runAfterDelay(80, () -> {
            helper.assertTrue(sink.power > 0L, "receiver still dry after its 2 s lock expired");
            helper.succeed();
        });
    }

    private static TileEntityMachineChemicalFactory factory(GameTestHelper helper) {
        FoldedTestSupport.assemble(helper, ModMachineBlocks.machine_chemical_factory.get(), FACTORY);
        if (helper.getBlockEntity(FACTORY) instanceof TileEntityMachineChemicalFactory factory) return factory;
        throw new GameTestAssertException("Chemical Factory core BlockEntity was not created");
    }

    private static TileEntityMachineBattery battery(GameTestHelper helper) {
        helper.setBlock(BATTERY, ModMachineBlocks.machine_battery.get());
        if (helper.getBlockEntity(BATTERY) instanceof TileEntityMachineBattery battery) return battery;
        throw new GameTestAssertException("battery BlockEntity was not created");
    }

    private static ItemStack chargedPotato() {
        ItemStack stack = new ItemStack(ModFinalConsumableItems.battery_potato.get());
        IBatteryItem battery = (IBatteryItem) stack.getItem();
        battery.setCharge(stack, battery.getMaxCharge(stack));
        return stack;
    }
}
