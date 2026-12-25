package com.wf.wfntm.mixin;

import com.hbm.world.gen.terrain.MapGenBubble;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wfntm.world.NtmOres;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleTest;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Oil and tar sand follow the surface: one lift per bubble, from its origin, so the chunks it spans agree. */
@Mixin(MapGenBubble.class)
public abstract class OilBubbleHeightMixin {
    @ModifyExpressionValue(method = "generate", at = @At(value = "INVOKE", remap = false,
            target = "Lcom/hbm/world/gen/terrain/MapGenBubble$Config;minY()I"))
    private int wfntm$follow(int y, @Local(argsOnly = true) WorldGenLevel level, @Local(argsOnly = true, ordinal = 1) int originX,
                             @Local(argsOnly = true, ordinal = 2) int originZ) {
        return y + NtmOres.lift(level, originX << 4, originZ << 4);
    }

    /** 1.7's world floor and roof. */
    @ModifyExpressionValue(method = "generate", at = @At(value = "INVOKE", ordinal = 1, remap = false, target = "Ljava/lang/Math;max(II)I"))
    private int wfntm$floor(int floor, @Local(argsOnly = true) WorldGenLevel level) {
        return NtmOres.layered(level) ? level.getMinBuildHeight() : floor;
    }

    @ModifyConstant(method = "generate", constant = @Constant(intValue = 127))
    private int wfntm$roof(int roof, @Local(argsOnly = true) WorldGenLevel level) {
        return NtmOres.layered(level) ? level.getMaxBuildHeight() : roof;
    }

    /** Stone turns to deepslate 40 blocks down there, inside the bubble; 1.7 had stone all the way. */
    @WrapOperation(method = "generate", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/structure/templatesystem/RuleTest;test(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/util/RandomSource;)Z"))
    private boolean wfntm$deepslate(RuleTest host, BlockState state, RandomSource random, Operation<Boolean> original,
                                    @Local(argsOnly = true) WorldGenLevel level) {
        return original.call(host, state.is(Blocks.DEEPSLATE) && NtmOres.layered(level) ? Blocks.STONE.defaultBlockState() : state, random);
    }
}
