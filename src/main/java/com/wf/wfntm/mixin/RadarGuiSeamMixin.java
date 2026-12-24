package com.wf.wfntm.mixin;

import com.hbm.api.entity.RadarEntry;
import com.hbm.inventory.gui.GUIMachineRadarNT;
import com.hbm.tileentity.machine.TileEntityMachineRadarNT;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Radar blips over a cube planet's edge are drawn where they are from the radar. The hover text keeps the real
 * coordinates: in the foreground only the first read of each (the blip's place) is unfolded.
 */
@Mixin(value = GUIMachineRadarNT.class, remap = false)
public abstract class RadarGuiSeamMixin {
    @Shadow
    @Final
    private TileEntityMachineRadarNT radar;

    @Unique
    private int wfntm$seen(RadarEntry e, int axis) {
        BlockPos at = radar.getBlockPos();
        return (int) Math.floor(NtmSeams.seen(radar.getLevel(), at.getX() + 0.5, at.getZ() + 0.5,
                e.posX, e.posZ)[axis]);
    }

    @Redirect(method = {"extractBackgroundCompat", "charTypedCompat"}, at = @At(value = "FIELD",
            target = "Lcom/hbm/api/entity/RadarEntry;posX:I"))
    private int wfntm$x(RadarEntry e) {
        return wfntm$seen(e, 0);
    }

    @Redirect(method = {"extractBackgroundCompat", "charTypedCompat"}, at = @At(value = "FIELD",
            target = "Lcom/hbm/api/entity/RadarEntry;posZ:I"))
    private int wfntm$z(RadarEntry e) {
        return wfntm$seen(e, 1);
    }

    @Redirect(method = "extractForegroundCompat", at = @At(value = "FIELD", ordinal = 0,
            target = "Lcom/hbm/api/entity/RadarEntry;posX:I"))
    private int wfntm$hoverX(RadarEntry e) {
        return wfntm$seen(e, 0);
    }

    @Redirect(method = "extractForegroundCompat", at = @At(value = "FIELD", ordinal = 0,
            target = "Lcom/hbm/api/entity/RadarEntry;posZ:I"))
    private int wfntm$hoverZ(RadarEntry e) {
        return wfntm$seen(e, 1);
    }
}
