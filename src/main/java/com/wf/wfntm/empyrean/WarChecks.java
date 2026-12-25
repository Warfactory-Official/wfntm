package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.space.Air;
import com.golem.spacemod.planet.math.CubeFace;
import com.golem.spacemod.planet.world.FaceLayout;
import com.golem.spacemod.planet.world.PlanetLevels;
import com.golem.spacemod.space.CelestialBody;
import com.golem.spacemod.space.Universe;
import com.hbm.entity.mob.EntityUFOBase;
import com.hbm.handler.ArmorModHandler;
import com.hbm.inventory.fluid.Fluids;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import com.ntmspace.breathing.Breathing;
import com.ntmspace.breathing.ItemModOxy;
import com.ntmspace.registry.SpaceMobs;
import com.ntmspace.registry.WarContent;
import com.ntmspace.trait.CBT_Atmosphere;
import com.ntmspace.trait.CelestialTraits;
import com.ntmspace.world.Atmospheres;
import com.ntmspace.world.SpaceDimensions;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.wflib.armor.ArmorProjection;
import com.wf.wfntm.gametest.WeakPointGameTests;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Tests of {@link SpaceGameTests} on air, suits and NTM: Space's war, apart from it like {@link MunChecks}. */
final class WarChecks {
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private WarChecks() {
    }

    /** Empyrean's air follows Space's gases, and is the data file's again when they are what they were. */
    static void changingAir(GameTestHelper helper, ServerLevel duna) {
        Universe.Entry body = Universe.server().home(duna.dimension());
        Universe.Entry laythe = Universe.server().home(SpaceDimensions.LAYTHE);
        var first = Air.of(body);
        helper.assertTrue(first.equals(body.body().atmosphere()) && !first.orElseThrow().breathable(), "Duna's own air first");
        CelestialTraits.emitGas(duna, Fluids.OXYGEN, 0.5 * CelestialTraits.MB_PER_ATM);
        helper.runAfterDelay(3, () -> {
            CelestialBody.Atmosphere now = Air.of(body).orElseThrow();
            helper.assertTrue(now.breathable() && Math.abs(now.density() - first.orElseThrow().density() - 0.5) < 0.01,
                    "oxygen let out on Duna: " + now);
            helper.assertTrue(now.rayleigh().z > now.rayleigh().x, "its sky turns blue: " + now.rayleigh());
            helper.assertTrue(Air.of(laythe).equals(laythe.body().atmosphere()), "Laythe's air stays");
            CelestialTraits.clearTraits(CelestialTraits.bodyOf(duna));
        });
        helper.runAfterDelay(6, () -> {
            helper.assertTrue(Air.of(body).equals(first), "Duna's own air again");
            // Laythe's mix by the gas rules is its data file's: no jump at the first change
            CelestialBody.Atmosphere mixed = SpaceAir.air(Atmospheres.of("laythe", false)).orElseThrow();
            CelestialBody.Atmosphere file = laythe.body().atmosphere().orElseThrow();
            helper.assertTrue(mixed.rayleigh().distance(file.rayleigh()) < 0.02 && Math.abs(mixed.height() - file.height()) < 50,
                    "Laythe mixed " + mixed + ", in its file " + file);
            helper.assertTrue(SpaceAir.air(List.of()).isEmpty(), "no gas is no air");
            LogUtils.getLogger().info("empyrean: PASS changing air");
            helper.succeed();
        });
    }

    /** wfntm's suits, which replace NTM's, hold Space's oxygen tank, breathe from it and keep corrosive air out. */
    static void suits(GameTestHelper helper, ServerLevel mun) {
        FakePlayer player = new FakePlayer(mun, new GameProfile(UUID.randomUUID(), "suited"));
        wear(player, "t51");
        helper.assertTrue(SpaceSuits.wears(player), "a T-51 set is sealed");
        helper.assertTrue(!Breathing.checkForOxy(player, null), "no tank, no breath");
        ItemStack tank = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("ntmspace:oxy_plss")));
        helper.assertTrue(tank.getItem() instanceof ItemModOxy, "the tank is " + tank);
        ((ItemModOxy) tank.getItem()).tryFill(Fluids.OXYGEN, 1000, tank);
        ItemStack helmet = player.getItemBySlot(EquipmentSlot.HEAD);
        helper.assertTrue(ArmorModHandler.isApplicable(helmet, tank), "the tank fits the helmet");
        ArmorModHandler.applyMod(helmet, tank);
        helper.assertTrue(Breathing.checkForOxy(player, null), "breathes from the tank");
        player.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
        helper.assertTrue(!SpaceSuits.wears(player) && !Breathing.checkForOxy(player, null), "not without boots");

        wear(player, "dns");
        helper.assertTrue(Breathing.checkForOxy(player, null), "a full DNT suit breathes anywhere");

        wear(player, "hev");
        CBT_Atmosphere acid = new CBT_Atmosphere(Fluids.CHLORINE, 1);
        for (int i = 0; i < 40; i++) {
            helper.assertTrue(!Breathing.checkForCorrosion(player, acid), "corrosive air gets in after " + i);
        }
        for (EquipmentSlot slot : ARMOR) {
            ItemStack piece = player.getItemBySlot(slot);
            helper.assertTrue(!piece.isEmpty() && piece.getDamageValue() > 0, slot + " wears: " + piece);
        }
        LogUtils.getLogger().info("empyrean: PASS space suits");
        helper.succeed();
    }

    private static void wear(FakePlayer player, String set) {
        String[] pieces = {"_helmet", "_plate", "_legs", "_boots"};
        for (int i = 0; i < 4; i++) {
            player.setItemSlot(ARMOR[i], new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("wfntm", set + pieces[i]))));
        }
    }

    /**
     * Over each edge of a face: a siege UFO spawned past it, as an invasion does beside a player, comes onto the ground there
     * with its waypoint, and a tankbot or a behemoth on this side hits somebody on the other.
     */
    static void overEdges(GameTestHelper helper, ServerLevel mun) {
        FaceLayout layout = PlanetLevels.geometry(mun).layout();
        int n = layout.faceSize();
        int[][] roots = {{8, 6000}, {n - 9, 6000}, {6000, 8}, {6000, n - 9}};
        int[][] out = {{-1, 0}, {1, 0}, {0, 1}, {0, -1}};
        List<BlockPos> at = new ArrayList<>();
        List<EntityUFOBase> ufos = new ArrayList<>();
        List<Mob> gunners = new ArrayList<>();
        List<Villager> victims = new ArrayList<>();
        for (int[] root : roots) {
            BlockPos pos = new BlockPos(layout.worldX(CubeFace.POS_Y, root[0]), 250, layout.worldZ(CubeFace.POS_Y, root[1]));
            at.add(pos);
            MunChecks.force(mun, layout, pos, true);
        }
        helper.runAfterDelay(20, () -> {
            for (int i = 0; i < 4; i++) {
                BlockPos root = at.get(i);
                floor(mun, layout, root, false);
                BlockPos past = root.offset(out[i][0] * 14, 12, out[i][1] * 14);
                EntityUFOBase ufo = SpaceMobs.SIEGE_UFO.get().create(mun);
                ufo.moveTo(Vec3.atCenterOf(past));
                mun.addFreshEntity(ufo);
                ufo.setWaypoint(past.getX() + out[i][0] * 5, past.getY(), past.getZ() + out[i][1] * 5);
                ufos.add(ufo);
                Villager victim = EntityType.VILLAGER.create(mun);
                victim.moveTo(Vec3.atBottomCenterOf(MunChecks.real(layout, root.offset(out[i][0] * 20, 1, out[i][1] * 20))));
                victim.setNoAi(true);
                mun.addFreshEntity(victim);
                victims.add(victim);
                Mob gunner = (i % 2 == 0 ? SpaceMobs.TANKBOT.get() : SpaceMobs.WAR_BEHEMOTH.get()).create(mun);
                gunner.moveTo(Vec3.atBottomCenterOf(root.above()));
                mun.addFreshEntity(gunner);
                gunners.add(gunner);
            }
        });
        boolean[] hit = new boolean[4], landed = new boolean[4];
        helper.onEachTick(() -> {
            for (int i = 0; i < victims.size(); i++) {
                Breathing.setOxy(victims.get(i), Breathing.FULL_BREATH);
                hit[i] |= victims.get(i).getLastDamageSource() != null
                        && victims.get(i).getLastDamageSource().getEntity() == gunners.get(i);
                EntityUFOBase ufo = ufos.get(i);
                landed[i] |= layout.onFace(ufo.getBlockX(), ufo.getBlockZ()) && Math.abs(ufo.getWaypointX() - ufo.getX()) < 200
                        && Math.abs(ufo.getWaypointZ() - ufo.getZ()) < 200;
                if (!hit[i]) {
                    gunners.get(i).setTarget(victims.get(i));
                }
            }
        });
        helper.runAfterDelay(400, () -> {
            List<LivingEntity> all = new ArrayList<>(ufos);
            all.addAll(gunners);
            all.addAll(victims);
            all.forEach(LivingEntity::discard);
            for (BlockPos root : at) {
                floor(mun, layout, root, true);
                MunChecks.force(mun, layout, root, false);
            }
            for (int i = 0; i < 4; i++) {
                helper.assertTrue(landed[i], i + ": the UFO comes over with its waypoint, " + ufos.get(i).position());
                helper.assertTrue(hit[i], i + ": the " + gunners.get(i).getType() + " hits over the edge");
            }
            LogUtils.getLogger().info("empyrean: PASS war over edges");
            helper.succeed();
        });
    }

    /** WFLib's rounds from a turret of wfntm's find and hurt each of Space's hostile mobs; armour is no help in a vacuum. */
    static void combat(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        helper.assertTrue(ArmorProjection.typeFor(Breathing.oxyprime(level)) == null, "armour takes from vacuum damage");
        AbstractVehicle turret = WeakPointGameTests.spawn(helper, "chekhov");
        WeakPointGameTests.armBmg(turret);
        List<EntityType<? extends Mob>> types = List.of(EntityType.ZOMBIE, SpaceMobs.SIEGE_UFO.get(), WarContent.SIEGE_CRAFT.get(),
                SpaceMobs.TANKBOT.get(), SpaceMobs.WAR_BEHEMOTH.get(), SpaceMobs.BF_ANGEL.get());
        fight(helper, turret, types, 0, new ArrayList<>());
    }

    private static void fight(GameTestHelper helper, AbstractVehicle turret, List<EntityType<? extends Mob>> types, int next, List<String> bad) {
        if (next == types.size()) {
            turret.discard();
            helper.assertTrue(bad.isEmpty(), "not hurt: " + bad);
            LogUtils.getLogger().info("empyrean: PASS space combat");
            helper.succeed();
            return;
        }
        Mob mob = types.get(next).create(helper.getLevel());
        mob.moveTo(turret.getX() + 6, turret.getY() + 4, turret.getZ() + 18);
        mob.setNoAi(true);
        mob.setNoGravity(true);
        helper.getLevel().addFreshEntity(mob);
        var gun = WeakPointGameTests.armBmg(turret);
        int before = gun.shotCount();
        float full = mob.getHealth();
        helper.runAfterDelay(160, () -> {
            float left = mob.getHealth();
            mob.discard();
            LogUtils.getLogger().info("empyrean: {} {} of {}, {} shots", mob.getType(), left, full, gun.shotCount() - before);
            if (left >= full) bad.add(mob.getType().toString());
            fight(helper, turret, types, next + 1, bad);
        });
    }

    private static void floor(ServerLevel level, FaceLayout layout, BlockPos root, boolean clear) {
        for (BlockPos at : BlockPos.betweenClosed(root.offset(-22, 0, -22), root.offset(22, 0, 22))) {
            level.setBlockAndUpdate(MunChecks.real(layout, at), (clear ? Blocks.AIR : Blocks.IRON_BLOCK).defaultBlockState());
        }
    }
}
