package com.wf.wfntm.mixin;

import dev.golem.core.world.CompatBlock;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(CompatBlock.class)
public interface CompatBlockInvoker {
    /** NTM's reaction to a blast; true = the block handled its own removal. */
    @Invoker("onExplosion")
    boolean wfntm$onExplosion(BlockState state, ServerLevel level, BlockPos pos, Explosion explosion,
                              BiConsumer<ItemStack, BlockPos> onHit);
}
