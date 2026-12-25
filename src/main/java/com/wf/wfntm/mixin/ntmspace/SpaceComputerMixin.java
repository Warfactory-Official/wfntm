package com.wf.wfntm.mixin.ntmspace;

import com.ntmspace.orbit.OrbitalStation;
import com.ntmspace.tileentity.station.TileEntityOrbitalStationComputer;
import com.wf.wfntm.empyrean.NtmCoverage;
import com.wf.wfntm.empyrean.SpaceStations;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The station's computer takes orders to move over its planet and to go to the sun; Space has checked who sends them. */
@Mixin(value = TileEntityOrbitalStationComputer.class, remap = false)
public abstract class SpaceComputerMixin {
    @Inject(method = "receiveControl", at = @At("HEAD"))
    private void wfntm$move(CompoundTag data, CallbackInfo ci) {
        BlockEntity computer = (BlockEntity) (Object) this;
        Level level = computer.getLevel();
        if (!NtmCoverage.EMPYREAN || level == null || level.getServer() == null) {
            return;
        }
        BlockPos at = computer.getBlockPos();
        OrbitalStation station = OrbitalStation.getStationFromPosition(level.getServer(), at.getX(), at.getZ());
        if (data.contains(SpaceStations.MOVE, Tag.TAG_DOUBLE)) {
            SpaceStations.move(level, station, data.getDouble(SpaceStations.MOVE));
        } else if (data.getBoolean(SpaceStations.TO_SUN)) {
            SpaceStations.toSun(level, station);
        }
    }
}
