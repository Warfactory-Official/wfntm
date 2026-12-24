package com.wf.wfntm.mixin.ntmspace;

import com.golem.spacemod.planet.world.Aprons;
import com.golem.spacemod.planet.world.PlanetGeometry;
import com.golem.spacemod.planet.world.PlanetLevels;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.ntmspace.atmosphere.AtmosphereHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;

/** A block changed near a cube edge has changed for the rooms on the other side of it too ({@link SpaceRoomMixin}). */
@Mixin(value = AtmosphereHandler.class, remap = false)
public abstract class SpaceRoomChangeMixin {
    @WrapMethod(method = "topologyChanged")
    private static void wfntm$changedOverEdges(ServerLevel level, BlockPos pos, Operation<Void> original) {
        original.call(level, pos);
        PlanetGeometry cube = PlanetLevels.geometry(level);
        if (cube != null && cube.layout().nearEdge(pos.getX(), pos.getZ())) {
            for (BlockPos mirror : Aprons.mirrors(cube, pos)) {
                original.call(level, mirror);
            }
        }
    }

    @WrapMethod(method = "hasTopologyInChunk")
    private static boolean wfntm$watchedOverEdges(ServerLevel level, int chunkX, int chunkZ, Operation<Boolean> original) {
        if (original.call(level, chunkX, chunkZ)) {
            return true;
        }
        PlanetGeometry cube = PlanetLevels.geometry(level);
        BlockPos corner = new BlockPos(chunkX << 4, 0, chunkZ << 4);
        if (cube != null && cube.layout().nearEdge(corner.getX(), corner.getZ())) {
            for (BlockPos mirror : Aprons.mirrors(cube, corner)) {
                if (original.call(level, mirror.getX() >> 4, mirror.getZ() >> 4)) {
                    return true;
                }
            }
        }
        return false;
    }
}
