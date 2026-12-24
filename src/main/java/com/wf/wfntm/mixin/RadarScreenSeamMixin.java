package com.wf.wfntm.mixin;

import com.hbm.api.entity.RadarEntry;
import com.hbm.client.render.RenderRadarScreen;
import com.hbm.tileentity.machine.TileEntityMachineRadarScreen;
import com.wf.wfntm.empyrean.NtmSeams;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The same for the radar screen block. */
@Mixin(value = RenderRadarScreen.class, remap = false)
public abstract class RadarScreenSeamMixin {
    @Redirect(method = "extract(Lcom/hbm/tileentity/machine/TileEntityMachineRadarScreen;Lcom/hbm/client/render/RenderRadarScreen$State;FLnet/minecraft/world/phys/Vec3;)V",
            at = @At(value = "FIELD", target = "Lcom/hbm/api/entity/RadarEntry;posX:I"))
    private int wfntm$x(RadarEntry e, TileEntityMachineRadarScreen screen, RenderRadarScreen.State state,
                        float partialTick, Vec3 camera) {
        return (int) Math.floor(NtmSeams.seen(screen.getLevel(), screen.refX, screen.refZ, e.posX, e.posZ)[0]);
    }

    @Redirect(method = "extract(Lcom/hbm/tileentity/machine/TileEntityMachineRadarScreen;Lcom/hbm/client/render/RenderRadarScreen$State;FLnet/minecraft/world/phys/Vec3;)V",
            at = @At(value = "FIELD", target = "Lcom/hbm/api/entity/RadarEntry;posZ:I"))
    private int wfntm$z(RadarEntry e, TileEntityMachineRadarScreen screen, RenderRadarScreen.State state,
                        float partialTick, Vec3 camera) {
        return (int) Math.floor(NtmSeams.seen(screen.getLevel(), screen.refX, screen.refZ, e.posX, e.posZ)[1]);
    }
}
