package com.wf.wfntm.mixin.ntmspace;

import com.golem.spacemod.space.SpaceLevels;
import com.hbm.entity.logic.EntityChunkLoader;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.ntmspace.entity.rocket.EntityRideableRocket;
import com.ntmspace.entity.rocket.EntityRideableRocket.RocketState;
import com.ntmspace.entity.rocket.EntityRideableRocketDummy;
import com.ntmspace.orbit.OrbitalStation;
import com.ntmspace.rocket.RocketTarget;
import com.wf.wfntm.empyrean.NtmEnvironment;
import com.wf.wfntm.empyrean.RocketCrew;
import com.wf.wfntm.empyrean.RocketFlight;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Between cube planets a crewed rocket flies through Empyrean's space ({@link RocketFlight}), with a seat for a passenger. */
@Mixin(value = EntityRideableRocket.class, remap = false)
public abstract class SpaceRocketMixin extends Entity {
    @Unique
    private static final int wfntm$SEATS = 2;

    @Shadow
    @Final
    protected static EntityDataAccessor<Float> PITCH;
    @Shadow
    protected float pitch;
    @Shadow
    public EntityRideableRocketDummy capDummy;
    @Shadow
    @Final
    protected EntityChunkLoader chunkLoader;
    @Unique
    private Level wfntm$level;

    private SpaceRocketMixin(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Shadow
    public abstract RocketState getState();

    @Shadow
    public abstract boolean canRide();

    @Shadow
    public abstract boolean canExitCapsule();

    @Shadow
    public abstract void beginCelestialTransfer(RocketTarget from, RocketTarget to);

    @Unique
    private EntityRideableRocket wfntm$self() {
        return (EntityRideableRocket) (Object) this;
    }

    // ---- the flight

    /** Empyrean takes a vehicle to another level as the object it is: what it holds in the old one is let go. */
    @Inject(method = "tick", at = @At("HEAD"))
    private void wfntm$crossed(CallbackInfo ci) {
        if (!level().isClientSide() && wfntm$level != level()) {
            if (wfntm$level != null) {
                chunkLoader.clearChunkLoader();
                if (capDummy != null) {
                    capDummy.discard();
                    capDummy = null;
                }
            }
            wfntm$level = level();
        }
    }

    @ModifyExpressionValue(method = "tick", at = @At(value = "CONSTANT", args = "doubleValue=900"))
    private double wfntm$climbToSpace(double height) {
        return NtmEnvironment.owns(level()) ? RocketFlight.LEAVE : height;
    }

    /** Space puts a rocket down again at once when it stays with one body; here that is a flight like any other. */
    @Inject(method = "beginLandingSequence", at = @At("HEAD"), cancellable = true)
    private void wfntm$flyThereFirst(RocketTarget from, RocketTarget to, CallbackInfo ci) {
        if (getState() != RocketState.TRANSFER && RocketFlight.flies(wfntm$self(), from.body(), to.body())) {
            beginCelestialTransfer(from, to);
            ci.cancel();
        }
    }

    @ModifyExpressionValue(method = "beginLandingSequence", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/entity/rocket/EntityRideableRocket;getState()Lcom/ntmspace/entity/rocket/EntityRideableRocket$RocketState;"))
    private RocketState wfntm$keepStage(RocketState state) {
        return state == RocketState.TRANSFER && RocketFlight.undocked(wfntm$self()) ? RocketState.UNDOCKING : state;
    }

    @ModifyExpressionValue(method = "beginCelestialTransfer", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/orbit/OrbitalStation;calculateTransferTime(DIF)I"))
    private int wfntm$duration(int ticks, @Local(argsOnly = true, ordinal = 0) RocketTarget from, @Local(argsOnly = true, ordinal = 1) RocketTarget to) {
        return RocketFlight.flies(wfntm$self(), from.body(), to.body()) ? RocketFlight.duration(ticks) : ticks;
    }

    @ModifyExpressionValue(method = "beginCelestialTransfer", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/orbit/Orbit;inOrbit(Lnet/minecraft/world/level/Level;)Z"))
    private boolean wfntm$leaveOrbit(boolean orbit, @Local(argsOnly = true, ordinal = 0) RocketTarget from, @Local(argsOnly = true, ordinal = 1) RocketTarget to) {
        return orbit && !RocketFlight.flies(wfntm$self(), from.body(), to.body());
    }

    @WrapOperation(method = "beginCelestialTransfer", at = @At(value = "INVOKE", target = "Lcom/ntmspace/orbit/SpaceTeleporter;teleport("
            + "Lnet/minecraft/world/entity/Entity;Lnet/minecraft/resources/ResourceKey;DDDZ)V"))
    private void wfntm$depart(Entity entity, ResourceKey<Level> level, double x, double y, double z, boolean grounded, Operation<Void> teleport,
                              @Local(argsOnly = true, ordinal = 0) RocketTarget from, @Local(argsOnly = true, ordinal = 1) RocketTarget to) {
        if (RocketFlight.flies(wfntm$self(), from.body(), to.body())) {
            RocketFlight.depart(wfntm$self(), from.body(), (int) Math.floor(x), (int) Math.floor(z));
        } else {
            teleport.call(entity, level, x, y, z, grounded);
        }
    }

    @WrapOperation(method = "beginLandingSequence", at = @At(value = "INVOKE", target = "Lcom/ntmspace/orbit/SpaceTeleporter;teleport("
            + "Lnet/minecraft/world/entity/Entity;Lnet/minecraft/resources/ResourceKey;DDDZ)V"))
    private void wfntm$arrive(Entity entity, ResourceKey<Level> level, double x, double y, double z, boolean grounded, Operation<Void> teleport) {
        if (!RocketFlight.arrive(wfntm$self(), level, x, z)) {
            teleport.call(entity, level, x, y, z, grounded);
        }
    }

    @WrapOperation(method = {"tick", "tickSoundVibrations"}, at = @At(value = "INVOKE", target = "Lcom/ntmspace/orbit/OrbitalStation;"
            + "getStationFromPosition(Lnet/minecraft/server/MinecraftServer;II)Lcom/ntmspace/orbit/OrbitalStation;"))
    private OrbitalStation wfntm$timer(MinecraftServer server, int x, int z, Operation<OrbitalStation> station) {
        OrbitalStation timer = RocketFlight.timer(wfntm$self());
        return timer != null ? timer : station.call(server, x, z);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/rocket/RocketTarget;of(Lnet/minecraft/world/level/Level;II)Lcom/ntmspace/rocket/RocketTarget;"))
    private RocketTarget wfntm$from(Level level, int x, int z, Operation<RocketTarget> of) {
        OrbitalStation timer = RocketFlight.timer(wfntm$self());
        return timer != null ? new RocketTarget(timer.orbiting, RocketFlight.undocked(wfntm$self()), true) : of.call(level, x, z);
    }

    /** Space puts a station without a core yet over the body of the rocket's level, and takes a level it does not know for Kerbin. */
    @ModifyArg(method = "tick", index = 1, at = @At(value = "INVOKE", target = "Lcom/ntmspace/rocket/ItemVOTVdrive;"
            + "publishStation(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;)V"))
    private Level wfntm$publishFrom(Level level) {
        return RocketFlight.ground(wfntm$self(), level);
    }

    @ModifyArg(method = "getTarget", index = 1, at = @At(value = "INVOKE", target = "Lcom/ntmspace/rocket/ItemVOTVdrive;"
            + "getTarget(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;)Lcom/ntmspace/rocket/RocketTarget;"))
    private Level wfntm$targetFrom(Level level) {
        return RocketFlight.ground(wfntm$self(), level);
    }

    /** Flies on over chunks that are still loading: out there they are empty, and it passes more than one a tick. */
    @Override
    public boolean isAlwaysTicking() {
        return SpaceLevels.isSpace(level()) || super.isAlwaysTicking();
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void wfntm$fly(CallbackInfo ci) {
        if (level().isClientSide() || isRemoved()) {
            return;
        }
        Vec3 nose = RocketFlight.tick(wfntm$self());
        if (nose != null) {
            pitch = (float) Math.toDegrees(Math.acos(Math.clamp(nose.y, -1, 1)));
            entityData.set(PITCH, pitch);
            setXRot(pitch);
            setYRot((float) Math.toDegrees(Math.atan2(-nose.x, -nose.z)));
        }
        RocketCrew.tick(wfntm$self());
    }

    // ---- the passenger

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return getPassengers().size() < (canRide() ? wfntm$SEATS : 1);
    }

    /** Space lets nobody into a rocket that has a rider: it looks free while a seat is. */
    @ModifyExpressionValue(method = {"onInteract", "getLookOverlay"}, at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/entity/rocket/EntityRideableRocket;getFirstPassenger()Lnet/minecraft/world/entity/Entity;"))
    private Entity wfntm$seatFree(Entity rider, @Local(argsOnly = true) Player player) {
        return player.getVehicle() != this && canAddPassenger(player) ? null : rider;
    }

    /** The passenger can climb out when the pilot can. */
    @Inject(method = "exitControl", at = @At("HEAD"))
    private void wfntm$stayAboard(Entity pilot, CallbackInfo ci) {
        if (!canExitCapsule()) {
            for (Entity rider : getPassengers()) {
                if (rider != pilot && rider instanceof Player) {
                    rider.setShiftKeyDown(false);
                }
            }
        }
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lcom/ntmspace/entity/rocket/RocketStationSync;"
            + "send(Lnet/minecraft/server/level/ServerPlayer;Lcom/ntmspace/orbit/OrbitalStation;)V"))
    private void wfntm$tellBoth(ServerPlayer pilot, OrbitalStation station, Operation<Void> send) {
        for (Entity rider : getPassengers()) {
            if (rider instanceof ServerPlayer player) {
                send.call(player, station);
            }
        }
    }

    @WrapOperation(method = "positionRider", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity$MoveFunction;accept(Lnet/minecraft/world/entity/Entity;DDD)V"))
    private void wfntm$sideBySide(Entity.MoveFunction move, Entity rider, double x, double y, double z, Operation<Void> accept) {
        double aside = getPassengers().size() < 2 ? 0 : rider == getFirstPassenger() ? -0.45 : 0.45;
        accept.call(move, rider, x, y, z + aside);
    }
}
