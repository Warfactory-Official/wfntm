package com.wf.wfntm.empyrean.client;

import com.golem.spacemod.api.sky.client.BodySight;
import com.golem.spacemod.api.sky.client.SkyDraw;
import com.golem.spacemod.api.sky.client.SkyRenderEvent;
import com.golem.spacemod.api.sky.client.SkyState;
import com.golem.spacemod.space.SpaceLevels;
import com.golem.spacemod.space.Universe;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.ntmspace.client.WarSky;
import com.ntmspace.world.NukeShocks;
import com.ntmspace.world.SolarSystem;
import com.wf.wfntm.empyrean.SpaceAir;
import com.wf.wfntm.mixin.ntmspace.GolemSkyInvoker;
import dev.golem.core.render.Sky;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.Arrays;
import java.util.function.Consumer;

/** What NTM: Space draws in its own sky, in Empyrean's: planets' rings, nuclear blasts on them, war, Dyson swarms. */
public final class SkyEffects {
    /** NTM: Space's war sky, which draws with private methods ({@code SpaceWarSkyMixin}). */
    public interface War {
        void wfntm$draw(Sky sky);
    }

    private static final Sky.Texture RINGS = Sky.Texture.of("ntmspace", "textures/misc/space/rings.png");
    private static final Sky.Texture FLARE = Sky.Texture.of("ntmspace", "textures/misc/space/flare.png");
    private static final Sky.Texture SHOCKWAVE = Sky.Texture.of("hbm", "textures/particle/shockwave.png");
    private static final War WAR = (War) (Object) new WarSky();
    private static final int PIECES = 96;
    /** Pieces along a shock wave's side. */
    private static final int WAVE = 40;
    /** Ticks a blast is seen for. */
    private static final float BLAST = 220;
    /** The least a blast's flash is seen as, radians: a point of light on a planet that is a point itself. */
    private static final double GLINT = 0.004;

    /** A body as it stands in the sky, the one the camera is at among them; vectors in the sky's axes, blocks. */
    private record Seen(String name, Vec3 centre, double radius, Quaterniond turn, float shown) {
    }

    private SkyEffects() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener((SkyRenderEvent.AfterStars event) -> {
            Sky sky = sky(event.draw());
            each(event.draw(), body -> rings(sky, body, event.sky(), false));
        });
        NeoForge.EVENT_BUS.addListener((SkyRenderEvent.AfterBodies event) -> {
            SkyDraw draw = event.draw();
            Sky sky = sky(draw);
            each(draw, body -> {
                rings(sky, body, event.sky(), true);
                blasts(sky, body);
            });
            DysonSwarm.draw(draw, sky);
            if (!SpaceLevels.isSpace(draw.level()) && Universe.client().home(draw.level().dimension()) != null) {
                WAR.wfntm$draw(sky);
            }
        });
    }

    private static Sky sky(SkyDraw draw) {
        PoseStack pose = new PoseStack();
        pose.mulPose(new Matrix4f(draw.view()));
        RenderSystem.setProjectionMatrix(new Matrix4f(draw.projection()), RenderSystem.getVertexSorting());
        return GolemSkyInvoker.wfntm$create(draw.level(), pose, draw.partialTick(), draw.level().getTimeOfDay(draw.partialTick()), 0);
    }

    private static void each(SkyDraw draw, Consumer<Seen> to) {
        SkyState state = draw.sky();
        if (state.home() != null) {
            var turn = state.frame().home().rot().conjugate();
            to.accept(new Seen(SpaceAir.name(Universe.client().entry(state.home())), state.homeCentre(), state.homeRadius(),
                    new Quaterniond(turn.x(), turn.y(), turn.z(), turn.w()), (float) state.ballShown()));
        }
        for (BodySight body : state.bodies()) {
            if (body.risen() && body.entry() != null) {
                to.accept(new Seen(SpaceAir.name(body.entry()), body.direction().scale(body.distance()), body.radius(), body.orientation(), 1));
            }
        }
    }

    /**
     * The part of a body's rings on this side of its horizon, drawn over it, or the rest, which it hides where it stands
     * before them.
     */
    private static void rings(Sky sky, Seen body, SkyState state, boolean near) {
        SolarSystem.Body known = SolarSystem.body(body.name());
        if (known == null || known.rings == null) {
            return;
        }
        double reach = body.radius() * known.rings[1], distance = body.centre().length(), tilt = known.rings[0] * Mth.DEG_TO_RAD;
        double scale = 100 / (distance + reach);
        Vec3 centre = body.centre().scale(scale);
        // about the poles, which are x, leaning toward y
        Vec3 a = turned(body.turn(), -Math.sin(tilt), Math.cos(tilt), 0).scale(reach), b = turned(body.turn(), 0, 0, 1).scale(reach);
        double horizon = -body.radius() * body.radius();
        float[] quads = new float[PIECES * 20];
        int n = 0;
        for (int i = 0; i < PIECES; i++) {
            double middle = (i + 0.5) / PIECES * Math.PI * 2;
            if (a.scale(Math.cos(middle)).add(b.scale(Math.sin(middle))).dot(body.centre()) < horizon != near) {
                continue;
            }
            for (int k = 0; k < 4; k++) {
                double angle = (i + (k == 2 ? 1 : 0)) / (double) PIECES * Math.PI * 2, out = k == 0 || k == 3 ? 0 : 1;
                double x = Math.cos(angle) * out, y = Math.sin(angle) * out;
                n = vertex(quads, n, centre.add(a.scale(x * scale)).add(b.scale(y * scale)), x, y);
            }
        }
        sky.texturedQuads(RINGS, Sky.Blend.ADDITIVE, known.rings[2], known.rings[3], known.rings[4], (float) state.starVisibility(),
                Arrays.copyOf(quads, n));
    }

    private static void blasts(Sky sky, Seen body) {
        long now = sky.level().getGameTime();
        double distance = body.centre().length();
        if (body.shown() <= 0 || distance <= body.radius()) {
            return;
        }
        Vec3 toCamera = body.centre().scale(-1 / distance);
        Vec3 pole = turned(body.turn(), 1, 0, 0), right = toCamera.cross(pole);
        if (right.lengthSqr() < 1.0E-6) {
            right = toCamera.cross(turned(body.turn(), 0, 1, 0));
        }
        right = right.normalize();
        Vec3 up = right.cross(toCamera);
        for (NukeShocks.Shock shock : NukeShocks.clientShocks(body.name(), now)) {
            float age = (now - shock.time() + sky.partialTick()) / BLAST;
            // Space knows a blast's place only on the side it shows, 0 to 1 across: spread over what is in sight here
            double x = shock.centerX() * 2 - 1, y = 1 - shock.centerY() * 2, off = Math.hypot(x, y);
            double down = off * Math.acos(body.radius() / distance) * 0.8;
            Vec3 out = right.scale(x).add(up.scale(y)).normalize().scale(Math.sin(down)).add(toCamera.scale(Math.cos(down)));
            Vec3 at = body.centre().add(out.scale(body.radius()));
            double far = at.length(), size = body.radius() * shock.strength();
            float flash = Math.max(0, 1 - age * 4);
            glow(sky, FLARE, at, Math.max(size * 0.35, GLINT * far), 1, 0.9F, 0.7F, flash * body.shown());
            glow(sky, FLARE, at, size * 0.2, 1, 0.45F, 0.15F, (1 - age) * body.shown());
            wave(sky, body, out, size * 0.6 * Math.sqrt(age) / body.radius(), (1 - age) * 0.7F * body.shown());
        }
    }

    /** The shock wave round the ground at {@code out}, bent over the globe, {@code reach} radians to its edge. */
    private static void wave(Sky sky, Seen body, Vec3 out, double reach, float a) {
        Vec3 east = out.cross(Math.abs(out.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize(), north = out.cross(east);
        double distance = body.centre().length(), horizon = -body.radius() / distance;
        float[] quads = new float[WAVE * WAVE * 20];
        int n = 0;
        for (int i = 0; i < WAVE * WAVE; i++) {
            if (onGlobe(out, east, north, (i % WAVE + 0.5) / WAVE * 2 - 1, (i / WAVE + 0.5) / WAVE * 2 - 1, reach)
                    .dot(body.centre()) / distance > horizon) {
                continue;
            }
            for (int k = 0; k < 4; k++) {
                double u = (i % WAVE + (k == 0 || k == 3 ? 0 : 1)) * 2.0 / WAVE - 1, v = (i / WAVE + (k < 2 ? 0 : 1)) * 2.0 / WAVE - 1;
                Vec3 at = body.centre().add(onGlobe(out, east, north, u, v, reach).scale(body.radius()));
                n = vertex(quads, n, at.normalize().scale(100), u, v);
            }
        }
        sky.texturedQuads(SHOCKWAVE, Sky.Blend.ADDITIVE, 1, 0.85F, 0.7F, a, Arrays.copyOf(quads, n));
    }

    private static Vec3 onGlobe(Vec3 out, Vec3 east, Vec3 north, double u, double v, double reach) {
        double way = Math.max(1.0E-9, Math.hypot(u, v));
        return out.scale(Math.cos(way * reach)).add(east.scale(u).add(north.scale(v)).scale(Math.sin(way * reach) / way));
    }

    /** A picture that faces the camera, {@code size} blocks to its edge. */
    private static void glow(Sky sky, Sky.Texture texture, Vec3 at, double size, float r, float g, float b, float a) {
        Vec3 toward = at.normalize();
        Vec3 right = toward.cross(Math.abs(toward.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize().scale(size / at.length() * 100);
        quad(sky, texture, toward.scale(100), right, right.cross(toward), r, g, b, a);
    }

    private static void quad(Sky sky, Sky.Texture texture, Vec3 middle, Vec3 right, Vec3 up, float r, float g, float b, float a) {
        if (a <= 0) {
            return;
        }
        float[] quad = new float[20];
        int n = 0;
        for (int k = 0; k < 4; k++) {
            double x = k == 0 || k == 3 ? -1 : 1, y = k < 2 ? -1 : 1;
            n = vertex(quad, n, middle.add(right.scale(x)).add(up.scale(y)), x, y);
        }
        sky.texturedQuads(texture, Sky.Blend.ADDITIVE, r, g, b, a, quad);
    }

    private static int vertex(float[] into, int n, Vec3 at, double u, double v) {
        into[n++] = (float) at.x;
        into[n++] = (float) at.y;
        into[n++] = (float) at.z;
        into[n++] = (float) (u + 1) / 2;
        into[n++] = (float) (v + 1) / 2;
        return n;
    }

    private static Vec3 turned(Quaterniond turn, double x, double y, double z) {
        Vector3d v = turn.transform(new Vector3d(x, y, z));
        return new Vec3(v.x, v.y, v.z);
    }
}
