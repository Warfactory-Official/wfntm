package com.wf.wfntm.drone;

import com.hbm.entity.item.EntityDeliveryDrone;
import com.hbm.entity.item.EntityDroneBase;
import com.hbm.entity.item.EntityRequestDrone;
import com.wf.combinedassault.aircraft.RotaryWingVehicle;
import com.wf.wflib.physics.api.PhysicsBody;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.wfntm.empyrean.NtmSeams;
import com.wf.wfntm.mixin.DeliveryDroneAccessor;
import com.wf.wflib.drone.api.ControllableDrone;
import com.wf.wflib.geom.api.flight.Airframe;
import dev.golem.core.world.SubLevels;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * An NTM delivery drone as a CombinedAssault multirotor. NTM's own drone object is carried inside and never in the
 * level: it keeps the cargo and the delivery program, and NTM's crates, waypoints and docks go on talking to it. The
 * vehicle flies where it wants to go, unless the PDA has given an order or someone is flying it by hand.
 */
public class NtmDroneVehicle extends RotaryWingVehicle {
    /** NTM's appearance: 0 nothing, 1 crate, 2 barrel. */
    private static final EntityDataAccessor<Byte> CARGO =
            SynchedEntityData.defineId(NtmDroneVehicle.class, EntityDataSerializers.BYTE);
    private static final double ARRIVED = 0.3;
    private static final double ARRIVED_SPEED = 0.08;
    /** Ticks without headway before it climbs, and ticks it then climbs for. */
    private static final int STUCK = 10;
    private static final int CLIMB = 6;
    /** Over an obstacle: slow enough to level off a few blocks above it. */
    private static final double CLIMB_SPEED = 0.3;

    /** Server only. */
    private EntityDroneBase brain;
    private Vec3 lastPos = Vec3.ZERO;
    private int stuck;

    public NtmDroneVehicle(EntityType<? extends AbstractVehicle> type, Level level) {
        super(type, level);
        if (!level.isClientSide()) {
            if (type == NtmDrones.REQUEST.get()) {
                brain = new EntityRequestDrone(level);
            } else {
                EntityDeliveryDrone delivery = new EntityDeliveryDrone(level);
                delivery.setExpress(type == NtmDrones.EXPRESS.get());
                brain = delivery;
            }
            adopt(brain);
        }
    }

    /** Server: takes over an NTM drone, its cargo and its program. */
    void adopt(EntityDroneBase drone) {
        brain = drone;
        ((NtmCarried) drone).wfntm$carry(this);
        shareHold();
    }

    /**
     * One list of stacks for the vehicle's storage and NTM's crates. Stacks put in by hand are cargo too: a sending
     * crate fills any drone that shows none, over what it holds.
     */
    private void shareHold() {
        if (brain instanceof EntityDeliveryDrone delivery) {
            items = ((DeliveryDroneAccessor) delivery).wfntm$slots();
            if (delivery.getAppearance() != 2) {
                delivery.setAppearance(items.stream().allMatch(ItemStack::isEmpty) ? 0 : 1);
            }
        }
    }

    public EntityDroneBase brain() {
        return brain;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(CARGO, (byte) 0);
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (!level().isClientSide()) {
            shareHold();
            setEnergy(energyInfo.capacityUnits());
            if (onRoutine() && bound()) {
                toggleEngine(true); // NTM's drones hang in the air from the first tick
                setPower(100);
            }
        }
    }

    @Override
    public void onRemovedFromLevel() {
        super.onRemovedFromLevel();
        if (!level().isClientSide()) {
            releaseChunks();
        }
    }

    private void releaseChunks() {
        if (brain instanceof EntityDeliveryDrone delivery) {
            delivery.clearChunkLoader();
        }
    }

    /** NTM's network has it: no PDA order running and nobody flying it. */
    public boolean onRoutine() {
        ControllableDrone drone = remote().drone();
        return !isDestroyed() && getDriver() == null && (drone == null || !drone.flight().getDroneState().airborne());
    }

    /** NTM has given it somewhere to be. */
    private boolean bound() {
        return brain.targetY != -1 || brain instanceof EntityRequestDrone courier && !courier.program.isEmpty();
    }

    @Override
    public void tick() {
        if (!level().isClientSide()) {
            if (onRoutine()) {
                routine((ServerLevel) level());
            } else {
                releaseChunks();
            }
        }
        super.tick();
        if (!level().isClientSide()) {
            shareHold();
            entityData.set(CARGO, (byte) brain.getAppearance());
        }
    }

    private void routine(ServerLevel level) {
        if (!bound()) {
            place(position(), Vec3.ZERO);
            return;
        }
        Vec3 target = null;
        Vec3 carried = Vec3.ZERO;
        if (brain.targetY != -1) {
            Vec3 at = new Vec3(brain.targetX, brain.targetY, brain.targetZ);
            target = NtmSeams.seen(level, position(), SubLevels.toWorld(level, at));
            carried = SubLevels.velocity(level, at);
        }
        Vec3 way = target == null ? Vec3.ZERO : target.subtract(position());
        double left = way.length();
        if (left < ARRIVED && getDeltaMovement().subtract(carried).length() < ARRIVED_SPEED) {
            place(target == null ? position() : target, carried); // NTM only deals with a drone dead on its mark
        } else {
            place(position(), way.normalize().scale(Math.min(brain.getSpeed(), left)).add(carried));
        }
        brain.tick();
        if (brain.isRemoved()) { // docked, or out of orders and back to an item
            discard();
            return;
        }
        if (!isEngineOn()) {
            toggleEngine(true);
        }
        if (target != null) {
            NtmSeams.load(level, getX(), getZ(), getDeltaMovement().x, getDeltaMovement().z);
            fly(way, left, carried);
        }
    }

    private void place(Vec3 at, Vec3 motion) {
        brain.setPos(at);
        brain.setDeltaMovement(motion.subtract(SubLevels.carriedVelocity(brain)));
    }

    /** Straight at the mark at NTM's speed, slowing in time to stop on it; up over whatever is in the way. */
    private void fly(Vec3 way, double left, Vec3 carried) {
        Airframe frame = multirotor.airframe(this, 1.0, false);
        double brake = 0.4 * frame.gravity() * Math.tan(frame.maxTilt());
        double speed = Math.min(brain.getSpeed(), Math.min(left * 0.06, Math.sqrt(2 * brake * left)));
        Vec3 want = left < 1.0E-4 ? Vec3.ZERO : way.scale(speed / left);
        double flat = way.horizontalDistance();
        if (flat > 1) {
            double look = Math.min(flat, 3 + getDeltaMovement().horizontalDistanceSqr() / (2 * brake));
            double room = room(new Vec3(way.x / flat, 0, way.z / flat), look);
            if (room < look) {
                double slowed = Math.min(1, Math.sqrt(2 * brake * Math.max(0, room - 1)) / speed);
                want = new Vec3(want.x * slowed, CLIMB_SPEED, want.z * slowed);
            }
        }
        // caught on something beside its path
        boolean held = left > 1 && getPower() >= 50 && position().distanceTo(lastPos) < 0.02;
        lastPos = position();
        stuck = stuck > STUCK ? (stuck + 1) % (STUCK + CLIMB) : held ? stuck + 1 : 0;
        if (stuck > STUCK) {
            want = new Vec3(0, CLIMB_SPEED, 0);
        }
        // it takes a while to lean over: correcting its speed at full gain swings it to and fro over the mark.
        // Sinking on idle jets it cannot steer at all: keep some lift
        Vec3 now = getDeltaMovement().subtract(carried);
        want = new Vec3(Mth.lerp(0.4, now.x, want.x), Math.max(want.y, now.y - 0.6 * frame.gravity()
                / frame.verticalGain()), Mth.lerp(0.4, now.z, want.z));
        float yaw = flat > 1 ? (float) Math.toDegrees(Math.atan2(-way.x, way.z)) : getYRot();
        multirotor.command(want.add(carried), Vec3.ZERO, yaw);
    }

    /** Blocks free ahead at the height of what it carries, up to {@code look}. */
    private double room(Vec3 ahead, double look) {
        Vec3 from = position().add(0, 0.2, 0);
        BlockHitResult hit = level().clip(new ClipContext(from, from.add(ahead.scale(look)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        return hit.getType() == HitResult.Type.MISS ? look : hit.getLocation().distanceTo(from);
    }

    /** NTM's drones queue up at a crate inside one another. */
    @Override
    public boolean collidesWith(PhysicsBody other) {
        return !(other instanceof NtmDroneVehicle) && super.collidesWith(other);
    }

    @Override
    public float lever(String name) {
        return name.equals("cargo") ? entityData.get(CARGO) : super.lever(name);
    }

    @Override
    public boolean holdsItems() {
        return super.holdsItems() || brain instanceof EntityRequestDrone courier && !courier.heldItem.isEmpty();
    }

    /** Shot down: the wreck is gone in a moment, so what it carried falls out. */
    @Override
    public void setDestroyed() {
        super.setDestroyed();
        if (!level().isClientSide()) {
            Containers.dropContents(level(), this, this);
            if (brain instanceof EntityRequestDrone courier && !courier.heldItem.isEmpty()) {
                Containers.dropItemStack(level(), getX(), getY(), getZ(), courier.heldItem);
                courier.heldItem = ItemStack.EMPTY;
            }
            brain.setAppearance(0);
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put("NtmDrone", brain.saveWithoutId(new CompoundTag()));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (brain != null && tag.contains("NtmDrone")) {
            brain.load(tag.getCompound("NtmDrone"));
            shareHold();
        }
    }
}
