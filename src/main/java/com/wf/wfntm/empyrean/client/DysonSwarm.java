package com.wf.wfntm.empyrean.client;

import com.golem.spacemod.api.map.client.MapPanel;
import com.golem.spacemod.api.map.client.MapPick;
import com.golem.spacemod.api.map.client.MapPicture;
import com.golem.spacemod.api.map.client.StarMap;
import com.golem.spacemod.api.map.client.StarMapLayer;
import com.golem.spacemod.api.sky.client.BodySight;
import com.golem.spacemod.api.sky.client.SkyDraw;
import com.golem.spacemod.space.Universe;
import com.mojang.blaze3d.platform.GlStateManager;
import com.ntmspace.trait.CBT_Dyson;
import com.ntmspace.trait.CelestialTraits;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.mixin.ntmspace.SpaceDysonInvoker;
import dev.golem.core.render.Sky;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** NTM: Space's Dyson swarms, three rings of dots round the star, in Empyrean's sky and on its star map. */
public final class DysonSwarm {
    /** The rings' radius in the star's own, as in Space's sky. */
    private static final double REACH = 2;
    private static final float TILT = 80 * Mth.DEG_TO_RAD;
    private static final int ON_MAP = 1200;
    private static final int COLOR = 0xFFFFD27F;
    private static final ResourceLocation GLOW_AT = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "dyson_glow");
    private static final Sky.Texture GLOW = Sky.Texture.of(WfNtm.MOD_ID, "dyson_glow");
    /** The one point of sky the members are drawn in. */
    private static AbstractTexture glow;

    private DysonSwarm() {
    }

    public static void init() {
        StarMap.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "dyson_swarm"), new StarMapLayer() {
            @Override
            public void panel(MapPick pick, MapPanel panel) {
                if (pick.body() != null && pick.body().isStar() && size() > 0) {
                    panel.fact(Component.translatable("wfntm.empyrean.dyson_swarm"), Component.literal(String.format("%,d", size())));
                }
            }

            @Override
            public void draw(MapPicture picture, GuiGraphics graphics, Font font) {
                Universe.Entry star = picture.moment().universe().star();
                MapPicture.Ball ball = picture.ball(star);
                Vec3 centre = picture.moment().position(star.key());
                int size = size(), step = Mth.positiveCeilDiv(Math.max(1, size), ON_MAP);
                float time = time(picture.moment().tick(), picture.moment().partial());
                List<MapPicture.Point> members = new ArrayList<>();
                double widest = 0;
                for (int i = 0; i < size; i += step) {
                    MapPicture.Point at = picture.place(centre.add(member(i, time).scale(REACH * star.radius())));
                    members.add(at);
                    widest = Math.max(widest, Mth.length(at.x() - ball.x(), at.y() - ball.y()));
                }
                // the map draws the star larger than its place among the orbits: the rings keep to the ball
                float scale = (float) (REACH * ball.radius() / widest);
                for (MapPicture.Point member : members) {
                    float x = (member.x() - ball.x()) * scale, y = (member.y() - ball.y()) * scale;
                    int left = (int) (ball.x() + x), top = (int) (ball.y() + y);
                    if (!(member.behind() && Mth.length(x, y) < ball.radius())
                            && left > picture.left() && left < picture.right() && top < picture.bottom()) {
                        graphics.fill(left, top, left + 1, top + 1, COLOR);
                    }
                }
            }
        });
    }

    private static int size() {
        CBT_Dyson swarms = CelestialTraits.getTrait(CelestialTraits.KERBOL, CBT_Dyson.class, true);
        return swarms == null ? 0 : swarms.size();
    }

    private static float time(long tick, double partial) {
        return (float) ((tick + partial) / 800);
    }

    /** Where a member is, universe axes, the rings' radius 1. */
    private static Vec3 member(int i, float time) {
        float[] p = SpaceDysonInvoker.wfntm$member(i / 3, time, Mth.cos(i + time), Mth.sin(i + time));
        int ring = i % 3;
        return new Vec3(p[0], p[1], p[2]).xRot(TILT).yRot((ring == 2 ? -60 : ring * 60) * Mth.DEG_TO_RAD);
    }

    static void draw(SkyDraw draw, Sky sky) {
        int size = size();
        BodySight star = size == 0 ? null : draw.sky().bodies().stream().filter(BodySight::star).findFirst().orElse(null);
        if (star == null || !star.risen()) {
            return;
        }
        // one point of the screen wide at the sky's 100 blocks
        double half = 100 / draw.projection().m11() / Minecraft.getInstance().getWindow().getHeight();
        double near = Math.tan(star.angularRadius());
        Vec3 right = star.direction().cross(Math.abs(star.direction().y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize().scale(half);
        Vec3 up = right.cross(star.direction());
        float time = time(draw.sky().tick(), draw.sky().partialTick());
        float[] quads = new float[size * 20];
        int n = 0;
        for (int i = 0; i < size; i++) {
            Vec3 member = draw.sky().toSky(member(i, time)).scale(REACH);
            double behind = member.dot(star.direction());
            if (behind > 0 && member.lengthSqr() - behind * behind < 1) {
                continue;
            }
            Vec3 at = star.direction().add(member.scale(near)).normalize().scale(100);
            for (int k = 0; k < 4; k++) {
                Vec3 corner = at.add(right.scale(k == 0 || k == 3 ? -1 : 1)).add(up.scale(k < 2 ? -1 : 1));
                quads[n++] = (float) corner.x;
                quads[n++] = (float) corner.y;
                quads[n++] = (float) corner.z;
                n += 2;
            }
        }
        copyGlow(draw, star.direction().add(up.normalize().scale(near * REACH * 1.4)));
        float lit = 1 - (float) draw.sky().starVisibility();
        sky.texturedQuads(GLOW, Sky.Blend.ALPHA, lit, lit, lit, 1 - draw.level().getRainLevel(draw.partialTick()), Arrays.copyOf(quads, n));
    }

    /**
     * A member hides the star, not the air before it: it is drawn in the light of the sky beside the star. In black it
     * would show through clouds, which are laid over the sky as if that light were in front of them.
     */
    private static void copyGlow(SkyDraw draw, Vec3 beside) {
        if (glow == null) {
            glow = new AbstractTexture() {
                @Override
                public void load(ResourceManager resources) {
                }
            };
            Minecraft.getInstance().getTextureManager().register(GLOW_AT, glow);
        }
        Vector4f at = new Vector4f((float) beside.x, (float) beside.y, (float) beside.z, 0).mul(draw.view()).mul(draw.projection());
        if (at.w <= 0) {
            return;
        }
        int width = GlStateManager.Viewport.width(), height = GlStateManager.Viewport.height();
        int x = Mth.clamp((int) ((at.x / at.w + 1) / 2 * width), 0, width - 1), y = Mth.clamp((int) ((at.y / at.w + 1) / 2 * height), 0, height - 1);
        glow.bind();
        // without alpha, which the sky leaves at anything
        GL11.glCopyTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGB, x, y, 1, 1, 0);
        glow.setFilter(false, false);
    }
}
