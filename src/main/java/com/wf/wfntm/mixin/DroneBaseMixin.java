package com.wf.wfntm.mixin;

import com.hbm.entity.item.EntityDroneBase;
import com.wf.wfntm.drone.NtmPilotable;
import com.wf.wflib.stream.api.DetachedAnchors;
import dev.golem.core.data.SynchedData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collection;

/** NTM's drones as remotely ridden bodies, the way WFLib's own drone is one. */
@Mixin(value = EntityDroneBase.class, remap = false)
public abstract class DroneBaseMixin extends Entity implements NtmPilotable {
    @Unique
    private static final EntityDataAccessor<CompoundTag> WFNTM_ANCHORS =
            SynchedEntityData.defineId(EntityDroneBase.class, EntityDataSerializers.COMPOUND_TAG);
    @Unique
    private static final EntityDataAccessor<Float> WFNTM_LINK =
            SynchedEntityData.defineId(EntityDroneBase.class, EntityDataSerializers.FLOAT);
    @Unique
    private DetachedAnchors wfntm$anchors;

    private DroneBaseMixin(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Inject(method = "defineData", at = @At("TAIL"))
    private void wfntm$define(SynchedData builder, CallbackInfo ci) {
        builder.define(WFNTM_ANCHORS, new CompoundTag());
        builder.define(WFNTM_LINK, 1.0f);
    }

    @Unique
    private DetachedAnchors wfntm$anchors() {
        if (wfntm$anchors == null) {
            wfntm$anchors = new DetachedAnchors(this, WFNTM_ANCHORS);
        }
        return wfntm$anchors;
    }

    @Override
    public float wfntm$link() {
        return entityData.get(WFNTM_LINK);
    }

    @Override
    public void wfntm$link(float link) {
        entityData.set(WFNTM_LINK, link);
    }

    @Override
    public boolean isDetachedBodyActive() {
        return !wfntm$anchors().isEmpty();
    }

    @Override
    public @Nullable Vec3 getDetachedBodyAnchor(Entity operator) {
        return wfntm$anchors().get(operator);
    }

    @Override
    public void setDetachedBodyAnchor(Entity operator, @Nullable Vec3 anchor) {
        wfntm$anchors().set(operator, anchor);
    }

    @Override
    public void clearDetachedBodyAnchors() {
        wfntm$anchors().clear();
    }

    @Override
    public Collection<Entity> getDetachedOperators() {
        return wfntm$anchors().operators();
    }

    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction callback) {
        Vec3 anchor = wfntm$anchors().get(passenger);
        if (anchor != null) {
            callback.accept(passenger, anchor.x, anchor.y, anchor.z);
            return;
        }
        super.positionRider(passenger, callback);
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        Vec3 anchor = wfntm$anchors().release(passenger);
        return anchor != null ? anchor : super.getDismountLocationForPassenger(passenger);
    }
}
