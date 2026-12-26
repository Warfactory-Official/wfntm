package com.wf.wfntm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wf.wflib.explosion.api.BlockProcessorStandard;
import com.wf.wflib.explosion.api.ExplosionAEF;
import com.wf.wfntm.volatility.NtmVolatile;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** WFLib deletes the blocks it breaks without asking them; NTM's explosives and fuel answer first, then count as air. */
@Mixin(BlockProcessorStandard.class)
public class BlastBlocksMixin {

    @WrapOperation(method = "process", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState wfntm$react(Level level, BlockPos pos, Operation<BlockState> original, ExplosionAEF blast) {
        BlockState state = original.call(level, pos);
        return level instanceof ServerLevel server
                && NtmVolatile.hit(server, pos, state, blast.compat, blast.exploder, blast.igniterFaction(), true)
                ? Blocks.AIR.defaultBlockState() : state;
    }
}
