package com.wf.wfntm.mixin;

import com.hbm.saveddata.satellites.Satellite;
import com.hbm.saveddata.satellites.SatelliteDeathRay;
import com.hbm.saveddata.satellites.SatelliteHorizons;
import com.hbm.saveddata.satellites.SatellitePrecisionLaser;
import com.hbm.saveddata.satellites.SatelliteResonator;
import com.wf.wfntm.empyrean.NtmCoverage;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The designators' direct actions, under the same horizon rule as radio commands. */
@Mixin(value = {SatelliteDeathRay.class, SatellitePrecisionLaser.class, SatelliteHorizons.class,
        SatelliteResonator.class}, remap = false)
public abstract class SatelliteCoordCoverageMixin {
    @Inject(method = "onCoordAction", at = @At("HEAD"), cancellable = true)
    private void wfntm$coverage(ServerLevel level, Player player, int x, int y, int z, CallbackInfo ci) {
        if (!NtmCoverage.inView((Satellite) (Object) this, x, z)) {
            if (player != null) {
                player.displayClientMessage(Component.translatable("wfntm.empyrean.below_horizon"), true);
            }
            ci.cancel();
        }
    }
}
