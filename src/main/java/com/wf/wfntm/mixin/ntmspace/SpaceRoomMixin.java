package com.wf.wfntm.mixin.ntmspace;

import com.golem.spacemod.api.planet.Seams;
import com.golem.spacemod.planet.world.Aprons;
import com.golem.spacemod.planet.world.PlanetGeometry;
import com.golem.spacemod.planet.world.PlanetLevels;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.ntmspace.atmosphere.AtmosphereBlob;
import com.ntmspace.atmosphere.AtmosphereProvider;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * A sealed room reaches over a cube edge: it fills the apron there, which mirrors the far face, and whatever stands on
 * the far face is in the room where its mirror is.
 * shortcut: an apron is 32 blocks deep, and a room reaching further past an edge counts as open; cut it with a door.
 */
@Mixin(value = AtmosphereBlob.class, remap = false)
public abstract class SpaceRoomMixin {
    @Shadow
    @Final
    protected AtmosphereProvider handler;

    @WrapMethod(method = "contains(Lnet/minecraft/core/BlockPos;)Z")
    private boolean wfntm$containsOverEdges(BlockPos pos, Operation<Boolean> original) {
        BlockPos plain = new BlockPos(pos.getX(), pos.getY(), pos.getZ());
        if (original.call(plain)) {
            return true;
        }
        PlanetGeometry cube = PlanetLevels.geometry(handler.atmosphereLevel());
        if (cube != null && cube.layout().nearEdge(plain.getX(), plain.getZ())) {
            for (BlockPos mirror : Aprons.mirrors(cube, plain)) {
                if (original.call(mirror)) {
                    return true;
                }
            }
        }
        return false;
    }

    // in block logic a step over an edge is a position that is looked up as the far block, not as its mirror
    @WrapMethod(method = "run")
    private void wfntm$fillPlainly(Operation<Void> original) {
        Seams.plainly(original::call);
    }

    @WrapMethod(method = "removeBlock")
    private void wfntm$removePlainly(BlockPos pos, Operation<Void> original) {
        Seams.plainly(() -> original.call(pos));
    }
}
