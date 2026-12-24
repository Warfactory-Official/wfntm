package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.combinedassault.firecontrol.FireControl;
import com.wf.combinedassault.firecontrol.FireControlSpec;
import com.wf.combinedassault.weapon.part.WeaponUnit;
import com.wf.wfntm.empyrean.NtmSeams;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Unmanned CA stations, NTM's turrets among them, find, lead and lay on targets over a cube planet's edges. */
@Mixin(value = FireControl.class, remap = false)
public abstract class FireControlSeamMixin {
    @Shadow
    @Final
    private WeaponUnit unit;

    @Shadow
    public abstract FireControlSpec profile();

    @Shadow
    public abstract boolean accepts(Entity e);

    @ModifyExpressionValue(method = "acquire", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private List<Entity> wfntm$beyond(List<Entity> near, @Local(argsOnly = true) ServerLevel level) {
        List<Entity> beyond = NtmSeams.beyond(level, unit.aimPivot(), profile().range(), this::accepts);
        if (beyond.isEmpty()) {
            return near;
        }
        List<Entity> all = new ArrayList<>(near);
        all.addAll(beyond);
        return all;
    }

    @WrapOperation(method = "acquire", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;distanceToSqr(Lnet/minecraft/world/phys/Vec3;)D"))
    private double wfntm$distance(Entity e, Vec3 from, Operation<Double> original) {
        return NtmSeams.seen(e.level(), from, e.position()).distanceToSqr(from);
    }

    @WrapOperation(method = {"visible", "tick", "aimPoint"}, at = @At(value = "INVOKE",
            target = "Lcom/wf/combinedassault/firecontrol/FireControl;centre(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 wfntm$centre(Entity e, Operation<Vec3> original) {
        return NtmSeams.seen(e.level(), unit.aimPivot(), original.call(e));
    }

    @WrapOperation(method = "visible", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult wfntm$sight(ServerLevel level, ClipContext sight, Operation<BlockHitResult> original) {
        return NtmSeams.clip(level, sight.getFrom(), sight.getTo(), (from, to) -> original.call(level,
                new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, unit.getVehicle())));
    }

    @WrapOperation(method = "lead", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;subtract(DDD)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 wfntm$motion(Vec3 at, double x, double y, double z, Operation<Vec3> original) {
        return NtmSeams.seenMotion(unit.getVehicle().level(), unit.aimPivot(), at, original.call(at, x, y, z));
    }

    // shortcut: queued in the station's frame of that moment; a vehicle driven over an edge must be tasked again
    @ModifyVariable(method = "enqueue", at = @At("HEAD"), argsOnly = true)
    private Vec3 wfntm$point(Vec3 point) {
        return NtmSeams.seen(unit.getVehicle().level(), unit.aimPivot(), point);
    }
}
