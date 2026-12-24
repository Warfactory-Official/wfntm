package com.wf.wfntm.mixin.ntmspace;

import com.ntmspace.world.gen.legacy.Biome17;
import com.ntmspace.world.gen.legacy.LayeredBodyTerrain17;
import com.wf.wfntm.empyrean.CubeGround;
import com.wf.wfntm.empyrean.CubeTerrain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** On a cube planet Space's terrain reads the planet's biomes, not Space's own flat map. */
@Mixin(value = LayeredBodyTerrain17.class, remap = false)
public abstract class SpaceBiomesMixin {
    @Inject(method = "chunkBiomeIds", at = @At("HEAD"), cancellable = true)
    private void wfntm$cubeBiomes(int chunkX, int chunkZ, CallbackInfoReturnable<int[]> cir) {
        CubeGround ground = CubeTerrain.of(this);
        if (ground != null) {
            cir.setReturnValue(ground.biomes(chunkX, chunkZ));
        }
    }

    @Inject(method = "biomeIdAt", at = @At("HEAD"), cancellable = true)
    private void wfntm$cubeBiome(int x, int z, CallbackInfoReturnable<Integer> cir) {
        CubeGround ground = CubeTerrain.of(this);
        if (ground != null) {
            cir.setReturnValue(ground.biome(x, z));
        }
    }

    /** The same map in cells of four blocks, which Space blends heights and finds caves by. */
    @Inject(method = "generationBiome", at = @At("HEAD"), cancellable = true)
    private void wfntm$cubeCell(int cellX, int cellZ, CallbackInfoReturnable<Biome17> cir) {
        CubeGround ground = CubeTerrain.of(this);
        if (ground != null) {
            cir.setReturnValue(biome(ground.biome(cellX * 4, cellZ * 4)));
        }
    }

    @Shadow
    public final Biome17 biome(int id) {
        throw new AssertionError();
    }
}
