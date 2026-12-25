package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.ntmspace.client.WarSky;
import com.ntmspace.trait.CelestialTraits;
import com.ntmspace.world.SolarSystem;
import com.wf.wfntm.empyrean.NtmEnvironment;
import com.wf.wfntm.empyrean.client.SkyEffects;
import dev.golem.core.render.Sky;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NTM: Space's war is drawn in Empyrean's sky too ({@link SkyEffects}), and an invasion's meteors fall there: their tick is
 * skipped under a sky that is not Space's ({@link SpaceSkyMixin}), and they would pile up.
 */
@Mixin(value = WarSky.class, remap = false)
public abstract class SpaceWarSkyMixin implements SkyEffects.War {
    @Shadow
    static void shockwaves(Sky sky, ClientLevel level, float partialTicks) {
    }

    @Shadow
    private static void railguns(Sky sky, SolarSystem.Body body, float solarAngle) {
    }

    @Shadow
    private static void meteors(Sky sky, float partialTicks) {
    }

    @Override
    public void wfntm$draw(Sky sky) {
        shockwaves(sky, sky.level(), sky.partialTick());
        railguns(sky, SolarSystem.body(CelestialTraits.bodyOf(sky.level())), sky.celestialAngle());
        meteors(sky, sky.partialTick());
    }

    @ModifyExpressionValue(method = "tickMeteors", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/world/SpaceSkies;body(Lnet/minecraft/world/level/Level;)Lcom/ntmspace/world/SolarSystem$Body;"))
    private static SolarSystem.Body wfntm$meteorsFall(SolarSystem.Body body, @Local(argsOnly = true) ClientLevel level) {
        return NtmEnvironment.owns(level) ? SolarSystem.body(CelestialTraits.KERBIN) : body;
    }
}
