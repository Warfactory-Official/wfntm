package com.wf.wfntm.turret;

import com.hbm.tileentity.turret.TileEntityTurretBaseNT;
import com.wf.combinedassault.vehicleai.VehicleAI;
import com.wf.combinedassault.vehicleai.TargetClasses;
import com.wf.combinedassault.pack.CommonAssetsManager;
import com.wf.combinedassault.vehicle.item.VehicleSpawnItem;
import com.wf.combinedassault.vehicle.data.BaseVehicleData;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import net.minecraft.world.SimpleContainer;
import com.wf.combinedassault.weapon.WeaponContent;
import com.wf.combinedassault.weapon.part.WeaponUnit;
import com.wf.wfntm.convert.NtmConversions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * hbm turret blocks -> CA emplacements {@code wfntm:<name>}: block items -> spawn items; placed turrets on their first
 * server tick -> vehicle at the pad centre with ammo, power, on / off, target flags, chip (whitelist), kill tally,
 * mob filter.
 * A turret whose def is not in the pack roster stays NTM.
 */
public final class NtmTurretConversion {

    static final List<String> TURRETS = List.of("chekhov", "friendly", "jeremy", "tauon", "richard", "howard",
            "howard_damaged", "maxwell", "fritz", "sentry", "sentry_damaged", "arty", "himars");
    /** Worldgen ruins: hostile to everything alive, never off, endless ammo. */
    static final Set<String> DAMAGED = Set.of("howard_damaged", "sentry_damaged");
    private static final String STATION = "turret";

    private NtmTurretConversion() {
    }

    public static void init() {
        NtmConversions.register(stack -> stack.getItem() instanceof BlockItem block ? def(blockName(block))
                .map(d -> VehicleSpawnItem.of(d.getVehicleId())
                        .copyWithCount(stack.getCount())).orElse(null) : null);
        TileEntityTurretBaseNT.REPLACE.register(NtmTurretConversion::replace);
    }

    /** Turrets whose def the CA roster holds. */
    public static List<String> loadedTurrets() {
        return TURRETS.stream().filter(n -> def(n).isPresent()).toList();
    }

    @Nullable
    private static String blockName(BlockItem item) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(item.getBlock());
        return "hbm".equals(id.getNamespace()) && id.getPath().startsWith("turret_") ? id.getPath().substring(7) : null;
    }

    private static Optional<BaseVehicleData> def(@Nullable String name) {
        return name == null || !TURRETS.contains(name) ? Optional.empty()
                : CommonAssetsManager.vehicleDataManager().getVehicleData(NtmTurrets.rl(name));
    }

    private static boolean replace(TileEntityTurretBaseNT turret) {
        if (!(turret.getLevel() instanceof ServerLevel level)) {
            return false;
        }
        ResourceLocation block = BuiltInRegistries.BLOCK.getKey(turret.getBlockState().getBlock());
        String name = block.getPath().startsWith("turret_") ? block.getPath().substring(7) : null;
        Optional<BaseVehicleData> data = "hbm".equals(block.getNamespace()) ? def(name) : Optional.empty();
        if (data.isEmpty()) {
            return false;
        }
        BlockPos pos = turret.getBlockPos();
        Vec3 at = Vec3.atLowerCornerOf(pos).add(turret.getHorizontalOffset());
        AbstractVehicle vehicle = data.get().construct(level, at, 0, 0);
        vehicle.setDisplayId(data.get().getVehicleId());
        // parts are rebuilt on add: station settings only after it
        level.addFreshEntity(vehicle);
        carry(turret, vehicle, DAMAGED.contains(name));
        for (int i = 0; i < turret.inventory.getSlots(); i++) {
            turret.inventory.setStackInSlot(i, ItemStack.EMPTY);
        }
        level.removeBlock(pos, false);
        return true;
    }

    private static void carry(TileEntityTurretBaseNT turret, AbstractVehicle vehicle, boolean damaged) {
        vehicle.setEnergy(turret.getPower());
        NtmTurret ntm = (NtmTurret) vehicle;
        ntm.chip().setItem(0, turret.inventory.getStackInSlot(0).copy());
        ntm.setKills(turret.stattrak);
        NonNullList<ItemStack> hold = vehicle.getItemStacks();
        SimpleContainer upgrades = ntm.upgrades();
        int held = 0;
        int upgrade = 0;
        for (int i = TileEntityTurretBaseNT.SLOT_AMMO_FIRST; i <= TileEntityTurretBaseNT.SLOT_AMMO_LAST; i++) {
            ItemStack stack = turret.inventory.getStackInSlot(i);
            if (stack.isEmpty()) {
                continue;
            }
            ItemStack converted = Optional.ofNullable(NtmConversions.convert(stack)).orElse(stack).copy();
            if (upgrade < upgrades.getContainerSize() && NtmTurrets.upgrade(converted)) {
                upgrades.setItem(upgrade++, converted);
            } else if (held < hold.size()) {
                hold.set(held++, converted);
            }
        }
        if (damaged && held < hold.size()) {
            hold.set(held, new ItemStack(WeaponContent.AMMO_CREATIVE.get()));
        }
        WeaponUnit unit = vehicle.getPartUnit(STATION).orElse(null) instanceof WeaponUnit w ? w : null;
        VehicleAI fc = unit == null ? null : unit.vehicleAI();
        if (fc == null) {
            return;
        }
        fc.setMode(damaged || turret.isOn ? VehicleAI.Mode.AUTO : VehicleAI.Mode.OFF);
        if (damaged) {
            return;
        }
        set(fc, TargetClasses.PLAYERS, turret.targetPlayers);
        set(fc, TargetClasses.PASSIVE, turret.targetAnimals);
        set(fc, TargetClasses.HOSTILE, turret.targetMobs);
        set(fc, TargetClasses.MISSILES, turret.targetMachines);
        set(fc, TargetClasses.AUTONOMOUS, turret.targetMachines);
        set(fc, NtmTurrets.MACHINES, turret.targetMachines);
        turret.mobFilter.forEach(id -> ntm.filter().add(ResourceLocation.parse(id)));
        ntm.setBlacklist(turret.isBlacklistMobFilter);
    }

    private static void set(VehicleAI fc, ResourceLocation id, boolean on) {
        if (fc.classes().contains(id) != on) {
            fc.toggle(id);
        }
    }
}
