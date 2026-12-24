package com.wf.wfntm.mixin;

import com.hbm.api.entity.RadarEntry;
import com.hbm.tileentity.machine.TileEntityMachineRadarNT;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * NTM's radar ranges over a cube planet's edges. Its entries keep their real coordinates; only the measuring is
 * unfolded.
 */
@Mixin(value = TileEntityMachineRadarNT.class, remap = false)
public abstract class RadarSeamMixin {
    @Unique
    private double[] wfntm$seen(double x, double z) {
        BlockEntity self = (BlockEntity) (Object) this;
        BlockPos at = self.getBlockPos();
        return NtmSeams.seen(self.getLevel(), at.getX() + 0.5, at.getZ() + 0.5, x, z);
    }

    // Continuum 1.0.8 measures in allocateTargets, 1.0.10 in scanInto
    @Redirect(method = "/^(allocateTargets|scanInto)$/", at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/world/entity/Entity;getX()D"))
    private double wfntm$rangeX(Entity e) {
        return wfntm$seen(e.getX(), e.getZ())[0];
    }

    @Redirect(method = "/^(allocateTargets|scanInto)$/", at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/world/entity/Entity;getZ()D"))
    private double wfntm$rangeZ(Entity e) {
        return wfntm$seen(e.getX(), e.getZ())[1];
    }

    @Redirect(method = {"getRedPower", "getNearestEntry"}, at = @At(value = "FIELD",
            target = "Lcom/hbm/api/entity/RadarEntry;posX:I"))
    private int wfntm$entryX(RadarEntry e) {
        return (int) Math.floor(wfntm$seen(e.posX, e.posZ)[0]);
    }

    @Redirect(method = {"getRedPower", "getNearestEntry"}, at = @At(value = "FIELD",
            target = "Lcom/hbm/api/entity/RadarEntry;posZ:I"))
    private int wfntm$entryZ(RadarEntry e) {
        return (int) Math.floor(wfntm$seen(e.posX, e.posZ)[1]);
    }
}
