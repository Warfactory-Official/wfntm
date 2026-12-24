package com.wf.wfntm.mixin.ntmspace;

import com.ntmspace.world.gen.legacy.Block17;
import com.ntmspace.world.gen.legacy.Legacy17World;
import com.ntmspace.world.gen.legacy.MapGen17;
import com.ntmspace.world.gen.legacy.MapGenCrater;
import com.wf.wfntm.empyrean.CubeGround;
import com.wf.wfntm.empyrean.CubeTerrain;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** On a cube planet craters lie on the sphere ({@code SphereCraters}), where they cross edges and show from space. */
@Mixin(value = MapGenCrater.class, remap = false)
public abstract class SpaceCraterMixin extends MapGen17 {
    @Shadow
    @Final
    protected int chancePerChunk;
    @Shadow
    protected int minSize;
    @Shadow
    protected int maxSize;
    @Shadow
    public Block17 regolith;
    @Shadow
    public Block17 rock;

    @Override
    public void generate(Legacy17World world, int chunkX, int chunkZ, Block17[] blocks) {
        CubeGround ground = CubeTerrain.of(world);
        if (ground == null) {
            super.generate(world, chunkX, chunkZ, blocks);
            return;
        }
        rand.setSeed(world.seed() ^ chunkX * 341873128712L ^ chunkZ * 132897987541L);
        ground.craters(chancePerChunk, minSize, maxSize, regolith, rock, rand, chunkX, chunkZ, blocks);
    }
}
