package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wf.wflib.missile.api.MissileEntity;
import com.wf.wflib.missile.api.MissileFlight;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Position;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** WFLib missiles, which launch pads fire for NTM's, fly the short way round a cube planet to a real place. */
@Mixin(value = MissileEntity.class, remap = false)
public abstract class GuidedMissileSeamMixin {
    @Shadow
    public abstract MissileFlight flight();

    // The aim is kept twice, as given and as last unfolded: far past an edge the unfolded one cannot be told from a
    // place on another face. In the persistent data, so it survives saving and WFLib's off-world flight.
    @Inject(method = "tick", at = @At("HEAD"))
    private void wfntm$aim(CallbackInfo ci) {
        MissileEntity self = (MissileEntity) (Object) this;
        if (!(self.level() instanceof ServerLevel level)) {
            return;
        }
        NtmSeams.load(level, self.getX(), self.getZ(), self.getDeltaMovement().x, self.getDeltaMovement().z);
        Vec3 aim = flight().getTarget();
        if (self.interceptor().isActive() || aim == null) {
            return;
        }
        CompoundTag data = self.getPersistentData();
        CompoundTag kept = data.getCompound("wfntm:aim");
        Vec3 real = !kept.isEmpty() && kept.getDouble("SeenX") == aim.x && kept.getDouble("SeenZ") == aim.z
                ? new Vec3(kept.getDouble("X"), aim.y, kept.getDouble("Z")) : aim;
        Vec3 seen = NtmSeams.seen(level, self.position(), real);
        if (seen == real) {
            data.remove("wfntm:aim");
        } else {
            CompoundTag keep = new CompoundTag();
            keep.putDouble("X", real.x);
            keep.putDouble("Z", real.z);
            keep.putDouble("SeenX", seen.x);
            keep.putDouble("SeenZ", seen.z);
            data.put("wfntm:aim", keep);
        }
        if (!seen.equals(aim)) {
            flight().setTarget(seen);
        }
    }

    @WrapOperation(method = "snapGroundTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;containing(Lnet/minecraft/core/Position;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos wfntm$ground(Position aim, Operation<BlockPos> original) {
        MissileEntity self = (MissileEntity) (Object) this;
        double[] at = NtmSeams.walked(self.level(), self.getX(), self.getZ(), aim.x(), aim.z());
        return original.call(new Vec3(at[0], aim.y(), at[1]));
    }
}
