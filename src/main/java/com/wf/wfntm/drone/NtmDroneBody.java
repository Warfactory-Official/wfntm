package com.wf.wfntm.drone;

import com.hbm.entity.item.EntityDeliveryDrone;
import com.hbm.entity.item.EntityDroneBase;
import com.hbm.entity.item.EntityRequestDrone;
import com.wf.wfntm.mixin.LivingJumpAccessor;
import com.wf.wflib.cam.api.CameraSpec;
import com.wf.wflib.cam.api.Datalink;
import com.wf.wflib.drone.api.*;
import com.wf.wflib.geom.api.flight.Airframe;
import com.wf.wflib.geom.api.flight.FlightAttitude;
import com.wf.wflib.geom.api.flight.Multirotor;
import com.wf.wflib.missile.api.MissileChunkLoader;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * An NTM drone as a PDA drone. While it flies an order or has a pilot it is ours and NTM's tick is held off; once it
 * is down again (or the pilot leaves with no order running) NTM's waypoint routine carries on where it stopped.
 */
public final class NtmDroneBody implements ControllableDrone, RemoteBody {
    /** WFLib's stock small quadcopter. */
    private static final Airframe AIRFRAME = Airframe.MAVIC;
    /** NTM's drones run on nothing, so the brain's power checks always pass. */
    private static final double CHARGE = 1.0E9;

    private final EntityDroneBase drone;
    private final DroneFlight flight = new DroneFlight(this);
    private final DroneRoute route = new DroneRoute(this);
    private final DroneOrders orders = new DroneOrders(this);
    private final DroneSquadRole squad = new DroneSquadRole(this);
    private final MissileChunkLoader chunkLoader = new MissileChunkLoader();
    private FlightAttitude attitude = FlightAttitude.LEVEL;
    private @Nullable String callsign;
    private @Nullable UUID teamId;
    private @Nullable UUID operatorId;
    /** Flown by hand last tick. */
    private boolean flown;

    NtmDroneBody(EntityDroneBase drone) {
        this.drone = drone;
        flight.setCruiseSpeed(drone.getSpeed());
        flight.setReleaseSpeed(drone.getSpeed());
    }

    /** True while the PDA, not NTM, flies it. */
    public boolean commanded() {
        return flight.getDroneState().airborne() || pilot() != null;
    }

    public @Nullable LivingEntity pilot() {
        for (Entity passenger : drone.getPassengers()) {
            if (passenger instanceof LivingEntity living && seat().getDetachedBodyAnchor(living) != null) {
                return living;
            }
        }
        return null;
    }

    private NtmPilotable seat() {
        return (NtmPilotable) drone;
    }

    /** Server, every tick before the entity's own. @return true = NTM's tick must not run */
    boolean tick() {
        ServerLevel level = (ServerLevel) drone.level();
        flight.tick();
        LivingEntity pilot = pilot();
        if (pilot == null && flown) {
            flown = false;
            if (orders.getProgram().isEmpty()) {
                flight.setState(DroneState.IDLE); // nothing queued: straight back to NTM's routine
            }
        }
        if (!commanded()) {
            chunkLoader.releaseAll(drone, level);
            return false;
        }
        chunkLoader.update(drone, level, drone.position(), drone.getDeltaMovement(), true);
        if (pilot != null) {
            flyManual(pilot);
        }
        return true;
    }

    /** The same stick as WFLib's drone: forward along the look, strafe, jump climbs; a lost link hovers. */
    private void flyManual(LivingEntity pilot) {
        float link = Datalink.quality((ServerLevel) drone.level(), CameraSpec.STANDARD, Datalink.operatorAt(pilot), drone,
                drone.getEyePosition());
        seat().wfntm$link(link);
        flown = true;
        Vec3 desired = Vec3.ZERO;
        if (Datalink.usable(link)) {
            float yaw = pilot.getYRot();
            Vec3 look = Vec3.directionFromRotation(pilot.getXRot(), yaw);
            Vec3 left = Vec3.directionFromRotation(0.0f, yaw - 90.0f);
            double speed = flight.getCruiseSpeed();
            boolean jumping = ((LivingJumpAccessor) pilot).wfntm$jumping();
            desired = look.scale(pilot.zza * speed).add(left.scale(pilot.xxa * speed))
                    .add(0, jumping ? flight.getClimbRate() : 0, 0);
            drone.setYRot(yaw);
        }
        if (!flight.getDroneState().airborne()) {
            flight.setState(DroneState.SURVEIL);
        }
        Multirotor.Step step = Multirotor.step(drone.getDeltaMovement(), attitude, desired, AIRFRAME, 1.0);
        attitude = step.attitude();
        move(step.velocity());
    }

    private void move(Vec3 velocity) {
        drone.setDeltaMovement(velocity);
        drone.move(MoverType.SELF, velocity);
    }

    void release() {
        chunkLoader.releaseAll(drone, (ServerLevel) drone.level());
    }

    @Override
    public void apply(ServerLevel level, DronePlan plan) {
        // down with nothing to do is NTM's: a plan made while it was still being flown must not take it off again
        if (pilot() != null || !flight.getDroneState().airborne() && orders.getProgram().isEmpty()) {
            return;
        }
        for (DroneAction action : plan.actions()) {
            switch (action) {
                case DroneAction.AdvanceLeg ignored -> route.advanceLeg();
                case DroneAction.AdvanceTask ignored -> orders.advanceTask();
                case DroneAction.AbortProgram abort -> orders.abandonProgram(abort.reason());
                case DroneAction.CompleteMission ignored -> route.setDestination(null);
                case DroneAction.Retarget retarget -> route.setDestination(retarget.destination());
                default -> {
                }
            }
        }
        if (plan.nextState() != null) {
            flight.setState(plan.nextState());
        }
        if (flight.getDroneState().airborne()) {
            attitude = plan.attitude();
            drone.setYRot((float) -Math.toDegrees(plan.yaw()));
            move(plan.velocity());
        } else {
            drone.setDeltaMovement(Vec3.ZERO);
        }
    }

    @Override
    public void coast(ServerLevel level) {
        if (pilot() == null && flight.getDroneState().airborne()) {
            move(DroneBrain.coast(drone.getDeltaMovement()));
        }
    }

    @Override
    public DroneSnapshot snapshot(ServerLevel level, long gameTime) {
        Vec3 pos = drone.position();
        Vec3 destination = route.getDestination();
        double groundY = TerrainSampler.groundY(level, pos.x, pos.z, pos.y - flight.getCruiseAltitude());
        double destGroundY = destination == null ? groundY
                : TerrainSampler.groundY(level, destination.x, destination.z, destination.y);
        flight.noteGround(groundY);
        return new DroneSnapshot(drone.getUUID(), false, pos, drone.getDeltaMovement(),
                (float) -Math.toRadians(drone.getYRot()), attitude, AIRFRAME,
                route.sampleNav(level, pos, groundY, gameTime), flight.getDroneState(), flight.stateTicks(),
                destination, route.nextLeg(), orders.getProgram(), route.getExfil(), false, false, null, false,
                orders.dropZoneClear(level), orders.sweepForContacts(level), CHARGE, CHARGE, PowerProfile.DEFAULT,
                flight.getCruiseSpeed(), flight.getCruiseAltitude(), flight.getClimbRate(), flight.getReleaseSpeed(),
                groundY, destGroundY, squad.squadId(), squad.leader(), squad.squadSize(), null, gameTime,
                drone.getUUID().getLeastSignificantBits());
    }

    // ---- the PDA's Drones app

    @Override
    public String name() {
        return callsign();
    }

    @Override
    public String status() {
        return pilot() != null ? "IN USE" : commanded() ? flight.getDroneState().name() : "ROUTINE";
    }

    @Override
    public float fuel() {
        return 1.0f;
    }

    @Override
    public boolean electric() {
        return true;
    }

    @Override
    public List<Cell> cells() {
        return List.of();
    }

    /** The app's one free line per body: what it is carrying. */
    @Override
    public List<String> ammo() {
        ItemStack held = drone instanceof EntityRequestDrone request ? request.heldItem : ItemStack.EMPTY;
        if (drone instanceof EntityDeliveryDrone delivery) {
            int stacks = 0;
            for (int i = 0; i < delivery.getContainerSize(); i++) {
                if (!delivery.getItem(i).isEmpty()) {
                    stacks++;
                }
            }
            return stacks == 0 ? List.of() : List.of("Cargo: " + stacks + " stacks");
        }
        return held.isEmpty() ? List.of() : List.of("Cargo: " + held.getCount() + "x " + held.getHoverName().getString());
    }

    @Override
    public @Nullable String connectRefusal(ServerPlayer player) {
        if (!PdaDrones.sideMay(player, this)) {
            return "another side's";
        }
        return pilot() != null ? "in use" : null;
    }

    @Override
    public void connect(ServerPlayer player) {
        if (!flight.getDroneState().airborne()) {
            route.setExfil(drone.position()); // where rtb goes
        }
        seat().setDetachedBodyAnchor(player, player.position());
        if (!player.startRiding(drone, true)) {
            seat().setDetachedBodyAnchor(player, null);
        }
    }

    // ---- ControllableDrone

    @Override
    public Entity asEntity() {
        return drone;
    }

    @Override
    public DroneFlight flight() {
        return flight;
    }

    @Override
    public DroneRoute route() {
        return route;
    }

    @Override
    public DroneOrders orders() {
        return orders;
    }

    @Override
    public DroneSquadRole squad() {
        return squad;
    }

    @Override
    public String callsign() {
        if (callsign != null) {
            return callsign;
        }
        String kind = drone instanceof EntityRequestDrone ? "COURIER-" : "PATROL-";
        return kind + drone.getUUID().toString().substring(0, 4).toUpperCase(java.util.Locale.ROOT);
    }

    @Override
    public void setCallsign(@Nullable String callsign) {
        this.callsign = callsign;
    }

    @Override
    public @Nullable UUID getTeamId() {
        return teamId;
    }

    @Override
    public void setTeamId(@Nullable UUID teamId) {
        this.teamId = teamId;
    }

    @Override
    public @Nullable UUID getOperatorId() {
        return operatorId;
    }

    @Override
    public void setOperatorId(@Nullable UUID operatorId) {
        this.operatorId = operatorId;
    }

    @Override
    public void recordEvent(com.wf.wflib.missile.api.WFEventType type, String detail) {
    }

    @Override
    public @Nullable com.wf.wflib.recon.api.Telemetry datalink() {
        return null;
    }

    @Override
    public double chargeFraction() {
        return 1.0;
    }

    @Override
    public boolean supports(DroneTask.Kind kind) {
        return kind == DroneTask.Kind.MOVE_TO || kind == DroneTask.Kind.LOITER || kind == DroneTask.Kind.EXFIL;
    }

    @Override
    public void onStateChanged(DroneState state) {
    }

    @Override
    public void onAttitude(FlightAttitude attitude) {
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.put("Flight", flight.save());
        tag.put("Route", route.save());
        tag.put("Orders", orders.save());
        if (callsign != null) {
            tag.putString("Callsign", callsign);
        }
        if (teamId != null) {
            tag.putUUID("Team", teamId);
        }
        if (operatorId != null) {
            tag.putUUID("Operator", operatorId);
        }
        return tag;
    }

    NtmDroneBody load(CompoundTag tag) {
        flight.load(tag.getCompound("Flight"));
        route.load(tag.getCompound("Route"));
        orders.load(tag.getCompound("Orders"));
        callsign = tag.contains("Callsign") ? tag.getString("Callsign") : null;
        teamId = tag.hasUUID("Team") ? tag.getUUID("Team") : null;
        operatorId = tag.hasUUID("Operator") ? tag.getUUID("Operator") : null;
        return this;
    }
}
