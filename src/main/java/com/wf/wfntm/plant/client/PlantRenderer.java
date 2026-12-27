package com.wf.wfntm.plant.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.wfntm.plant.VehiclePlantTile;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** What a plant's screen shows of its build. */
interface PlantRenderer extends BlockEntityRenderer<VehiclePlantTile> {

    /** The vehicle as far as it is built, {@code pose} at its origin. */
    void built(VehiclePlantTile plant, float partial, PoseStack pose, MultiBufferSource buffers, int light);

    /** Per lamp from when to when its stage takes, shares of the build, null = the vehicle has none; empty while there is no build. */
    List<float[]> stages(VehiclePlantTile plant);

    /** How far the build is raised over where its model stands. */
    default float lift(VehiclePlantTile plant, Vec3 hull) {
        return 0;
    }

    /** From the first's start to the last's end. */
    @Nullable
    static float[] whole(@Nullable float[]... windows) {
        return Arrays.stream(windows).filter(Objects::nonNull)
                .reduce((a, b) -> new float[]{Math.min(a[0], b[0]), Math.max(a[1], b[1])}).orElse(null);
    }
}
