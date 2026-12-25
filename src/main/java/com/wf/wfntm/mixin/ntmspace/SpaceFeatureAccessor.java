package com.wf.wfntm.mixin.ntmspace;

import com.ntmspace.world.gen.legacy.Block17;
import com.ntmspace.world.gen.legacy.MapGen17;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Random;

@Mixin(value = MapGen17.class, remap = false)
public interface SpaceFeatureAccessor {
    @Accessor("range")
    int wfntm$range();

    @Accessor("rand")
    Random wfntm$rand();

    @Accessor("metas")
    byte[] wfntm$metas();

    @Accessor("metas")
    void wfntm$setMetas(byte[] metas);

    @Invoker("recursiveGenerate")
    void wfntm$build(int fromX, int fromZ, int chunkX, int chunkZ, Block17[] blocks);
}
