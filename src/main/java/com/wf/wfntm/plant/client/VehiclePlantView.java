package com.wf.wfntm.plant.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.wf.combinedassault.pack.CommonAssetsManager;
import com.wf.combinedassault.render.entity.vehicle.VehicleFrame;
import com.wf.combinedassault.render.gem.GemRenderPreview;
import com.wf.combinedassault.render.model.VehicleModelInstance;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.gemrender.direct.DirectRenderer;
import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.wfntm.mixin.VehicleModelAccessor;
import com.wf.wfntm.plant.VehiclePlant;
import com.wf.wfntm.plant.VehiclePlantTile;
import com.wf.wfntm.plant.VehicleRecipes;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/** The vehicle turning in a screen: whole in green, what is built of it over that. */
final class VehiclePlantView {

    private static final float TILT = 0.2F;
    /** Milliseconds a turn takes. */
    private static final int TURN = 16_000;
    /** Of the view, left free round the vehicle. */
    private static final float MARGIN = 0.94F;
    /** Bones slimmer than this both ways are antennas: may be cut off. */
    private static final float SLIM = 0.25F;
    /** Room for depth between the panel and tooltips. */
    private static final float DEPTH = 200;

    @Nullable
    private ResourceLocation vehicle;
    /** Never in the level. */
    @Nullable
    private AbstractVehicle ghost;
    /** Of its model, in the model's coordinates; null until that is loaded. */
    @Nullable
    private AABB size;

    void draw(GuiGraphics graphics, VehiclePlantTile plant, int x, int y, int width, int height, float partial) {
        ResourceLocation wanted = VehicleRecipes.vehicle(plant.module.getRecipe());
        Vec3 origin = wanted == null ? null : VehiclePlant.origin(plant.getBlockPos(), plant.facing(), wanted);
        if (origin == null) {
            return;
        }
        if (!wanted.equals(vehicle)) {
            vehicle = wanted;
            size = null;
            ghost = CommonAssetsManager.vehicleDataManager().getVehicleData(wanted).map(data -> {
                // where the real one is built: its suspension stands on what is there
                AbstractVehicle built = data.construct(plant.getLevel(), origin, 0, plant.facing().toYRot());
                built.setDisplayId(wanted);
                built.initData();
                built.initDisplayData();
                return built;
            }).orElse(null);
        }
        if (ghost != null) {
            // posed once a tick, and maybe before its model is there
            ghost.tickCount++;
            if (size == null) {
                size = size(ghost);
            }
        }
        if (size == null) {
            return;
        }
        float across = (float) Math.hypot(size.getXsize(), size.getZsize()), high = (float) size.getYsize();
        float scale = MARGIN * Math.min(width / across, height / (high * Mth.cos(TILT) + across * Mth.sin(TILT)));

        graphics.flush();
        graphics.enableScissor(x, y, x + width, y + height);
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(x + width / 2F, y + height / 2F, DEPTH);
        pose.scale(scale, scale, -scale);
        pose.mulPose(new Quaternionf().rotateZ(Mth.PI).rotateX(-TILT).rotateY(Util.getMillis() % TURN * Mth.TWO_PI / TURN));
        Vec3 hull = ghost.centerOffset;
        Vector3f middle = size.getCenter().subtract(hull).toVector3f().rotate(ghost.rotYXZ(1)).add(hull.toVector3f());
        pose.translate(-middle.x, -middle.y, -middle.z);
        Lighting.setupForEntityInInventory();
        EntityRenderDispatcher entities = Minecraft.getInstance().getEntityRenderDispatcher();
        entities.setRenderShadow(false);
        entities.render(ghost, 0, 0, 0, 0, 1, pose, graphics.bufferSource(), LightTexture.FULL_BRIGHT);
        entities.setRenderShadow(true);
        graphics.flush();
        GemRenderPreview.draw(ghost, pose, LightTexture.FULL_BRIGHT);
        green(graphics, x, y, width, height);
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        if (Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(plant) instanceof VehiclePlantRenderer renderer) {
            pose.translate(0, -VehiclePlantRenderer.lift(plant, hull), 0);
            renderer.built(plant, partial, pose, graphics.bufferSource(), LightTexture.FULL_BRIGHT);
            graphics.flush();
            DirectRenderer.flushGui();
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        }
        Lighting.setupFor3DItems();
        pose.popPose();
        graphics.disableScissor();
    }

    /** An entity's own box is one block wide on a client. */
    @Nullable
    private static AABB size(AbstractVehicle vehicle) {
        VehicleModelInstance shown = VehicleFrame.prepare(vehicle, 1);
        GemRenderGltfModel model = shown != null && shown.model() instanceof VehicleModelAccessor loaded ? loaded.wfntm$gltf() : null;
        if (model == null) {
            return null;
        }
        Matrix4f[] bones = model.restPalette();
        Vector3f low = new Vector3f(Float.MAX_VALUE), high = new Vector3f(-Float.MAX_VALUE);
        float[] box = new float[6];
        for (int i = 0; i < model.bounds().size(); i++) {
            model.bounds().box(i, box);
            Matrix4f bone = bones[model.bounds().slot(i)];
            Vector3f from = new Vector3f(Float.MAX_VALUE), to = new Vector3f(-Float.MAX_VALUE);
            for (int corner = 0; corner < 8; corner++) {
                Vector3f at = bone.transformPosition(new Vector3f(box[(corner & 1) * 3], box[1 + (corner >> 1 & 1) * 3], box[2 + (corner >> 2) * 3]));
                from.min(at);
                to.max(at);
            }
            if (to.x - from.x > SLIM || to.z - from.z > SLIM) {
                low.min(from);
                high.max(to);
            }
        }
        return new AABB(new Vec3(low), new Vec3(high));
    }

    /** Leaves only green of what is drawn there. */
    private static void green(GuiGraphics graphics, int x, int y, int width, int height) {
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.DST_COLOR, GlStateManager.DestFactor.ZERO);
        RenderSystem.disableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder quad = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        graphics.pose().pushPose();
        graphics.pose().setIdentity();
        Matrix4f at = graphics.pose().last().pose();
        int tint = 0xFF00C800;
        quad.addVertex(at, x, y, 0).setColor(tint);
        quad.addVertex(at, x, y + height, 0).setColor(tint);
        quad.addVertex(at, x + width, y + height, 0).setColor(tint);
        quad.addVertex(at, x + width, y, 0).setColor(tint);
        BufferUploader.drawWithShader(quad.buildOrThrow());
        graphics.pose().popPose();
        RenderSystem.enableDepthTest();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }
}
