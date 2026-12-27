package com.wf.wfntm.plant.client;

import com.hbm.client.model.WavefrontObj;
import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.wfntm.WfNtm;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import static net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;

/** A machine's moving parts, each about its joint: models/machine/{name}.obj and its texture. */
record PlantModel(WavefrontObj model, RenderType type) {

    PlantModel(String name) {
        this(WavefrontObj.load(at("models/machine/" + name + ".obj")), RenderType.entityCutoutNoCull(at("textures/machine/" + name + ".png")));
    }

    private static ResourceLocation at(String path) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path);
    }

    void part(String name, Vector3f at, Quaternionf turn, PoseStack pose, MultiBufferSource buffers, int light) {
        stretched(name, at, 1, turn, pose, buffers, light);
    }

    /** {@code height}: of its own, along its y. */
    void stretched(String name, Vector3f at, float height, Quaternionf turn, PoseStack pose, MultiBufferSource buffers, int light) {
        if (height <= 0) {
            return;
        }
        pose.pushPose();
        pose.translate(at.x, at.y, at.z);
        pose.mulPose(turn);
        pose.scale(1, height, 1);
        model.renderPart(name, pose.last(), buffers.getBuffer(type), light, NO_OVERLAY);
        pose.popPose();
    }
}
