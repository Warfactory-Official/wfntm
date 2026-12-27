package com.wf.wfntm.drone.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.wf.combinedassault.ballistics.component.ComponentKind;
import com.wf.combinedassault.ballistics.component.HullComponents;
import com.wf.gemrender.light.LightSink;
import com.wf.gemrender.light.Lights;
import com.wf.wflib.platform.event.RenderPasses;
import com.wf.wflib.platform.gfx.QuadShader;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.drone.NtmDroneVehicle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Shader-drawn jet flames ({@code wfntm:drone_jet}) under the four pods of NTM's drones, and the light they throw. */
public final class NtmDroneJets {
    private static final QuadShader SHADER = QuadShader.plain(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "drone_jet"));
    /** Depth is written, or the clouds drawn after it paint over it. */
    private static final QuadShader.Pass FLAME = SHADER.premultiplied("flame", true);
    private static final double RANGE = 192;
    /** Nozzles as tools/ntm_drone_pack.py names the pods; mouth radius 0.125. */
    private static final String[] UNITS = {"F", "B", "L", "R"};
    private static final Vector3f[] MOUTHS = {new Vector3f(0, 0.76F, 1.125F), new Vector3f(0, 0.76F, -1.125F),
            new Vector3f(1.125F, 0.76F, 0), new Vector3f(-1.125F, 0.76F, 0)};

    /** {@code at} relative to the camera, {@code flow} unit. */
    private record Jet(Vector3f at, Vector3f flow, float thrust, float seed) {
    }

    private NtmDroneJets() {
    }

    public static void init(IEventBus modBus) {
        SHADER.register(modBus);
        NeoForge.EVENT_BUS.addListener(NtmDroneJets::render);
        Lights.register(NtmDroneJets::shine);
    }

    private static void render(RenderLevelStageEvent e) {
        RenderPasses.Level pass = RenderPasses.afterParticles(e);
        if (pass == null || !SHADER.ready()) {
            return;
        }
        List<Jet> jets = new ArrayList<>();
        drones(pass.camera(), drone -> jets(drone, pass.partialTick(), pass.camera(), jets));
        if (jets.isEmpty()) {
            return;
        }
        jets.sort(Comparator.comparingDouble(j -> -j.at.lengthSquared()));
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer out = FLAME.begin(buffers);
        for (Jet jet : jets) {
            draw(out, pass.pose(), pass.facing(), jet);
        }
        FLAME.end(buffers);
    }

    private static void drones(Vec3 camera, Consumer<NtmDroneVehicle> each) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof NtmDroneVehicle drone && !drone.isDestroyed() && drone.getPower() > 1
                    && drone.distanceToSqr(camera) < RANGE * RANGE) {
                each.accept(drone);
            }
        }
    }

    private static void jets(NtmDroneVehicle drone, float pt, Vec3 camera, List<Jet> into) {
        Quaternionf turn = new Quaternionf().rotateY(-drone.yRotO * Mth.DEG_TO_RAD).rotateX(drone.xRotO * Mth.DEG_TO_RAD)
                .rotateZ(drone.zRotO * Mth.DEG_TO_RAD).slerp(drone.rotYXZShared(), pt);
        Vector3f base = drone.getPosition(pt).subtract(camera).toVector3f();
        Vector3f centre = drone.centerOffset.toVector3f();
        Vector3f flow = turn.transform(new Vector3f(0, -1, 0));
        float pull = Mth.lerp(pt, drone.collectivePitchO, drone.collectivePitch) / 100;
        float power = Math.min(1, drone.getPower() / 100) * (0.4F + 0.6F * Mth.clamp(pull, 0, 1));
        for (int i = 0; i < UNITS.length; i++) {
            float health = health(drone.hullComponents(), UNITS[i]);
            // a damaged pod sputters
            float thrust = power * health * (health < 1 ? 0.7F + 0.3F * Mth.sin((drone.tickCount + pt) * (2.1F + i)) : 1);
            if (thrust > 0.02F) {
                Vector3f at = turn.transform(new Vector3f(MOUTHS[i]).sub(centre)).add(centre).add(base);
                into.add(new Jet(at, flow, thrust, Mth.frac(drone.getId() * 0.37F + i * 0.23F)));
            }
        }
    }

    private static float health(HullComponents systems, String unit) {
        for (int i = 0; i < systems.size(); i++) {
            if (systems.kind(i) == ComponentKind.ROTOR && systems.unit(i).equals(unit)) {
                return systems.effectiveness(i);
            }
        }
        return 1;
    }

    /** The plume turns about its axis to the camera; the glow in the mouth stands for it when seen end-on. */
    private static void draw(VertexConsumer out, Matrix4f pose, Quaternionf facing, Jet jet) {
        float strength = Math.min(1, jet.thrust * 3);
        Vector3f side = new Vector3f(jet.flow).cross(jet.at);
        if (side.lengthSquared() > 1.0E-6F) {
            Vector3f half = new Vector3f(jet.flow).mul(0.2F + 0.75F * jet.thrust);
            quad(out, pose, new Vector3f(jet.at).add(half), side.normalize(0.3F), half, 0, jet, strength);
        }
        float glow = 0.2F + 0.14F * jet.thrust;
        quad(out, pose, jet.at, facing.transform(new Vector3f(glow, 0, 0)), facing.transform(new Vector3f(0, glow, 0)), 1, jet,
                strength);
    }

    private static void quad(VertexConsumer out, Matrix4f pose, Vector3f at, Vector3f x, Vector3f y, float kind, Jet jet,
                             float strength) {
        for (int i = 0; i < 4; i++) {
            int u = i == 1 || i == 2 ? 1 : -1;
            int v = i >= 2 ? 1 : -1;
            QuadShader.vertex(out, pose, at.x + x.x * u + y.x * v, at.y + x.y * u + y.y * v, at.z + x.z * u + y.z * v, u, v,
                    kind, jet.seed, jet.thrust, strength);
        }
    }

    /** One light a drone, below its middle. */
    private static void shine(LightSink sink, float pt) {
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        List<Jet> jets = new ArrayList<>();
        drones(camera, drone -> {
            jets.clear();
            jets(drone, pt, camera, jets);
            float thrust = 0;
            Vector3f at = new Vector3f();
            for (Jet jet : jets) {
                thrust += jet.thrust;
                at.add(jet.at).add(jet.flow.x * 0.5F, jet.flow.y * 0.5F, jet.flow.z * 0.5F);
            }
            if (thrust > 0) {
                at.div(jets.size());
                sink.point(camera.x + at.x, camera.y + at.y, camera.z + at.z, 9, 0xFF9A50, thrust, false, false, 1.5F);
            }
        });
    }
}
