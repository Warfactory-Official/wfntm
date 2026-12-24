package com.wf.wfntm.mixin;

import com.hbm.saveddata.satellites.Satellite;
import com.hbm.saveddata.satellites.SatelliteMapper;
import com.llamalad7.mixinextras.sugar.Local;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Spotting players over a cube planet's edges. The mapper's x/z also name the place it reports, so only the offsets
 * from the target (dX, then dZ) are unfolded.
 */
@Mixin(value = SatelliteMapper.class, remap = false)
public abstract class SatelliteSeamMapperMixin {
    @ModifyVariable(method = "onCommandImpl", at = @At("STORE"), ordinal = 0)
    private double wfntm$dX(double dX, Level level, String[] cmd, @Local Player player) {
        Satellite sat = (Satellite) (Object) this;
        return Math.floor(NtmSeams.seen(level, sat.targetX, sat.targetZ, player.getX(), player.getZ())[0])
                - sat.targetX;
    }

    @ModifyVariable(method = "onCommandImpl", at = @At("STORE"), ordinal = 1)
    private double wfntm$dZ(double dZ, Level level, String[] cmd, @Local Player player) {
        Satellite sat = (Satellite) (Object) this;
        return Math.floor(NtmSeams.seen(level, sat.targetX, sat.targetZ, player.getX(), player.getZ())[1])
                - sat.targetZ;
    }
}
