package com.wf.wfntm.empyrean.client;

import com.golem.spacemod.api.clouds.client.CloudRenderEvent;
import com.golem.spacemod.api.sky.client.SkyRenderEvent;
import com.golem.spacemod.client.sky.Climb;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.ntmspace.client.CelestialSkyColors;
import com.ntmspace.world.Atmospheres;
import com.ntmspace.world.CelestialBodies;
import com.ntmspace.world.SkyMath;
import com.ntmspace.world.SpaceSkyColors;
import com.wf.wfntm.empyrean.NtmEnvironment;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;

/**
 * NTM: Space's thick fog on planets whose sky and fog are Empyrean's: Duna's dust storms, and the haze of air above two
 * atmospheres, as Eve's. Space's own fog is off there ({@code SpaceSkyMixin}), and Empyrean cancels the terrain's fog
 * event before Golem Core's fogs see it.
 */
public final class SpaceFog {
    private SpaceFog() {
    }

    public static void init() {
        // last, and cancelled events too: Empyrean cancels to set its own distances
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, ViewportEvent.RenderFog.class, SpaceFog::distances);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ViewportEvent.ComputeFogColor.class, SpaceFog::color);
        NeoForge.EVENT_BUS.addListener(SkyRenderEvent.Post.class, SpaceFog::cover);
        NeoForge.EVENT_BUS.addListener(CloudRenderEvent.Pre.class, SpaceFog::clouds);
    }

    /** Whether the fog has the air's colour: a fluid, blindness and darkness have their own. */
    static boolean airColored(Camera camera) {
        return camera.getFluidInCamera() == FogType.NONE && !(camera.getEntity() instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS)));
    }

    /** The density of the air's own haze at the camera, thinning out with the height as Empyrean's own fog does. */
    private static float haze(Level level, Camera camera) {
        CelestialBodies.Body body = CelestialBodies.of(level);
        return body == null || !applies(level, camera) ? 0
                : SkyMath.fogDensity((float) Atmospheres.pressure(body.name())) * thin(camera);
    }

    private static boolean applies(Level level, Camera camera) {
        return camera.getFluidInCamera() == FogType.NONE && NtmEnvironment.owns(level);
    }

    private static float thin(Camera camera) {
        return (float) (1 - Climb.ballShown(camera.getPosition().y));
    }

    /** The density of a storm, or else of the haze. */
    private static float density(Level level, Camera camera) {
        float storm = applies(level, camera) ? CelestialSkyColors.fogDensity(level) : 0;
        return storm > 0 ? storm * thin(camera) : haze(level, camera);
    }

    private static void distances(ViewportEvent.RenderFog event) {
        Camera camera = event.getCamera();
        float density = density(camera.getEntity().level(), camera);
        float end = density > 0 ? SkyMath.linearFogEnd(density) : Float.MAX_VALUE;
        if (end >= event.getFarPlaneDistance()) {
            return;
        }
        event.setNearPlaneDistance(0);
        event.setFarPlaneDistance(end);
        event.setFogShape(FogShape.SPHERE);
        event.setCanceled(true);
    }

    /** How much of the sky the fog hides, by Space's own measure ({@code CelestialSkyColors.fogIntensity}). */
    static float share(Level level, Camera camera) {
        return Math.min(1, density(level, camera) * 30);
    }

    /** Haze has the colour of the air it is, where Empyrean's horizon has the light it scatters. */
    private static void color(ViewportEvent.ComputeFogColor event) {
        Camera camera = event.getCamera();
        Level level = camera.getEntity().level();
        float share = Math.min(1, haze(level, camera) * 30);
        if (share <= 0 || !airColored(camera)) {
            return;
        }
        Vec3 air = SpaceSkyColors.fogColor(level, level.getTimeOfDay((float) event.getPartialTick()), camera.getPosition());
        event.setRed(Mth.lerp(share, event.getRed(), (float) air.x));
        event.setGreen(Mth.lerp(share, event.getGreen(), (float) air.y));
        event.setBlue(Mth.lerp(share, event.getBlue(), (float) air.z));
    }

    // shortcut: the clouds go all at once, when Empyrean can draw them fainter fade them with the sky
    private static void clouds(CloudRenderEvent.Pre event) {
        if (share(event.camera().getEntity().level(), event.camera()) >= 1) {
            event.setCanceled(true);
        }
    }

    /** The sky goes to the fog's colour as it thickens. */
    private static void cover(SkyRenderEvent.Post event) {
        var draw = event.draw();
        float share = share(draw.level(), draw.camera());
        if (share <= 0) {
            return;
        }
        float[] fog = RenderSystem.getShaderFogColor();
        RenderSystem.defaultBlendFunc();
        fill(fog[0], fog[1], fog[2], share);
    }

    /** Fills the picture with a colour, blended as is set. */
    static void fill(float r, float g, float b, float a) {
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        // the corners are the screen's own
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(new Matrix4f(), RenderSystem.getVertexSorting());
        var view = RenderSystem.getModelViewStack();
        view.pushMatrix().identity();
        RenderSystem.applyModelViewMatrix();
        BufferBuilder quad = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        quad.addVertex(-1, -1, 0).setColor(r, g, b, a);
        quad.addVertex(1, -1, 0).setColor(r, g, b, a);
        quad.addVertex(1, 1, 0).setColor(r, g, b, a);
        quad.addVertex(-1, 1, 0).setColor(r, g, b, a);
        BufferUploader.drawWithShader(quad.buildOrThrow());
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.restoreProjectionMatrix();
    }
}
