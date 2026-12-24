package com.wf.wfntm.mixin;

import com.hbm.tileentity.machine.TileEntityMachineRadarNT;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The radar's terrain map shows the ground over a cube planet's edges, not the empty level beside the face. */
@Mixin(value = TileEntityMachineRadarNT.class, remap = false)
public abstract class RadarMapSeamMixin {
    @Shadow
    public BlockPos origin;

    @ModifyVariable(method = {"sampleSlot", "prefetchSlot"}, at = @At("STORE"), name = "z")
    private int wfntm$column(int z, @Local(argsOnly = true) ServerLevel level, @Local(name = "x") LocalIntRef x) {
        double[] at = NtmSeams.walked(level, origin.getX() + 0.5, origin.getZ() + 0.5, x.get() + 0.5, z + 0.5);
        x.set((int) Math.floor(at[0]));
        return (int) Math.floor(at[1]);
    }
}
