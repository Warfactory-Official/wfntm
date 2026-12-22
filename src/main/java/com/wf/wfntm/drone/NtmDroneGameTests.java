package com.wf.wfntm.drone;

import com.hbm.entity.item.EntityDeliveryDrone;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Optional;

/** An NTM patrol drone through the PDA: linking, camera, orders over NTM's routine, manual flight, reload. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NtmDroneGameTests {
    private NtmDroneGameTests() {
    }

    @GameTest(template = "empty_80", timeoutTicks = 1200, batch = "ntm_drone_orders")
    public static void anOrderOverridesTheRoutineAndRtbHandsItBack(GameTestHelper helper) {
        Vec3 start = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(20, 10, 20)));
        Vec3 patrol = start.add(30, 0, 0); // where NTM's own routine is taking it
        Vec3 order = start.add(0, 0, 25);
        EntityDeliveryDrone drone = drone(helper, start, patrol);
        FakePlayer player = carrier(helper, 0x61);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(drone.getX() > start.x + 2, "NTM's routine is not flying"))
                .thenExecute(() -> {
                    link(player, drone);
                    DroneStatus.Entry entry = PdaDrones.status(player).drones().getFirst();
                    helper.assertTrue(entry.status().equals("ROUTINE") && entry.refusal().isEmpty()
                            && entry.offers().equals(List.of("moveto", "loiter", "exfil")), "entry: " + entry);
                    CameraNet.subscribe(player, drone.getId());
                    helper.assertTrue(CameraNet.subscribers(helper.getLevel(), drone.getId()).contains(player),
                            "no camera feed");
                    CameraNet.unsubscribe(player);
                    Vec3 home = drone.position();
                    drone.getPersistentData().putDouble("homeX", home.x);
                    String reply = PdaDrones.dispatch(player, "moveto", order, 0, Optional.of(drone.getUUID()));
                    helper.assertTrue(!reply.startsWith("err"), reply);
                })
                .thenWaitUntil(() -> helper.assertTrue(near(drone, order, 4), "not at the order: " + drone.position()
                        + " " + NtmDrones.body(drone).flight().getDroneState()))
                .thenExecute(() -> {
                    String reply = PdaDrones.dispatch(player, "rtb", Vec3.ZERO, 0, Optional.of(drone.getUUID()));
                    helper.assertTrue(!reply.startsWith("err"), reply);
                })
                .thenWaitUntil(() -> helper.assertTrue(!NtmDrones.body(drone).commanded(), "still commanded: "
                        + NtmDrones.body(drone).flight().getDroneState() + " " + drone.position()))
                .thenWaitUntil(() -> helper.assertTrue(near(drone, patrol, 2), "NTM's routine did not resume: "
                        + drone.position()))
                .thenExecute(drone::discard)
                .thenSucceed();
    }

    /** No player in a gametest can ride (fake ones refuse, mock ones cannot take the payloads): a zombie flies. */
    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "ntm_drone_manual")
    public static void aPilotFliesItAndLeavingReturnsIt(GameTestHelper helper) {
        Vec3 start = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(20, 10, 20)));
        EntityDeliveryDrone drone = drone(helper, start, start);
        Zombie pilot = EntityType.ZOMBIE.create(helper.getLevel());
        pilot.setNoAi(true);
        pilot.moveTo(start.x - 2, start.y, start.z - 2, 0, 0); // facing south
        helper.getLevel().addFreshEntity(pilot);
        Vec3 stood = pilot.position();
        NtmPilotable seat = (NtmPilotable) drone;
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    seat.setDetachedBodyAnchor(pilot, stood);
                    helper.assertTrue(pilot.startRiding(drone, true), "not aboard");
                    helper.assertTrue(NtmDrones.body(drone).pilot() == pilot, "no pilot");
                    pilot.zza = 1;
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(drone.getZ() > start.z + 5, "did not fly: " + drone.position());
                    helper.assertTrue(pilot.position().distanceTo(stood) < 1, "body carried off: " + pilot.position());
                    helper.assertTrue(NtmDrones.body(drone).status().equals("IN USE"), "status");
                    pilot.stopRiding();
                    helper.assertTrue(seat.getDetachedBodyAnchor(pilot) == null, "anchor kept");
                })
                .thenWaitUntil(() -> helper.assertTrue(!NtmDrones.body(drone).commanded() && near(drone, start, 2),
                        "NTM's routine did not take it back: " + drone.position()))
                .thenExecute(() -> {
                    drone.discard();
                    pilot.discard();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "ntm_drone_save")
    public static void anOrderSurvivesAReload(GameTestHelper helper) {
        Vec3 start = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(20, 10, 20)));
        EntityDeliveryDrone drone = drone(helper, start, start);
        FakePlayer player = carrier(helper, 0x63);
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    link(player, drone);
                    PdaDrones.dispatch(player, "loiter", start.add(20, 0, 0), 0, Optional.of(drone.getUUID()));
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    CompoundTag saved = new CompoundTag();
                    helper.assertTrue(drone.saveAsPassenger(saved), "not saved");
                    drone.discard();
                    EntityDeliveryDrone loaded = (EntityDeliveryDrone) EntityType.loadEntityRecursive(saved,
                            helper.getLevel(), e -> e);
                    loaded.setUUID(java.util.UUID.randomUUID());
                    NtmDroneBody body = NtmDrones.body(loaded);
                    helper.assertTrue(body.commanded() && !body.orders().getProgram().isEmpty()
                            && body.flight().getDroneState() != DroneState.IDLE, "order lost: "
                            + body.flight().getDroneState() + " " + body.orders().getProgram());
                })
                .thenSucceed();
    }

    private static EntityDeliveryDrone drone(GameTestHelper helper, Vec3 at, Vec3 target) {
        EntityDeliveryDrone drone = new EntityDeliveryDrone(helper.getLevel());
        drone.setPos(at);
        drone.setTarget(target.x, target.y, target.z);
        helper.getLevel().addFreshEntity(drone);
        return drone;
    }

    private static FakePlayer carrier(GameTestHelper helper, int id) {
        FakePlayer player = PdaUplinkGameTest.player(helper, id, 1, helper.absolutePos(new BlockPos(18, 1, 18)));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PdaContent.PDA.get()));
        return player;
    }

    /** The sneak-use a player does, through the event. */
    private static void link(FakePlayer player, EntityDeliveryDrone drone) {
        player.setShiftKeyDown(true);
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteract(player, InteractionHand.MAIN_HAND, drone));
        player.setShiftKeyDown(false);
    }

    private static boolean near(EntityDeliveryDrone drone, Vec3 at, double within) {
        return Math.hypot(drone.getX() - at.x, drone.getZ() - at.z) < within;
    }
}
