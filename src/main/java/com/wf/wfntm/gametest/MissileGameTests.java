package com.wf.wfntm.gametest;

import com.hbm.api.entity.IRadarDetectableNT.RadarScanParams;
import com.hbm.api.entity.RadarEntry;
import com.hbm.blocks.ModCustomMissileBlocks;
import com.hbm.blocks.machine.ModMachineBlocks;
import com.hbm.entity.effect.EntityBlackHole;
import com.hbm.handler.MissileStruct;
import com.hbm.items.ModCustomMissileItems;
import com.hbm.items.ModMissileItems;
import com.hbm.items.weapon.ItemCustomMissile;
import com.hbm.tileentity.bomb.TileEntityCompactLauncher;
import com.hbm.tileentity.bomb.TileEntityLaunchPad;
import com.hbm.tileentity.bomb.TileEntityLaunchPadBase;
import com.hbm.tileentity.machine.TileEntityMachineRadarNT;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.missile.NtmMissiles;
import com.wf.wflib.missile.api.MissileEntity;
import com.wf.wflib.missile.api.MissileModels;
import com.wf.wflib.warhead.api.Warheads;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MissileGameTests {

    private static final BlockPos PAD = new BlockPos(10, 1, 10);
    private static final BlockPos LAUNCHER = new BlockPos(40, 1, 40);

    private MissileGameTests() {
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "missile_pad")
    public static void everyPadMissileIsWflib(GameTestHelper helper) {
        TileEntityLaunchPad pad = pad(helper);
        int x = helper.absolutePos(PAD).getX() + 300;
        int z = helper.absolutePos(PAD).getZ();
        List<String> wrong = new ArrayList<>();
        for (Item item : List.copyOf(TileEntityLaunchPadBase.missiles.keySet())) {
            pad.inventory.setStackInSlot(0, new ItemStack(item));
            Entity e = pad.instantiateMissile(x, z);
            if (!(e instanceof MissileEntity m) || !WfNtm.MOD_ID.equals(m.getModelId().getNamespace())
                    || MissileModels.dimensions(m.getModelId()).y <= 1.0D
                    || !m.getPersistentData().getString(WfNtm.MOD_ID + ".radar_name").startsWith("radar.target.")) {
                wrong.add(item + " -> " + e);
            }
        }
        helper.assertTrue(wrong.isEmpty(), "not WFLib with an NTM body and blip: " + wrong);
        helper.succeed();
    }

    /** Over open ground a missile keeps its tier's altitude; a mountain in its way lifts it over, one elsewhere does not. */
    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "missile_altitude")
    public static void padMissilesCruiseOverMountains(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        TileEntityLaunchPad pad = pad(helper);
        BlockPos at = helper.absolutePos(PAD);
        pad.inventory.setStackInSlot(0, new ItemStack(ModMissileItems.missile_generic.get()));
        double open = ((MissileEntity) pad.instantiateMissile(at.getX() + 60, at.getZ())).flight().getCruiseAltitude();
        BlockPos top = new BlockPos(at.getX() + 32, 200, at.getZ());
        BlockPos.betweenClosed(top.offset(-8, 0, -1), top.offset(8, 0, 1))
                .forEach(p -> level.setBlockAndUpdate(p, Blocks.STONE.defaultBlockState()));
        double over = ((MissileEntity) pad.instantiateMissile(at.getX() + 60, at.getZ())).flight().getCruiseAltitude();
        double past = ((MissileEntity) pad.instantiateMissile(at.getX(), at.getZ() + 60)).flight().getCruiseAltitude();
        BlockPos.betweenClosed(top.offset(-8, 0, -1), top.offset(8, 0, 1)).forEach(p -> level.removeBlock(p, false));
        helper.assertTrue(open == 150 && past == 150 && over > 230, "cruise " + open + ", " + past + " past, " + over
                + " over the mountain");
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "missile_custom")
    public static void customMissileIsWflib(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        TileEntityCompactLauncher launcher = new TileEntityCompactLauncher(helper.absolutePos(LAUNCHER),
                ModCustomMissileBlocks.compact_launcher.get().defaultBlockState());
        launcher.setLevel(level);
        launcher.inventory.setStackInSlot(TileEntityCompactLauncher.SLOT_MISSILE, ItemCustomMissile.buildMissile(
                ModCustomMissileItems.mp_chip_1.get(), ModCustomMissileItems.mp_warhead_10_he.get(),
                ModCustomMissileItems.mp_fuselage_10_kerosene.get(), ModCustomMissileItems.mp_stability_10_flat.get(),
                ModCustomMissileItems.mp_thruster_10_kerosene.get()));

        launcher.launchTo(helper.absolutePos(LAUNCHER).getX() + 300, helper.absolutePos(LAUNCHER).getZ());

        List<MissileEntity> launched = level.getEntitiesOfClass(MissileEntity.class,
                new AABB(launcher.getBlockPos()).inflate(8D));
        helper.assertTrue(launched.size() == 1, "expected one WFLib missile, found " + launched.size());
        MissileEntity m = launched.get(0);
        helper.assertTrue(NtmMissiles.CUSTOM_LOOK.equals(m.getLook()), "custom missile not drawn from its parts");
        MissileStruct struct = MissileStruct.CODEC.parse(NbtOps.INSTANCE, m.getLookData().get(NtmMissiles.STRUCT))
                .getOrThrow();
        helper.assertTrue(struct.warhead() == ModCustomMissileItems.mp_warhead_10_he.get(), "parts not carried");
        helper.assertTrue(Warheads.rl("standard").equals(m.fuze().getDetonationId())
                        && m.fuze().getBlastSize() == struct.warhead().warheadStrength(),
                "HE warhead not WFLib standard at part strength");
        helper.assertTrue(m.motor().getFuel() > 0, "fuselage fuel / thruster burn not carried");
        m.leaveWorld();
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "missile_payload")
    public static void ntmPayloadRidesWflibFuze(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MissileEntity m = padMissile(helper, ModMissileItems.missile_bhole.get());
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(PAD)).add(0D, 40D, 0D);

        m.fuze().detonate(at, false);

        List<EntityBlackHole> holes = level.getEntitiesOfClass(EntityBlackHole.class, new AABB(at, at).inflate(4D));
        helper.assertTrue(holes.size() == 1, "NTM black hole payload did not fire");
        holes.forEach(Entity::discard);
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "missile_radar")
    public static void ntmRadarSeesWflibMissiles(GameTestHelper helper) {
        RadarScanParams params = new RadarScanParams(true, false, false, false);
        RadarEntry generic = scan(padMissile(helper, ModMissileItems.missile_generic.get()), params);
        helper.assertTrue(generic != null && "radar.target.tier1".equals(generic.unlocalizedName),
                "generic missile blip wrong");
        RadarEntry decoy = scan(padMissile(helper, ModMissileItems.missile_decoy.get()), params);
        helper.assertTrue(decoy != null && "radar.target.tier4".equals(decoy.unlocalizedName),
                "decoy no longer poses as tier 4");
        helper.assertTrue(scan(padMissile(helper, ModMissileItems.missile_stealth.get()), params) == null,
                "stealth missile on NTM radar");
        helper.succeed();
    }

    @Nullable
    private static RadarEntry scan(MissileEntity m, RadarScanParams params) {
        TileEntityMachineRadarNT.Scan scan = new TileEntityMachineRadarNT.Scan(m, null, params);
        for (Function<TileEntityMachineRadarNT.Scan, RadarEntry> converter : TileEntityMachineRadarNT.converters) {
            RadarEntry entry = converter.apply(scan);
            if (entry != null) {
                return entry;
            }
        }
        return null;
    }

    private static MissileEntity padMissile(GameTestHelper helper, Item item) {
        TileEntityLaunchPad pad = pad(helper);
        pad.inventory.setStackInSlot(0, new ItemStack(item));
        return (MissileEntity) pad.instantiateMissile(helper.absolutePos(PAD).getX() + 300,
                helper.absolutePos(PAD).getZ());
    }

    private static TileEntityLaunchPad pad(GameTestHelper helper) {
        TileEntityLaunchPadBase.registerLaunchables();
        TileEntityLaunchPad pad = new TileEntityLaunchPad(helper.absolutePos(PAD),
                ModMachineBlocks.launch_pad.get().defaultBlockState());
        pad.setLevel(helper.getLevel());
        return pad;
    }
}
