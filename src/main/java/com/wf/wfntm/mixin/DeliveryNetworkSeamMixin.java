package com.wf.wfntm.mixin;

import com.hbm.tileentity.network.RequestNetwork;
import com.hbm.tileentity.network.RequestNetwork.PathNode;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wf.wfntm.empyrean.NtmSeams;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** NTM's delivery drone network links docks, waypoints, providers and requesters over a cube planet's edges. */
@Mixin(value = RequestNetwork.class, remap = false)
public abstract class DeliveryNetworkSeamMixin {
    @WrapMethod(method = "localNodes")
    private static Map<BlockPos, PathNode> wfntm$beyond(ServerLevel level, BlockPos centre, int chunkRange,
                                                        Operation<Map<BlockPos, PathNode>> original) {
        Map<BlockPos, PathNode> near = original.call(level, centre, chunkRange);
        List<Vec3> over = NtmSeams.over(level, Vec3.atCenterOf(centre), (chunkRange + 1) * 16);
        if (over.isEmpty()) {
            return near;
        }
        Map<BlockPos, PathNode> all = new HashMap<>(near);
        for (Vec3 there : over) {
            all.putAll(original.call(level, BlockPos.containing(there), chunkRange));
        }
        return all;
    }

    @WrapMethod(method = "hasPath")
    private static boolean wfntm$path(ServerLevel level, BlockPos from, BlockPos to, Operation<Boolean> original) {
        Vec3 seen = NtmSeams.seen(level, Vec3.atCenterOf(from), Vec3.atCenterOf(to));
        return original.call(level, from, BlockPos.containing(seen));
    }

    @WrapOperation(method = "hasPath", at = @At(value = "INVOKE",
            target = "Ldev/golem/core/world/Compat;clip(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/level/ClipContext$Block;Lnet/minecraft/world/level/ClipContext$Fluid;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private static BlockHitResult wfntm$sight(Level level, Vec3 from, Vec3 to, ClipContext.Block block,
                                              ClipContext.Fluid fluid, Operation<BlockHitResult> original) {
        return NtmSeams.clip(level, from, to, (a, b) -> original.call(level, a, b, block, fluid));
    }
}
