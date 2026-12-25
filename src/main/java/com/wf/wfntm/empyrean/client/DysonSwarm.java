package com.wf.wfntm.empyrean.client;

import com.golem.spacemod.api.map.client.MapPanel;
import com.golem.spacemod.api.map.client.MapPick;
import com.golem.spacemod.api.map.client.MapPicture;
import com.golem.spacemod.api.map.client.StarMap;
import com.golem.spacemod.api.map.client.StarMapLayer;
import com.golem.spacemod.api.sky.client.BodySight;
import com.golem.spacemod.api.sky.client.SkyDraw;
import com.golem.spacemod.space.Universe;
import com.ntmspace.trait.CBT_Dyson;
import com.ntmspace.trait.CelestialTraits;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.mixin.ntmspace.SpaceDysonInvoker;
import dev.golem.core.render.Sky;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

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
        float[] quads = new float[size * 12];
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
            }
        }
        sky.quads(Sky.Blend.ALPHA, 0, 0, 0, 1 - draw.level().getRainLevel(draw.partialTick()), Arrays.copyOf(quads, n));
    }
}
