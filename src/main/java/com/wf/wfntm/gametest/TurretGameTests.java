package com.wf.wfntm.gametest;

import com.hbm.blocks.turret.ModTurretBlocks;
import com.hbm.inventory.fluid.Fluids;
import com.hbm.items.ModAmmoItems;
import com.hbm.items.ModUpgradeItems;
import com.hbm.items.machine.ItemMachineUpgrade.UpgradeType;
import com.hbm.tileentity.turret.TileEntityTurretBaseNT;
import com.wf.combinedassault.vehicleai.VehicleAI;
import com.wf.combinedassault.vehicleai.TargetClasses;
import com.wf.combinedassault.pack.CommonAssetsManager;
import com.wf.combinedassault.vehicle.data.BaseVehicleData;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.combinedassault.weapon.AbstractVehicleWeapon;
import com.wf.combinedassault.weapon.VehicleSprayJet;
import com.wf.combinedassault.weapon.part.WeaponUnit;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.turret.NtmTurretConversion;
import com.wf.wfntm.turret.NtmTurret;
import com.wf.wfntm.turret.NtmTurretItem;
import com.wf.wfntm.turret.NtmTurretMenu;
import com.wf.wfntm.turret.NtmTurrets;
import com.wf.wflib.ammo.api.AmmoItems;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Optional;
import com.hbm.entity.effect.EntityMist;
import com.hbm.items.weapon.ItemAmmoArty.ArtilleryShellType;
import com.wf.wfntm.ammo.NtmShells;
import com.wf.wflib.round.api.KineticPreset;
import com.wf.wflib.round.api.KineticPresets;
import com.wf.wflib.round.api.Rounds;
import net.minecraft.world.phys.AABB;

/** NTM turrets as CA emplacements: defs load, NTM mechanics on CA vehicle AI, placed-block conversion. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TurretGameTests {

    private static final BlockPos AT = new BlockPos(20, 1, 20);
    /** Zombie this far down +Z from the turret. */
    private static final int ZOMBIE_Z = 12;

    private TurretGameTests() {
    }

    private static AbstractVehicle spawn(GameTestHelper helper, String id) {
        Optional<BaseVehicleData> data = CommonAssetsManager.vehicleDataManager()
                .getVehicleData(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, id));
        helper.assertTrue(data.isPresent(), "wfntm:" + id + " not in the CA roster");
        AbstractVehicle v = data.get().construct(helper.getLevel(), ground(helper, AT), 0, 0);
        v.setDisplayId(data.get().getVehicleId());
        helper.getLevel().addFreshEntity(v);
        return v;
    }

    /** Top of the template floor at {@code rel}'s column. */
    private static Vec3 ground(GameTestHelper helper, BlockPos rel) {
        BlockPos abs = helper.absolutePos(rel);
        int y = helper.getLevel().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,
                abs.getX(), abs.getZ());
        return new Vec3(abs.getX() + 0.5, y, abs.getZ() + 0.5);
    }

    private static WeaponUnit station(AbstractVehicle v) {
        return (WeaponUnit) v.getPartUnit("turret").orElseThrow();
    }

    /** AUTO, hostile only, charged. */
    private static AbstractVehicleWeapon<?> arm(AbstractVehicle v) {
        VehicleAI fc = station(v).vehicleAI();
        fc.classes().clear();
        fc.toggle(TargetClasses.HOSTILE);
        fc.setMode(VehicleAI.Mode.AUTO);
        v.setEnergy(1.0e9f);
        return station(v).currentWeapon();
    }

    private static String why(AbstractVehicle v) {
        WeaponUnit u = station(v);
        VehicleAI fc = u.vehicleAI();
        AbstractVehicleWeapon<?> w = u.currentWeapon();
        return String.format("[mode %s target %s energy %.0f pivot %s pos %s ammo %d reload %s xrot %.1f yrot %.1f]",
                fc.mode(), fc.target(), v.getEnergy(), u.aimPivot(), v.position(), w.getRemainAmmo(), w.isReloading(),
                u.getXRot(), u.getYRot());
    }

    private static String zwhy(Zombie z) {
        return String.format("[zombie %s hp %.1f last %s removed %s]", z.position(), z.getHealth(),
                z.getLastDamageSource() == null ? null : z.getLastDamageSource().getMsgId(), z.getRemovalReason());
    }

    private static Zombie zombie(GameTestHelper helper) {
        return zombie(helper, ZOMBIE_Z);
    }

    private static Zombie zombie(GameTestHelper helper, int dz) {
        Zombie z = EntityType.ZOMBIE.create(helper.getLevel());
        Vec3 at = ground(helper, AT.offset(0, 0, dz));
        z.moveTo(at.x, at.y, at.z, 180, 0);
        z.setNoAi(true);
        // no sunburn: damage seen must be the turret's
        z.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(net.minecraft.world.item.Items.LEATHER_HELMET));
        z.setPersistenceRequired();
        helper.getLevel().addFreshEntity(z);
        return z;
    }

    @GameTest(template = "empty_80", timeoutTicks = 60, batch = "turret_defs")
    public static void everyTurretDefLoads(GameTestHelper helper) {
        net.minecraft.server.level.ServerPlayer player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(
                helper.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes(
                        "wfntm_turret_defs".getBytes()), "wfntm_turret_defs"));
        for (String id : NtmTurretConversion.loadedTurrets()) {
            AbstractVehicle v = spawn(helper, id);
            helper.assertTrue(station(v).vehicleAI() != null, id + " station has no vehicle_ai");
            // screen snapshot for every turret (HIMARS: no fluid handler)
            v.createMenu(1, player.getInventory(), player).broadcastChanges();
            v.discard();
        }
        helper.succeed();
    }

    /** spin_up 1 s: no round in the first 20 ticks, then .50 BMG kills the zombie. */
    @GameTest(template = "empty_80", timeoutTicks = 300, batch = "turret_chekhov")
    public static void chekhovSpinsUpThenKills(GameTestHelper helper) {
        AbstractVehicle v = spawn(helper, "chekhov");
        AbstractVehicleWeapon<?> gun = arm(v);
        gun.setRemainAmmo(100);
        gun.setLoadedRound(AmmoItems.stack(ResourceLocation.fromNamespaceAndPath("wflib", "12.7x99/ball"), 1));
        Zombie z = zombie(helper);
        long start = helper.getTick();
        long[] first = {-1};
        helper.onEachTick(() -> {
            if (first[0] < 0 && gun.shotCount() > 0) {
                first[0] = helper.getTick() - start;
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(!z.isAlive(), "zombie alive, first shot at " + first[0] + " " + why(v) + zwhy(z));
            helper.assertTrue(first[0] >= 20, "fired at tick " + first[0] + ", before the 20-tick spin-up " + why(v) + zwhy(z));
            helper.assertTrue(((NtmTurret) v).kills() == 1, "tally " + ((NtmTurret) v).kills());
            v.discard();
        });
    }

    /** NTM Tauon damage on the CA laser: one tau_uranium per beam tick. */
    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "turret_tauon")
    public static void tauonBurnsTauAmmo(GameTestHelper helper) {
        AbstractVehicle v = spawn(helper, "tauon");
        arm(v);
        v.getItemStacks().set(0, new ItemStack(ModAmmoItems.tau_uranium.get(), 8));
        Zombie z = zombie(helper);
        helper.succeedWhen(() -> {
            int left = v.getItemStacks().get(0).getCount();
            helper.assertTrue(z.getHealth() < z.getMaxHealth(), "zombie unhurt, tau left " + left);
            helper.assertTrue(left < 8, "no tau_uranium spent " + why(v) + zwhy(z));
            z.discard();
            v.discard();
        });
    }

    /** Fritz sprays NTM diesel through WFLib jets: NTM BURNING splash sets the target alight. */
    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "turret_fritz")
    public static void fritzDieselIgnites(GameTestHelper helper) {
        AbstractVehicle v = spawn(helper, "fritz");
        AbstractVehicleWeapon<?> gun = arm(v);
        int filled = ((VehicleSprayJet) gun).fill(new FluidStack(Fluids.DIESEL.getFluid(), 4000),
                IFluidHandler.FluidAction.EXECUTE);
        helper.assertTrue(filled == 4000, "tank took " + filled + " mB diesel");
        Zombie z = zombie(helper);
        helper.succeedWhen(() -> {
            helper.assertTrue(z.isOnFire() || !z.isAlive(), "zombie not burning " + why(v));
            z.discard();
            v.discard();
        });
    }

    /** Maxwell upgrades: overdrive tiers summed, capped at 27 (NTM getValidUpgrades). */
    @GameTest(template = "empty_80", timeoutTicks = 40, batch = "turret_maxwell")
    public static void maxwellModulesSum(GameTestHelper helper) {
        AbstractVehicle v = spawn(helper, "maxwell");
        var upgrades = ((NtmTurret) v).upgrades();
        helper.assertTrue(upgrades.getContainerSize() == 9, "maxwell has " + upgrades.getContainerSize() + " upgrade slots");
        ItemStack od = new ItemStack(ModUpgradeItems.upgrade_overdrive_3.get());
        for (int i = 0; i < 9; i++) {
            upgrades.setItem(i, od.copy());
        }
        int level = NtmTurrets.level((NtmTurret) v, UpgradeType.OVERDRIVE);
        v.discard();
        helper.assertTrue(level == 27, "overdrive level " + level + ", want 27 (9 x 3 capped)");
        helper.succeed();
    }

    /** Placed hbm Chekhov -> wfntm:chekhov on its first server tick, settings and ammo carried. */
    @GameTest(template = "empty_80", timeoutTicks = 40, batch = "turret_convert")
    public static void placedTurretConverts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(AT);
        level.setBlockAndUpdate(pos, ModTurretBlocks.turret_chekhov.get().defaultBlockState());
        TileEntityTurretBaseNT turret = (TileEntityTurretBaseNT) level.getBlockEntity(pos);
        helper.assertTrue(turret != null, "no turret block entity");
        turret.isOn = true;
        turret.targetPlayers = true;
        turret.targetMobs = false;
        turret.mobFilter.add("minecraft:creeper");
        turret.setPower(5000);
        turret.stattrak = 7;
        ItemStack chip = new ItemStack(com.hbm.items.ModMachineItems.turret_chip.get());
        com.hbm.items.machine.ItemTurretBiometry.addName(chip, "Alice");
        turret.inventory.setStackInSlot(0, chip);
        turret.inventory.setStackInSlot(TileEntityTurretBaseNT.SLOT_AMMO_FIRST,
                AmmoItems.stack(ResourceLocation.fromNamespaceAndPath("wflib", "12.7x99/ball"), 32));
        TileEntityTurretBaseNT.serverTick(level, pos, turret.getBlockState(), turret);
        helper.assertTrue(level.getBlockState(pos).isAir(), "turret block still there");
        AbstractVehicle v = level.getEntitiesOfClass(AbstractVehicle.class, new net.minecraft.world.phys.AABB(pos).inflate(2))
                .stream().findFirst().orElse(null);
        helper.assertTrue(v != null, "no emplacement spawned");
        VehicleAI fc = station(v).vehicleAI();
        boolean players = fc.classes().contains(TargetClasses.PLAYERS);
        boolean mobs = fc.classes().contains(TargetClasses.HOSTILE);
        int ammo = v.getItemStacks().get(0).getCount();
        float energy = v.getEnergy();
        java.util.List<String> names = ((NtmTurret) v).chipNames();
        int kills = ((NtmTurret) v).kills();
        v.discard();
        helper.assertTrue(names.equals(java.util.List.of("Alice")) && kills == 7, "chip " + names + " tally " + kills);
        helper.assertTrue(fc.mode() == VehicleAI.Mode.AUTO, "mode " + fc.mode());
        helper.assertTrue(players && !mobs, "classes " + fc.classes());
        java.util.List<ResourceLocation> filter = ((NtmTurret) v).filter();
        helper.assertTrue(filter.contains(ResourceLocation.withDefaultNamespace("creeper")), "filter " + filter);
        helper.assertTrue(ammo == 32, "carried " + ammo + " rounds");
        helper.assertTrue(energy == 5000, "energy " + energy);
        helper.succeed();
    }

    private static void loaded(AbstractVehicleWeapon<?> gun, String variant, int n) {
        gun.setRemainAmmo(n);
        gun.setLoadedRound(AmmoItems.stack(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, variant), 1));
    }

    private static void killsWith(GameTestHelper helper, String turret, String variant, int dz) {
        AbstractVehicle v = spawn(helper, turret);
        loaded(arm(v), variant, 5);
        Zombie z = zombie(helper, dz);
        helper.succeedWhen(() -> {
            helper.assertTrue(!z.isAlive(), turret + ": zombie alive " + why(v) + zwhy(z));
            v.discard();
        });
    }

    @GameTest(template = "empty_80", timeoutTicks = 300, batch = "turret_jeremy")
    public static void jeremyShellKills(GameTestHelper helper) {
        killsWith(helper, "jeremy", "240mm/normal", 20);
    }

    @GameTest(template = "empty_80", timeoutTicks = 300, batch = "turret_richard")
    public static void richardRocketKills(GameTestHelper helper) {
        killsWith(helper, "richard", "ntm_rocket/he", 20);
    }

    /** Greg cannon mode = vehicle_ai direct profile. */
    @GameTest(template = "empty_80", timeoutTicks = 600, batch = "turret_arty")
    public static void gregCannonModeKills(GameTestHelper helper) {
        AbstractVehicle v = spawn(helper, "arty");
        AbstractVehicleWeapon<?> gun = arm(v);
        station(v).vehicleAI().setMode(VehicleAI.Mode.AUTO_DIRECT);
        loaded(gun, "406mm/normal", 1);
        Zombie z = zombie(helper, 40);
        helper.succeedWhen(() -> {
            helper.assertTrue(!z.isAlive(), "zombie alive " + why(v) + zwhy(z));
            v.discard();
        });
    }

    /** Artillery mode at both ends of his range, behind him and to the side: he turns, and the shell comes down there. */
    @GameTest(template = "empty_80", timeoutTicks = 1600, batch = "turret_arty_near")
    public static void gregLobsNear(GameTestHelper helper) {
        lobs(helper, new Vec3(-300, 0, 0));
    }

    @GameTest(template = "empty_80", timeoutTicks = 1600, batch = "turret_arty_far")
    public static void gregLobsFar(GameTestHelper helper) {
        lobs(helper, new Vec3(-1500, 0, -2500));
    }

    private static void lobs(GameTestHelper helper, Vec3 off) {
        ServerLevel level = helper.getLevel();
        AbstractVehicle v = spawn(helper, "arty");
        AbstractVehicleWeapon<?> gun = arm(v);
        VehicleAI fc = station(v).vehicleAI();
        fc.setMode(VehicleAI.Mode.QUEUE);
        loaded(gun, "406mm/normal", 1);
        Vec3 target = v.position().add(off);
        helper.assertTrue(fc.enqueue(target), "point refused");
        long[] shell = {0};
        double[] was = {0};
        helper.succeedWhen(() -> {
            if (shell[0] == 0) {
                long[] near = Rounds.within(level, new AABB(v.position(), v.position()).inflate(60));
                helper.assertTrue(near.length > 0, "not fired " + why(v));
                shell[0] = near[0];
            }
            Vec3 at = Rounds.position(level, shell[0]);
            helper.assertTrue(at != null, "gone, last at height " + was[0]);
            Vec3 step = Rounds.velocity(level, shell[0]);
            was[0] = at.y;
            helper.assertTrue(step.y < 0 && at.y + step.y <= target.y + 20, "in flight at " + at);
            // on along its fall to the target's height
            Vec3 fall = at.add(step.scale((target.y - at.y) / step.y));
            helper.assertTrue(fall.distanceTo(target) < 10, "comes down at " + fall + " for " + target);
            Rounds.destroy(level, shell[0]);
            v.discard();
        });
    }

    /** QUEUE: unmanned indirect fire mission at a listed point. */
    @GameTest(template = "empty_80", timeoutTicks = 600, batch = "turret_himars")
    public static void himarsFiresAtQueuedPoint(GameTestHelper helper) {
        AbstractVehicle v = spawn(helper, "himars");
        AbstractVehicleWeapon<?> gun = arm(v);
        VehicleAI fc = station(v).vehicleAI();
        fc.setMode(VehicleAI.Mode.QUEUE);
        loaded(gun, "227mm/small", 6);
        Vec3 target = v.position().add(0, 0, 400);
        helper.assertTrue(fc.enqueue(target), "point refused");
        helper.succeedWhen(() -> {
            helper.assertTrue(gun.shotCount() > 0 && fc.queue().isEmpty(), "not fired " + why(v));
            v.discard();
        });
    }

    @GameTest(template = "empty_80", timeoutTicks = 20, batch = "turret_ammo")
    public static void turretAmmoConverts(GameTestHelper helper) {
        check(helper, "ammo_shell", 3, "240mm/normal", 3);
        check(helper, "ammo_arty_he", 2, "406mm/explosive", 2);
        check(helper, "ammo_himars_standard", 1, "227mm/small", 6);
        check(helper, "ammo_standard_rocket_heat", 4, "ntm_rocket/heat", 4);
        helper.succeed();
    }

    /** MULTI: descending above split height flies on; within it => 10 phosphorus rounds, carrier gone. */
    @GameTest(template = "empty_80", timeoutTicks = 20, batch = "turret_shells")
    public static void gregMultiShellSplits(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        KineticPreset multi = KineticPresets.get(NtmShells.variant(ArtilleryShellType.PHOSPHORUS_MULTI));
        Vec3 ground = ground(helper, AT);
        Vec3 down = new Vec3(1, -2, 0);
        long high = Rounds.launch(level, multi, ground.add(0, NtmShells.SPLIT_HEIGHT + 20, 0), down, null, null);
        helper.assertTrue(Rounds.step(level, high), "carrier above split height ended");
        Rounds.destroy(level, high);
        int before = Rounds.count(level);
        Vec3 at = ground.add(0, 40, 0);
        long low = Rounds.launch(level, multi, at, down, null, null);
        helper.assertTrue(!Rounds.step(level, low), "carrier did not split");
        long[] subs = Rounds.within(level, new AABB(at, at).inflate(1));
        helper.assertTrue(Rounds.count(level) == before + 10 && subs.length == 10,
                "subs " + subs.length + ", rounds " + before + " -> " + Rounds.count(level));
        for (long k : subs) {
            helper.assertTrue(Rounds.preset(level, k).id().equals(NtmShells.variant(ArtilleryShellType.PHOSPHORUS)),
                    "sub " + Rounds.preset(level, k).id());
            Rounds.destroy(level, k);
        }
        helper.succeed();
    }

    /** Carrier over an unloaded column, launched above build height: splits on the way down. */
    @GameTest(template = "empty_80", timeoutTicks = 600, batch = "turret_split_far")
    public static void gregMultiShellSplitsOverUnloadedGround(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos o = helper.absolutePos(BlockPos.ZERO);
        net.minecraft.world.level.ChunkPos chunk = new net.minecraft.world.level.ChunkPos((o.getX() - 3600) >> 4, o.getZ() >> 4);
        Vec3 start = new Vec3(chunk.getMinBlockX() + 8.5, level.getMaxBuildHeight() + 150, chunk.getMinBlockZ() + 8.5);
        helper.assertTrue(level.getChunkSource().getChunkNow(chunk.x, chunk.z) == null, "setup: loaded");
        KineticPreset multi = KineticPresets.get(NtmShells.variant(ArtilleryShellType.PHOSPHORUS_MULTI));
        ResourceLocation sub = NtmShells.variant(ArtilleryShellType.PHOSPHORUS);
        long carrier = Rounds.launch(level, multi, start, new Vec3(0, -3, 0), null, null);
        AABB column = new AABB(start.x - 64, level.getMinBuildHeight(), start.z - 64, start.x + 64,
                start.y + 10, start.z + 64);
        helper.succeedWhen(() -> {
            long[] subs = Rounds.within(level, column);
            long n = java.util.Arrays.stream(subs).filter(k -> Rounds.preset(level, k).id().equals(sub)).count();
            helper.assertTrue(n == 10, "subs " + n + ", carrier at " + Rounds.position(level, carrier));
            for (long k : subs) {
                Rounds.destroy(level, k);
            }
        });
    }

    /** Lambda impact, no NTM shell entity: chlorine cloud at the strike. */
    @GameTest(template = "empty_80", timeoutTicks = 20, batch = "turret_shells")
    public static void gregGasShellClouds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3 at = ground(helper, AT).add(0, 4, 0);
        long key = Rounds.launch(level, KineticPresets.get(NtmShells.variant(ArtilleryShellType.CHLORINE)), at,
                new Vec3(0, -2, 0), null, null);
        for (int i = 0; i < 10 && Rounds.step(level, key); i++) {
        }
        helper.assertTrue(Rounds.position(level, key) == null, "shell still flying");
        java.util.List<EntityMist> mists = level.getEntitiesOfClass(EntityMist.class, new AABB(at, at).inflate(10));
        helper.assertTrue(mists.size() == 1, "chlorine clouds " + mists.size());
        mists.forEach(net.minecraft.world.entity.Entity::discard);
        helper.succeed();
    }

    /** CA builds NtmTurret; NTM slot layout (hold / Maxwell upgrades + bay); screen edits; NTM battery charges. */
    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "turret_ui")
    public static void turretScreenAndNtmBattery(GameTestHelper helper) {
        AbstractVehicle chekhov = spawn(helper, "chekhov");
        AbstractVehicle maxwell = spawn(helper, "maxwell");
        helper.assertTrue(chekhov instanceof NtmTurret && maxwell instanceof NtmTurret, "CA built " + chekhov.getClass());
        net.minecraft.server.level.ServerPlayer player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(
                helper.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes(
                        "wfntm_turret_ui".getBytes()), "wfntm_turret_ui"));
        Vec3 near = chekhov.position().add(1.5, 0, 0);
        player.moveTo(near.x, near.y, near.z);
        NtmTurretMenu menu = (NtmTurretMenu) chekhov.createMenu(1, player.getInventory(), player);
        ItemStack chip = new ItemStack(com.hbm.items.ModMachineItems.turret_chip.get());
        helper.assertTrue(menu.slots.size() == 1 + 9 + 1 + 36, "chekhov slots " + menu.slots.size());
        helper.assertTrue(menu.slots.get(0).mayPlace(chip) && !menu.slots.get(0).mayPlace(
                new ItemStack(net.minecraft.world.item.Items.DIRT)), "slot 0 is not the chip slot");
        helper.assertTrue(menu.slots.get(1).container == chekhov, "grid is not the hold");
        var maxMenu = maxwell.createMenu(2, player.getInventory(), player);
        helper.assertTrue(maxMenu.slots.size() == 1 + 9 + 1 + 36 && !maxMenu.slots.get(1).mayPlace(
                new ItemStack(net.minecraft.world.item.Items.DIRT)), "maxwell grid is not upgrade slots");
        maxwell.discard();
        VehicleAI fc = station(chekhov).vehicleAI();
        boolean players = fc.classes().contains(TargetClasses.PLAYERS);
        menu.editAs(player, NtmTurretMenu.Op.CLASS, 0, TargetClasses.PLAYERS.toString());
        menu.editAs(player, NtmTurretMenu.Op.MODE, VehicleAI.Mode.AUTO.ordinal(), "");
        menu.editAs(player, NtmTurretMenu.Op.WHITELIST_ADD, 0, "Eve");
        helper.assertTrue(((NtmTurret) chekhov).chipNames().isEmpty(), "whitelist without a chip");
        ((NtmTurret) chekhov).chip().setItem(0, chip);
        menu.editAs(player, NtmTurretMenu.Op.WHITELIST_ADD, 0, " Bob ");
        menu.editAs(player, NtmTurretMenu.Op.WHITELIST_ADD, 0, "Ann");
        menu.editAs(player, NtmTurretMenu.Op.WHITELIST_REMOVE, 1, "");
        menu.editAs(player, NtmTurretMenu.Op.FILTER_ADD, 0, "minecraft:zombie");
        menu.editAs(player, NtmTurretMenu.Op.FILTER_ADD, 0, "minecraft:item");
        menu.editAs(player, NtmTurretMenu.Op.BLACKLIST, 1, "");
        helper.assertTrue(fc.classes().contains(TargetClasses.PLAYERS) != players, "class toggle lost");
        helper.assertTrue(fc.mode() == VehicleAI.Mode.AUTO
                        && ((NtmTurret) chekhov).chipNames().equals(java.util.List.of("Bob")),
                "mode " + fc.mode() + " chip " + ((NtmTurret) chekhov).chipNames());
        NtmTurret turret = (NtmTurret) chekhov;
        helper.assertTrue(turret.filter().equals(java.util.List.of(ResourceLocation.withDefaultNamespace("zombie")))
                && turret.blacklist(), "filter " + turret.filter() + " blacklist " + turret.blacklist());
        var zombie = net.minecraft.world.entity.EntityType.ZOMBIE.create(helper.getLevel());
        var skeleton = net.minecraft.world.entity.EntityType.SKELETON.create(helper.getLevel());
        helper.assertTrue(!fc.accepts(zombie) && fc.accepts(skeleton), "blacklist not applied");
        menu.editAs(player, NtmTurretMenu.Op.BLACKLIST, 0, "");
        helper.assertTrue(fc.accepts(zombie) && !fc.accepts(skeleton), "whitelist mode not applied");
        zombie.setCustomName(net.minecraft.network.chat.Component.literal("Bob"));
        helper.assertTrue(!fc.accepts(zombie), "chip name not refused");
        menu.editAs(player, NtmTurretMenu.Op.FILTER_REMOVE, 0, "minecraft:zombie");
        helper.assertTrue(turret.filter().isEmpty(), "filter after remove " + turret.filter());
        fc.setMode(VehicleAI.Mode.OFF);
        ItemStack battery = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath("hbm", "battery_creative")));
        helper.assertTrue(menu.slots.get(10).mayPlace(battery), "bay refuses an NTM battery");
        chekhov.setEnergy(0f);
        player.getInventory().setItem(0, battery);
        menu.quickMoveStack(player, 1 + 9 + 1 + 27);
        helper.assertTrue(chekhov.batteryItem().is(com.hbm.items.ModEntityItems.battery_creative.get()) && chekhov.getItem(0).isEmpty(),
                "shift-click battery -> " + chekhov.batteryItem() + ", hold " + chekhov.getItem(0));
        helper.succeedWhen(() -> {
            helper.assertTrue(chekhov.getEnergy() > 0f, "bay did not charge: " + chekhov.getEnergy());
            chekhov.discard();
        });
    }

    /** NTM diesel generator -> red cable -> turret pad: the net pushes into the Chekhov standing on the pad. */
    @GameTest(template = "empty_80", timeoutTicks = 120, batch = "turret_supply")
    public static void padChargesTurretFromNtmCable(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos gen = floor(helper, AT.offset(-10, 0, 0));
        level.setBlockAndUpdate(gen, com.hbm.blocks.machine.ModMachineBlocks.machine_diesel.get().defaultBlockState());
        var generator = (com.hbm.tileentity.machine.TileEntityMachineDiesel) level.getBlockEntity(gen);
        generator.power = generator.getMaxPower();
        level.setBlockAndUpdate(gen.east(), com.hbm.blocks.machine.ModMachineBlocks.red_cable.get().defaultBlockState());
        BlockPos pad = gen.east(2);
        level.setBlockAndUpdate(pad, com.wf.wfntm.turret.NtmTurretPad.PAD.get().defaultBlockState());
        AbstractVehicle v = on(helper, "chekhov", pad);
        v.setEnergy(0f);
        helper.succeedWhen(() -> {
            helper.assertTrue(v.getEnergy() > 0f, "turret on the pad got nothing (generator " + generator.power + ")");
            v.discard();
        });
    }

    /** NTM diesel barrel (send) -> diesel duct -> pad: the Fritz on the pad fills its spray tank. */
    @GameTest(template = "empty_80", timeoutTicks = 120, batch = "turret_supply")
    public static void padFillsFritzFromNtmBarrel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos barrelPos = floor(helper, AT.offset(10, 0, 0));
        level.setBlockAndUpdate(barrelPos, com.hbm.blocks.ModFluidNetBlocks.barrel_steel.get().defaultBlockState());
        var barrel = (com.hbm.tileentity.machine.storage.TileEntityBarrel) level.getBlockEntity(barrelPos);
        barrel.tank.setTankType(Fluids.DIESEL);
        barrel.tank.setFill(16000);
        barrel.mode = com.hbm.tileentity.machine.storage.TileEntityBarrel.MODE_SEND;
        level.setBlock(barrelPos.east(), com.hbm.blocks.ModFluidNetBlocks.fluid_duct_neo.get().defaultBlockState(), 3);
        ((com.hbm.tileentity.network.TileEntityFluidDuctNT) level.getBlockEntity(barrelPos.east())).setFluidType(Fluids.DIESEL);
        BlockPos pad = barrelPos.east(2);
        level.setBlockAndUpdate(pad, com.wf.wfntm.turret.NtmTurretPad.PAD.get().defaultBlockState());
        AbstractVehicle v = on(helper, "fritz", pad);
        helper.succeedWhen(() -> {
            int sprayed = v.fluids().getFluidInTank(1).getAmount();
            helper.assertTrue(sprayed > 0, "Fritz on the pad got no diesel (barrel " + barrel.tank.getFill() + ")");
            v.discard();
        });
    }

    /** First air cell above the template floor at {@code rel}'s column, absolute. */
    /** NTM item -> {@code wfntm:turret}; save typed {@code none_vehicle} -> {@link NtmTurret} on load. */
    @GameTest(template = "empty_80", timeoutTicks = 40, batch = "turret_item")
    public static void turretItemAndLegacySave(GameTestHelper helper) {
        ItemStack item = com.wf.wfntm.convert.NtmConversions.convert(new ItemStack(ModTurretBlocks.turret_sentry.get()));
        helper.assertTrue(item != null && item.getItem() == NtmTurretItem.TURRET.get()
                && NtmTurretItem.ntm(item).is(ModTurretBlocks.turret_sentry.get().asItem()), "sentry item -> " + item);
        AbstractVehicle v = on(helper, "sentry", floor(helper, AT));
        net.minecraft.nbt.CompoundTag tag = v.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        tag.putString("id", "combinedassault:none_vehicle");
        v.discard();
        AbstractVehicle legacy = (AbstractVehicle) EntityType.create(tag, helper.getLevel()).orElseThrow();
        helper.assertFalse(legacy instanceof NtmTurret, "legacy tag built " + legacy.getClass());
        helper.getLevel().addLegacyChunkEntities(java.util.stream.Stream.of(legacy));
        AABB box = new AABB(helper.absolutePos(AT)).inflate(8);
        helper.succeedWhen(() -> {
            var all = helper.getLevel().getEntitiesOfClass(AbstractVehicle.class, box);
            helper.assertTrue(all.size() == 1 && all.get(0) instanceof NtmTurret
                    && all.get(0).getUUID().equals(tag.getUUID("UUID")), "after load: " + all);
        });
    }

    /** Turret from disk, hull systems never touched (electric => no fuel-leak read): next save carries live state. */
    @GameTest(template = "empty_80", timeoutTicks = 40, batch = "turret_resave")
    public static void reloadedTurretSavesLiveState(GameTestHelper helper) {
        AbstractVehicle v = spawn(helper, "himars");
        net.minecraft.nbt.CompoundTag tag = v.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        tag.putString("id", "wfntm:himars");
        v.discard();
        NtmTurret loaded = (NtmTurret) EntityType.create(tag, helper.getLevel()).orElseThrow();
        helper.getLevel().addLegacyChunkEntities(java.util.stream.Stream.of(loaded));
        helper.runAfterDelay(5, () -> {
            loaded.setEnergy(1234f);
            loaded.setItem(0, new ItemStack(net.minecraft.world.item.Items.DIRT));
            loaded.setBatteryItem(new ItemStack(com.hbm.items.ModEntityItems.battery_creative.get()));
            loaded.station().setMode(VehicleAI.Mode.OFF);
            net.minecraft.nbt.CompoundTag saved = loaded.saveWithoutId(new net.minecraft.nbt.CompoundTag());
            loaded.discard();
            helper.assertTrue(saved.getFloat("Energy") == 1234f, "Energy " + saved.getFloat("Energy"));
            helper.assertTrue(!saved.getList("Items", 10).isEmpty() && saved.contains("BatteryItem"),
                    "Items " + saved.get("Items") + " battery " + saved.get("BatteryItem"));
            helper.assertTrue(saved.getCompound("PartUnits").getCompound("turret").getCompound("VehicleAI")
                    .getString("Mode").equals("OFF"), "PartUnits " + saved.get("PartUnits"));
            helper.succeed();
        });
    }

    /** NTM Maxwell: range 64 + 3 x effect, draw 10000 - 300 x power, 5G => 10. */
    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "turret_maxwell")
    public static void maxwellUpgradesTuneRangeAndDraw(GameTestHelper helper) {
        NtmTurret v = (NtmTurret) spawn(helper, "maxwell");
        VehicleAI fc = station(v).vehicleAI();
        v.upgrades().setItem(0, new ItemStack(ModUpgradeItems.upgrade_effect_3.get()));
        v.upgrades().setItem(1, new ItemStack(ModUpgradeItems.upgrade_effect_2.get()));
        v.upgrades().setItem(2, new ItemStack(ModUpgradeItems.upgrade_power_2.get()));
        boolean[] fiveG = {false};
        helper.succeedWhen(() -> {
            if (!fiveG[0]) {
                helper.assertTrue(fc.spec().range() == 64 + 3 * 5 && fc.spec().energyPerTick() == 10000 - 300 * 2,
                        "range " + fc.spec().range() + " draw " + fc.spec().energyPerTick());
                v.upgrades().setItem(3, new ItemStack(com.hbm.items.ModFinalConsumableItems.upgrade_5g.get()));
                fiveG[0] = true;
                helper.fail("5G next");
            }
            helper.assertTrue(fc.spec().energyPerTick() == 10, "5G draw " + fc.spec().energyPerTick());
            v.discard();
        });
    }

    /** NTM designator: sneak-use on Greg links; use in air queues the aimed block. */
    @GameTest(template = "empty_80", timeoutTicks = 40, batch = "turret_designator")
    public static void designatorQueuesGregTarget(GameTestHelper helper) {
        AbstractVehicle v = spawn(helper, "arty");
        VehicleAI fc = station(v).vehicleAI();
        net.minecraft.server.level.ServerPlayer player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(
                helper.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes(
                        "wfntm_designator".getBytes()), "wfntm_designator"));
        Vec3 stand = ground(helper, AT.offset(0, 0, -12));
        player.moveTo(stand.x, stand.y, stand.z, 0, 60);
        ItemStack designator = new ItemStack(com.hbm.items.ModAmmoItems.designator_arty_range.get());
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, designator);
        player.setShiftKeyDown(true);
        player.interactOn(v, net.minecraft.world.InteractionHand.MAIN_HAND);
        player.setShiftKeyDown(false);
        designator = player.getMainHandItem();
        helper.assertTrue(com.hbm.items.ModDataComponents.ARTY_DESIGNATOR_TARGET.has(designator), "not linked");
        player.gameMode.useItem(player, helper.getLevel(), designator, net.minecraft.world.InteractionHand.MAIN_HAND);
        helper.assertTrue(fc.queue().size() == 1, "queue " + fc.queue());
        v.discard();
        helper.succeed();
    }

    /** CARGO round -> NTM shell entity carrying the stack (hbm cargo component survives conversion). */
    @GameTest(template = "empty_80", timeoutTicks = 40, batch = "turret_cargo")
    public static void gregCargoFiresNtmShell(GameTestHelper helper) {
        ItemStack ntm = new ItemStack(com.hbm.items.ModAmmoItems.ammo_arty.get(ArtilleryShellType.CARGO));
        com.hbm.items.ModDataComponents.ARTY_CARGO.set(ntm, new ItemStack(net.minecraft.world.item.Items.DIAMOND, 3));
        ItemStack round = com.wf.wfntm.convert.NtmConversions.convert(ntm);
        helper.assertTrue(round != null && com.hbm.items.ModDataComponents.ARTY_CARGO.has(round), "cargo lost: " + round);
        AbstractVehicle v = spawn(helper, "arty");
        com.wf.combinedassault.weapon.pojo.AimContext aim = new com.wf.combinedassault.weapon.pojo.AimContext();
        aim.from = v.position().add(0, 6, 0);
        aim.direction = new net.minecraft.world.phys.Vec2(-45, 0);
        boolean fired = com.wf.combinedassault.weapon.ordnance.Munitions.fire(v, station(v), aim, round.copyWithCount(1),
                0, null, null);
        var shells = helper.getLevel().getEntitiesOfClass(com.hbm.entity.projectile.EntityArtilleryShell.class,
                new AABB(aim.from, aim.from).inflate(4));
        v.discard();
        helper.assertTrue(fired && shells.size() == 1, "fired " + fired + " shells " + shells.size());
        var shell = shells.get(0);
        net.minecraft.nbt.CompoundTag tag = shell.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        shell.discard();
        helper.assertTrue(shell.getShell() == ArtilleryShellType.CARGO && tag.contains("cargo"), "shell " + tag);
        helper.succeed();
    }

    /** WFLib: ROCKET with an impact warhead loads chunks (HIMARS over unloaded ground strikes, not discarded). */
    @GameTest(template = "empty_80", timeoutTicks = 20, batch = "turret_himars")
    public static void himarsRocketsLoadChunks(GameTestHelper helper) {
        for (var type : com.hbm.items.weapon.ItemAmmoHIMARS.HIMARSRocketType.values()) {
            KineticPreset p = KineticPresets.get(com.wf.wfntm.ammo.NtmRockets.variant(type));
            helper.assertTrue(p.loadsChunks(), type + " does not load chunks");
        }
        helper.succeed();
    }

    private static BlockPos floor(GameTestHelper helper, BlockPos rel) {
        return BlockPos.containing(ground(helper, rel));
    }

    /** {@code id} built on top of absolute block {@code under}. */
    private static AbstractVehicle on(GameTestHelper helper, String id, BlockPos under) {
        BaseVehicleData data = CommonAssetsManager.vehicleDataManager()
                .getVehicleData(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, id)).orElseThrow();
        AbstractVehicle v = data.construct(helper.getLevel(), Vec3.atBottomCenterOf(under.above()), 0, 0);
        v.setDisplayId(data.getVehicleId());
        helper.getLevel().addFreshEntity(v);
        return v;
    }

    private static void check(GameTestHelper helper, String hbm, int n, String variant, int want) {
        ItemStack out = com.wf.wfntm.convert.NtmConversions.convert(new ItemStack(
                net.minecraft.core.registries.BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("hbm", hbm)), n));
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, variant);
        helper.assertTrue(out != null && out.getCount() == want && AmmoItems.variantOf(out).id().equals(id),
                hbm + " x" + n + " -> " + (out == null ? null : out + " " + AmmoItems.variantOf(out).id()));
    }
}
