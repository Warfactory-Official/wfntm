package com.wf.wfntm.drone;

import com.hbm.blocks.ModDroneBlocks;
import com.hbm.entity.item.EntityDeliveryDrone;
import com.hbm.entity.item.EntityDroneBase;
import com.hbm.items.ModEntityItems;
import com.hbm.items.tool.ItemDrone.EnumDroneType;
import com.hbm.inventory.fluid.Fluids;
import com.hbm.tileentity.network.TileEntityDroneCrate;
import com.hbm.tileentity.network.TileEntityDroneRequester;
import com.hbm.tileentity.network.TileEntityDroneWaypoint;
import com.wf.combinedassault.vehicle.part.AccessActions;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.cam.api.CameraNet;
import com.wf.wflib.drone.api.DroneState;
import com.wf.wflib.drone.api.DroneStatus;
import com.wf.wflib.drone.api.PdaDrones;
import com.wf.wflib.pda.api.PdaContent;
import com.wf.wflib.pda.gametest.PdaUplinkGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** NTM's drones as CombinedAssault vehicles: NTM's own delivery network, the PDA over it, and what a vehicle can do. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NtmDroneGameTests {
    private NtmDroneGameTests() {
    }

    @GameTest(template = "empty_80", timeoutTicks = 1200, batch = "ntm_drone_orders")
    public static void anOrderOverridesTheRoutineAndRtbHandsItBack(GameTestHelper helper) {
        Vec3 start = at(helper, 20, 10, 20);
        Vec3 patrol = start.add(30, 0, 0); // where NTM's own routine is taking it
        Vec3 order = start.add(0, 0, 25);
        NtmDroneVehicle drone = drone(helper, start, patrol);
        FakePlayer player = carrier(helper, 0x61);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(drone.getX() > start.x + 2, "NTM's routine is not flying"))
                .thenExecute(() -> {
                    link(player, drone);
                    DroneStatus.Entry entry = PdaDrones.status(player).drones().getFirst();
                    helper.assertTrue(entry.refusal().isEmpty()
                            && entry.offers().containsAll(List.of("moveto", "loiter", "exfil")), "entry: " + entry);
                    CameraNet.subscribe(player, drone.getId());
                    helper.assertTrue(CameraNet.subscribers(helper.getLevel(), drone.getId()).contains(player),
                            "no camera feed");
                    CameraNet.unsubscribe(player);
                    order(helper, player, drone, "moveto", order);
                })
                .thenWaitUntil(() -> helper.assertTrue(near(drone, order, 4), "not at the order: " + state(drone)))
                .thenExecute(() -> order(helper, player, drone, "rtb", Vec3.ZERO))
                .thenWaitUntil(() -> helper.assertTrue(drone.onRoutine(), "still commanded: " + state(drone)))
                .thenWaitUntil(() -> helper.assertTrue(near(drone, patrol, 2), "NTM's routine did not resume: "
                        + state(drone)))
                .thenExecute(drone::discard)
                .thenSucceed();
    }

    /** No player in a gametest can ride (fake ones refuse, mock ones cannot take the payloads): an armour stand does. */
    @GameTest(template = "empty_80", timeoutTicks = 300, batch = "ntm_drone_manual")
    public static void aPilotTakesItAndLeavingReturnsIt(GameTestHelper helper) {
        Vec3 start = at(helper, 20, 10, 20);
        NtmDroneVehicle drone = drone(helper, start, start);
        ArmorStand pilot = new ArmorStand(helper.getLevel(), start.x - 2, start.y, start.z - 2);
        helper.getLevel().addFreshEntity(pilot);
        Vec3 patrol = start.add(20, 0, 0);
        helper.startSequence()
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(drone.position().distanceTo(start) < 0.1, "does not hover: " + state(drone));
                    drone.setDetachedBodyAnchor(pilot, pilot.position());
                    helper.assertTrue(pilot.startRiding(drone, true) && drone.getDriver() == pilot, "not flying it");
                    drone.brain().setTarget(patrol.x, patrol.y, patrol.z);
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(drone.getX() < start.x + 1, "NTM's routine flew under a pilot: " + state(drone)
                            + " aboard " + drone.getPassengers());
                    pilot.stopRiding();
                })
                .thenWaitUntil(() -> helper.assertTrue(drone.onRoutine() && near(drone, patrol, 1),
                        "NTM's routine did not take it back: " + state(drone)))
                .thenExecute(() -> {
                    drone.discard();
                    pilot.discard();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "ntm_drone_save")
    public static void cargoAndOrderSurviveAReload(GameTestHelper helper) {
        Vec3 start = at(helper, 20, 10, 20);
        NtmDroneVehicle drone = drone(helper, start, start);
        FakePlayer player = carrier(helper, 0x63);
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    drone.setItem(3, new ItemStack(Items.DIAMOND, 7));
                    link(player, drone);
                    order(helper, player, drone, "loiter", start.add(20, 0, 0));
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    CompoundTag saved = new CompoundTag();
                    helper.assertTrue(drone.saveAsPassenger(saved), "not saved");
                    drone.discard();
                    NtmDroneVehicle loaded = (NtmDroneVehicle) EntityType.loadEntityRecursive(saved,
                            helper.getLevel(), e -> e);
                    helper.getLevel().addFreshEntity(loaded);
                    helper.assertTrue(!loaded.onRoutine()
                            && !loaded.remote().drone().orders().getProgram().isEmpty()
                            && loaded.remote().drone().flight().getDroneState() != DroneState.IDLE, "order lost: "
                            + state(loaded));
                    helper.assertTrue(loaded.getItem(3).getCount() == 7
                            && ((EntityDeliveryDrone) loaded.brain()).getItem(3).getCount() == 7
                            && loaded.brain().targetX == start.x, "cargo or routine lost");
                    loaded.discard();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 1200, batch = "ntm_drone_patrol")
    public static void transportDroneRunsItsCrates(GameTestHelper helper) {
        patrol(helper, false);
    }

    @GameTest(template = "empty_80", timeoutTicks = 1200, batch = "ntm_drone_express")
    public static void expressDroneRunsItsCrates(GameTestHelper helper) {
        patrol(helper, true);
    }

    /** Crate to crate over a waypoint, with goods, over a wall that stands in its way, and round again with fluid. */
    private static void patrol(GameTestHelper helper, boolean express) {
        BlockPos from = helper.absolutePos(new BlockPos(20, 2, 20));
        BlockPos over = helper.absolutePos(new BlockPos(40, 2, 20));
        BlockPos to = helper.absolutePos(new BlockPos(60, 2, 20));
        put(helper, from, ModDroneBlocks.DRONE_CRATE.get());
        put(helper, over, ModDroneBlocks.DRONE_WAYPOINT.get());
        put(helper, to, ModDroneBlocks.DRONE_CRATE.get());
        for (int y = 0; y < 8; y++) {
            for (int z = -3; z <= 3; z++) {
                helper.getLevel().setBlockAndUpdate(over.offset(8, y, z), Blocks.STONE.defaultBlockState());
            }
        }
        var sender = (TileEntityDroneCrate) helper.getLevel().getBlockEntity(from);
        var way = (TileEntityDroneWaypoint) helper.getLevel().getBlockEntity(over);
        var receiver = (TileEntityDroneCrate) helper.getLevel().getBlockEntity(to);
        sender.sendingMode = true;
        sender.setItem(2, new ItemStack(Items.IRON_INGOT, 64));
        sender.setNextTarget(way.getPoint());
        way.setNextTarget(receiver.getPoint());
        receiver.setNextTarget(sender.getPoint());
        EntityDeliveryDrone ntm = new EntityDeliveryDrone(helper.getLevel());
        ntm.setExpress(express);
        ntm.setPos(Vec3.atBottomCenterOf(from.above()));
        helper.getLevel().addFreshEntity(ntm);
        NtmDroneVehicle drone = (NtmDroneVehicle) helper.getLevel().getEntity(ntm.getUUID());
        long began = helper.getTick();
        long[] took = new long[2];
        double[] top = new double[1];
        helper.onEachTick(() -> top[0] = Math.max(top[0], drone.getY() - from.getY()));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(drone.lever("cargo") == 1, "not loaded: " + state(drone)))
                .thenWaitUntil(() -> helper.assertTrue(receiver.countItem(Items.IRON_INGOT) == 64
                        && drone.lever("cargo") == 0, "not delivered: " + state(drone)))
                .thenExecute(() -> {
                    took[0] = helper.getTick() - began;
                    sender.itemType = receiver.itemType = false;
                    sender.tank.setTankType(Fluids.DIESEL);
                    sender.tank.setFill(5000);
                    receiver.tank.setTankType(Fluids.DIESEL);
                })
                .thenWaitUntil(() -> helper.assertTrue(drone.lever("cargo") == 2, "no fluid loaded: " + state(drone)))
                .thenWaitUntil(() -> helper.assertTrue(receiver.tank.getFill() == 5000, "fluid not delivered: "
                        + state(drone)))
                .thenExecute(() -> {
                    took[1] = helper.getTick() - began;
                    helper.assertTrue(!drone.isDestroyed() && drone.getHealth() > drone.getMaxHealth() - 0.5F,
                            "hurt on its route: " + drone.getHealth());
                    helper.assertTrue(top[0] < 16, "flew " + top[0] + " up to pass an 8 block wall");
                    com.mojang.logging.LogUtils.getLogger().info("MEASURE drone express={} goods {} t, fluid {} t, top {}",
                            express, took[0], took[1], top[0]);
                    drone.discard();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 1200, batch = "ntm_drone_courier")
    public static void logisticsDroneFetchesDeliversAndDocks(GameTestHelper helper) {
        BlockPos dock = helper.absolutePos(new BlockPos(20, 2, 20));
        BlockPos provider = helper.absolutePos(new BlockPos(30, 2, 28));
        BlockPos requester = helper.absolutePos(new BlockPos(30, 2, 12));
        put(helper, dock, ModDroneBlocks.DRONE_DOCK.get());
        put(helper, helper.absolutePos(new BlockPos(25, 2, 20)), ModDroneBlocks.DRONE_WAYPOINT_REQUEST.get());
        put(helper, provider, ModDroneBlocks.DRONE_CRATE_PROVIDER.get());
        put(helper, requester, ModDroneBlocks.DRONE_CRATE_REQUESTER.get());
        Container docked = (Container) helper.getLevel().getBlockEntity(dock);
        docked.setItem(0, ModEntityItems.drone.stack(EnumDroneType.REQUEST));
        ((Container) helper.getLevel().getBlockEntity(provider)).setItem(0, new ItemStack(Items.DIAMOND, 5));
        var wants = (TileEntityDroneRequester) helper.getLevel().getBlockEntity(requester);
        wants.setItem(0, new ItemStack(Items.DIAMOND));
        wants.nextMode(0);
        AABB area = new AABB(dock).inflate(40);
        boolean[] seen = new boolean[1];
        helper.onEachTick(() -> {
            for (NtmDroneVehicle drone : helper.getLevel().getEntitiesOfClass(NtmDroneVehicle.class, area)) {
                seen[0] |= drone.lever("cargo") == 1;
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(wants.countItem(Items.DIAMOND) == 6 && docked.hasAnyMatching(s -> !s.isEmpty()),
                    "delivered " + (wants.countItem(Items.DIAMOND) - 1) + ", out: " + helper.getLevel()
                            .getEntitiesOfClass(NtmDroneVehicle.class, area).stream().map(NtmDroneGameTests::state).toList());
            helper.assertTrue(seen[0], "no vehicle carried it");
            helper.assertTrue(helper.getLevel().getEntitiesOfClass(NtmDroneVehicle.class, area).isEmpty(), "still out");
        });
    }

    /** A drone from a world saved before this: swapped a tick later, cargo, target and identity kept. */
    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "ntm_drone_old_save")
    public static void aDroneFromAnOldSaveIsConverted(GameTestHelper helper) {
        Vec3 start = at(helper, 20, 10, 20);
        EntityDeliveryDrone old = new EntityDeliveryDrone(helper.getLevel());
        old.setExpress(true);
        old.setPos(start);
        old.setTarget(start.x, start.y, start.z);
        old.setItem(0, new ItemStack(Items.GOLD_INGOT, 9));
        old.setAppearance(1);
        UUID id = old.getUUID();
        helper.assertTrue(NeoForge.EVENT_BUS.post(new EntityJoinLevelEvent(old, helper.getLevel(), true)).isCanceled(),
                "NTM's drone let in");
        helper.startSequence()
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(helper.getLevel().getEntity(id) instanceof NtmDroneVehicle drone
                            && drone.getType() == NtmDrones.EXPRESS.get() && drone.getItem(0).getCount() == 9
                            && drone.position().distanceTo(start) < 0.2 && drone.lever("cargo") == 1,
                            "not the same drone: " + helper.getLevel().getEntity(id));
                    helper.getLevel().getEntity(id).discard();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "ntm_drone_end")
    public static void packsUpAsItsItemAndSpillsWhenShotDown(GameTestHelper helper) {
        FakePlayer player = carrier(helper, 0x64);
        Vec3 start = at(helper, 20, 10, 20);
        NtmDroneVehicle shot = drone(helper, start, start);
        NtmDroneVehicle packed = drone(helper, start.add(10, 0, 0), start.add(10, 0, 0));
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(NtmDrones.item(packed).getItem() == ModEntityItems.drone
                            .stack(EnumDroneType.PATROL).getItem(), "wrong item");
                    packed.setItem(0, new ItemStack(Items.DIAMOND));
                    helper.assertTrue(!AccessActions.pickUp(player, packed), "packed up with cargo aboard");
                    packed.setItem(0, ItemStack.EMPTY);
                    helper.assertTrue(AccessActions.pickUp(player, packed) && packed.isRemoved(), "not packed up");
                    ItemStack want = ModEntityItems.drone.stack(EnumDroneType.PATROL);
                    helper.assertTrue(player.getInventory().hasAnyMatching(s -> ItemStack.isSameItemSameComponents(s, want)),
                            "no NTM drone item back");
                    shot.setItem(0, new ItemStack(Items.EMERALD, 11));
                    shot.setDestroyed();
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    int spilled = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(start, start).inflate(15))
                            .stream().map(ItemEntity::getItem).filter(s -> s.is(Items.EMERALD)).mapToInt(ItemStack::getCount).sum();
                    helper.assertTrue(spilled == 11, "spilled " + spilled);
                    shot.discard();
                })
                .thenSucceed();
    }

    private static Vec3 at(GameTestHelper helper, int x, int y, int z) {
        return Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(x, y, z)));
    }

    private static void put(GameTestHelper helper, BlockPos pos, Block block) {
        helper.getLevel().setBlockAndUpdate(pos, block.defaultBlockState());
    }

    /** As NTM adds one, which the vehicle then replaces. */
    private static NtmDroneVehicle drone(GameTestHelper helper, Vec3 at, Vec3 target) {
        EntityDroneBase drone = new EntityDeliveryDrone(helper.getLevel());
        drone.setPos(at);
        drone.setTarget(target.x, target.y, target.z);
        helper.getLevel().addFreshEntity(drone);
        return (NtmDroneVehicle) helper.getLevel().getEntity(drone.getUUID());
    }

    private static FakePlayer carrier(GameTestHelper helper, int id) {
        FakePlayer player = PdaUplinkGameTest.player(helper, id, 1, helper.absolutePos(new BlockPos(18, 1, 18)));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PdaContent.PDA.get()));
        return player;
    }

    private static void link(FakePlayer player, NtmDroneVehicle drone) {
        com.wf.combinedassault.uav.UavTablet.interact(player.getMainHandItem(), player, drone);
    }

    private static void order(GameTestHelper helper, FakePlayer player, NtmDroneVehicle drone, String task, Vec3 at) {
        String reply = PdaDrones.dispatch(player, task, at, 0, Optional.of(drone.getUUID()));
        helper.assertTrue(!reply.startsWith("err"), task + ": " + reply);
    }

    private static boolean near(NtmDroneVehicle drone, Vec3 at, double within) {
        return Math.hypot(drone.getX() - at.x, drone.getZ() - at.z) < within;
    }

    private static String state(NtmDroneVehicle drone) {
        return drone.position() + " v " + drone.getDeltaMovement() + " power " + drone.getPower() + " for "
                + drone.brain().targetX + " " + drone.brain().targetY + " " + drone.brain().targetZ + " cargo "
                + drone.lever("cargo") + " " + drone.remote().drone().flight().getDroneState()
                + (drone.isRemoved() ? " removed" : "") + (drone.isDestroyed() ? " destroyed" : "");
    }
}
