package com.wf.wfntm.mixin.ntmspace;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.ntmspace.world.structure.BodyNbtStructure;
import com.ntmspace.world.structure.BodyStructures;
import com.wf.wfntm.empyrean.PlanetGenerator;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Space places its bases by its own biome map only; on a cube planet, by the planet's. */
@Mixin(value = BodyNbtStructure.class, remap = false)
public abstract class SpaceStructureMixin {
    @WrapOperation(method = "findGenerationPoint", at = @At(value = "INVOKE",
            target = "Lcom/ntmspace/world/structure/BodyStructures;biomeAt(Lcom/ntmspace/world/structure/BodyStructures$Body;Lnet/minecraft/world/level/biome/BiomeSource;II)Lcom/ntmspace/world/structure/BodyStructures$Biome;"))
    private BodyStructures.Biome wfntm$cubeBiome(BodyStructures.Body body, BiomeSource source, int chunkX, int chunkZ,
            Operation<BodyStructures.Biome> flat, @Local(argsOnly = true) Structure.GenerationContext context) {
        return context.chunkGenerator() instanceof PlanetGenerator planet
                ? planet.structureBiome(body, context.seed(), context.randomState(), chunkX, chunkZ)
                : flat.call(body, source, chunkX, chunkZ);
    }
}
