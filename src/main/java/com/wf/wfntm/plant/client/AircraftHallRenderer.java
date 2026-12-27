package com.wf.wfntm.plant.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.combinedassault.render.fx.WorkshopFx;
import com.wf.combinedassault.render.gem.AircraftAssembly;
import com.wf.combinedassault.render.gem.AircraftAssembly.Bridge;
import com.wf.combinedassault.render.gem.VehicleAssembly.Work;
import com.wf.wfntm.plant.VehiclePlant;
import com.wf.wfntm.plant.VehiclePlantTile;
import com.wf.wfntm.plant.VehicleRecipes;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/**
 * CombinedAssault's {@link AircraftAssembly}, its overhead bridges as pairs of booms that meet over the middle and swing up out of
 * the aircraft's way when there is nothing to build (tools/aircraft_hall_model.py).
 * Hall coordinates: middle of the floor at 0, z the way the aircraft faces, +x its left.
 */
public final class AircraftHallRenderer implements PlantRenderer {

    /** Lengths of tools/aircraft_hall_model.py: rails from the middle and over the floor, half an arm. */
    private static final float RAIL = 12, RAILS = 8.5F, LINK = 2.8F;
    /** The bridges' way to each side of the middle, and the parts carts'. */
    private static final float HALF = 11, CARTS = 10.5F;
    /** Where in a cart a part is gripped; its bin's floor. */
    private static final float GRIP = 1.05F, TRAY = 0.5F;
    /** Shoulder and magnet at their highest, below the rails; shoulder to what it hangs from; magnet's height. */
    private static final float HANG = 0.35F, HOOK = 0.85F, TURRET = 0.3125F, MAGNET = 0.4F, TROLLEY = 0.28F;
    /** Underside of the carriage an arm's mast hangs from, over the rails. */
    private static final float CARRIAGE = 0.1875F;
    static final AircraftAssembly.Shop SHOP = new AircraftAssembly.Shop(new Vector3f(-RAIL, GRIP, -HALF), new Vector3f(RAIL, RAILS, HALF),
            -CARTS, CARTS, 2, RAIL, 2 * LINK - 0.02F, VehiclePlantRenderer.TOOL, HANG, HOOK);
    /** What a boom turns on, its way up, and in how many ticks. */
    private static final float HINGE_X = 15.5F, HINGE_Y = 9.5F, RAISED = (float) Math.toRadians(101);
    private static final int LIFT = 50;
    /** Folded up on the raised booms, clear of a rotor; the hoist on the left one's. */
    private static final Bridge[] PARKED = {parked(-4.6F), parked(4.6F)};
    /** Ticks a change of tool begins before its work; ticks the machinery takes from where one build left it. */
    private static final int SWAP = 8, HOMING = 50;
    private static final float STOCK = 9 / 16F;
    /** Share of its time the assembly is told it has: fewer, larger loads, moved without a rush. */
    private static final float PACE = 0.35F;

    private final PlantModel machinery = new PlantModel("aircraft_hall");

    /** One hall's machinery and what it is building; lives in its {@link VehiclePlantTile#release}. */
    private static final class Hall implements Runnable {
        @Nullable
        AircraftAssembly build;
        /** Null until {@link #ready}. */
        @Nullable
        HallMotion motion;
        ResourceLocation vehicle;
        Vec3 origin;
        long opened;
        boolean ready;
        float last;
        boolean begun;
        List<float[]> stages = List.of();
        /** As the build before left it. */
        Bridge[] left = PARKED;
        int homing;
        /** Tick's own, and the one before. */
        Bridge[] now = PARKED;
        final float[][] wheel = new float[2][2], wheelBefore = new float[2][2];
        final float[] sinking = new float[2];
        /** Booms: 0 = down, 1 = up; now and a tick ago. */
        float raised, raisedBefore;
        final Vec3 floor;
        final VehiclePlantSounds sounds;

        Hall(VehiclePlantTile plant) {
            floor = floor(plant);
            sounds = new VehiclePlantSounds(plant, floor, null);
            raised = raisedBefore = plant.module.progress > 0 ? 0 : 1;
        }

        void close() {
            if (build == null) {
                return;
            }
            if (ready) {
                left = now;
                homing = HOMING;
            }
            build.release();
            build = null;
            motion = null;
            ready = false;
            stages = List.of();
        }

        @Override
        public void run() {
            close();
        }
    }

    private static Bridge parked(float z) {
        AircraftAssembly.Arm[] arms = new AircraftAssembly.Arm[2];
        for (int side = 0; side < 2; side++) {
            float out = side == 0 ? 1 : -1;
            arms[side] = new AircraftAssembly.Arm(new Vector3f(out * 11.4F, 8, z), new Vector3f(out * 9.6F, 6.3F, z),
                    new Vector3f(out * 0.3F, 0.95F, 0).normalize(), Work.MOVE);
        }
        return new Bridge(z, z, arms, new Vector3f(6.5F, RAILS - HOOK, z));
    }

    /** Down for as long as something is built; up once the arms are nearly home. */
    private static void lift(Hall hall) {
        hall.raisedBefore = hall.raised;
        if (hall.build != null) {
            hall.raised = Math.max(0, hall.raised - 1F / LIFT);
        } else if (hall.homing < HOMING / 2) {
            hall.raised = Math.min(1, hall.raised + 1F / LIFT);
        }
        float moved = Math.abs(VehiclePlantMotion.swing(hall.raised) - VehiclePlantMotion.swing(hall.raisedBefore));
        for (int side = 0; side < 2; side++) {
            Vector3f hinge = new Vector3f(side == 0 ? HINGE_X : -HINGE_X, HINGE_Y, 0);
            hall.sounds.motor("crane", 2 + side, hinge, moved * 10, 0.9F);
            if (hall.raised != hall.raisedBefore && (hall.raised == 0 || hall.raised == 1)) {
                hall.sounds.play("load", hall.floor.add(new Vec3(hinge)), 0.6F, 0.8F);
            }
        }
    }

    private static Vec3 floor(VehiclePlantTile plant) {
        return Vec3.atBottomCenterOf(plant.getBlockPos()).add(0, VehiclePlant.BED, 0);
    }

    private static Quaternionf yaw(VehiclePlantTile plant) {
        return new Quaternionf().rotateY((float) Math.toRadians(-plant.facing().toYRot()));
    }

    public static void tick(VehiclePlantTile plant) {
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        if (!eye.closerThan(Vec3.atCenterOf(plant.getBlockPos()), VehiclePlantRenderer.VIEW)) {
            if (plant.release != null) {
                plant.release.run();
                plant.release = null;
            }
            return;
        }
        Hall hall = plant.release instanceof Hall open ? open : new Hall(plant);
        plant.release = hall;
        hall.homing = Math.max(0, hall.homing - 1);
        for (int b = 0; b < 2; b++) {
            System.arraycopy(hall.wheel[b], 0, hall.wheelBefore[b], 0, 2);
        }
        open(plant, hall);
        lift(hall);
        if (hall.build == null) {
            return;
        }
        if (!hall.begun && plant.module.didProcess) {
            hall.begun = true;
            if (plant.module.progress * plant.module.getRecipe().duration < 20) {
                VehiclePlantSounds.start(plant);
            }
        }
        if (!hall.ready) {
            if (!hall.build.ready(Util.backgroundExecutor())) {
                return;
            }
            hall.motion = new HallMotion(hall.build, plant.module.getRecipe().duration, AircraftStages.rounds(hall.build), 2 * LINK - 0.05F);
            hall.ready = true;
            hall.stages = AircraftStages.of(hall.build);
            if (hall.homing == 0) {
                hall.left = PARKED;
                hall.homing = HOMING;
            }
        }
        float progress = plant.progress(1);
        hall.last = progress;
        Bridge[] before = hall.now;
        hall.now = hall.motion.bridges(progress);
        work(plant, hall, before, hall.motion.bridges(Math.min(1, progress + (float) SWAP / plant.module.getRecipe().duration)));
    }

    private static void open(VehiclePlantTile plant, Hall hall) {
        ResourceLocation vehicle = plant.module.progress > 0 ? VehicleRecipes.vehicle(plant.module.getRecipe()) : null;
        // shortcut: as in VehiclePlantRenderer, opened again where a model reload keeps it from getting ready
        boolean stuck = !hall.ready && Util.getMillis() - hall.opened > VehiclePlantRenderer.PATIENCE;
        if (hall.build != null && (stuck || !hall.vehicle.equals(vehicle))) {
            if (hall.ready && vehicle == null && hall.last > 0.9F) {
                VehiclePlantSounds.done(plant);
            }
            hall.close();
        }
        Vec3 origin = vehicle == null || hall.build != null ? null : plant.origin(vehicle);
        if (origin != null) {
            hall.build = AircraftAssembly.open(vehicle, (ClientLevel) plant.getLevel(), origin, plant.facing().toYRot(),
                    Math.round(plant.module.getRecipe().duration * PACE), SHOP, floor(plant).subtract(origin).toVector3f());
            hall.vehicle = vehicle;
            hall.origin = origin;
            hall.opened = Util.getMillis();
            hall.begun = false;
        }
    }

    /** Tool wheels, sparks, primer and what is heard. */
    private static void work(VehiclePlantTile plant, Hall hall, Bridge[] before, Bridge[] ahead) {
        ClientLevel level = (ClientLevel) plant.getLevel();
        Quaternionf yaw = yaw(plant);
        Vec3 floor = floor(plant);
        boolean running = plant.module.didProcess;
        for (int b = 0; b < 2; b++) {
            Bridge now = hall.now[b], was = before[b];
            for (int side = 0; side < 2; side++) {
                int lane = 2 * b + side;
                AircraftAssembly.Arm arm = now.arms()[side];
                Work work = running ? arm.work() : Work.MOVE, then = was.arms()[side].work();
                float tool = switch (ahead[b].arms()[side].work()) {
                    case MOVE -> hall.wheel[b][side];
                    case WELD -> 0;
                    case CARRY -> -VehiclePlantRenderer.THIRD;
                    case SPRAY -> -2 * VehiclePlantRenderer.THIRD;
                };
                float turn = VehiclePlantRenderer.THIRD / SWAP, step = Mth.clamp(tool - hall.wheel[b][side], -turn, turn);
                hall.wheel[b][side] += step;
                Vector3f contact = new Vector3f(arm.at()).rotate(yaw), normal = new Vector3f(arm.normal()).rotate(yaw);
                Vec3 at = floor.add(new Vec3(contact));
                if (work == Work.WELD) {
                    WorkshopFx.weld(level, at, new Vec3(normal));
                } else if (work == Work.SPRAY) {
                    level.addParticle(VehiclePlantRenderer.PRIMER, at.x, at.y, at.z, -normal.x * 0.1, -normal.y * 0.1, -normal.z * 0.1);
                }
                hall.sounds.motor("servo", lane, new Vector3f(arm.shoulder()).rotate(yaw), running ? arm.at().distance(was.arms()[side].at()) : 0, 0.42F);
                hall.sounds.loop("weld", lane, contact, work == Work.WELD ? 0.5F : 0, 0.94F + 0.04F * lane);
                hall.sounds.loop("spray", lane, contact, work == Work.SPRAY ? 0.4F : 0, 0.95F + 0.04F * lane);
                if (!running) {
                    continue;
                }
                if (step != 0 && Math.abs(tool - hall.wheel[b][side]) < 1.0E-3F) {
                    hall.sounds.play("tool", at, 0.55F, 1.1F);
                }
                if (arm.work() != then) {
                    if (then == Work.CARRY) {
                        hall.sounds.play("panel", at, 0.4F, 1);
                        hall.sounds.play("release", at, 0.45F, 1);
                    }
                    switch (arm.work()) {
                        case CARRY -> hall.sounds.play("grip", at, 0.6F, 1);
                        case WELD -> hall.sounds.play("strike", at, 0.65F, 1);
                        case SPRAY -> hall.sounds.play("valve", at, 0.7F, 1);
                        case MOVE -> {
                        }
                    }
                }
            }
            Vector3f hook = new Vector3f(now.hook()).rotate(yaw);
            float down = was.hook().y - now.hook().y, along = (float) Math.hypot(now.z() - was.z(), now.hook().x - was.hook().x);
            hall.sounds.motor("crane", b, new Vector3f(hook.x, RAILS, hook.z), running ? along : 0, 0.8F);
            hall.sounds.motor("hoist", b, new Vector3f(hook.x, RAILS, hook.z), running ? Math.abs(down) : 0, 0.6F);
            // lowered a load, now at rest: it is where it goes
            if (running && hall.sinking[b] > 0.5F && Math.abs(down) < 0.01F) {
                hall.sounds.play("load", floor.add(new Vec3(hook)), 0.65F, 1);
                hall.sinking[b] = 0;
            }
            hall.sinking[b] = down > 0 ? hall.sinking[b] + down : down < 0 ? 0 : hall.sinking[b];
        }
        hall.sounds.loop("hall", 0, new Vector3f(0, 1, 0), running ? 0.35F : 0, 1);
    }

    @Override
    public void render(VehiclePlantTile plant, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        // The core's own cell is in the floor: light of the air over it.
        light = LevelRenderer.getLightColor(plant.getLevel(), plant.getBlockPos().above());
        Hall hall = plant.release instanceof Hall open ? open : null;
        boolean building = hall != null && hall.ready;
        float progress = plant.progress(partial);
        if (building) {
            Vec3 at = hall.origin.subtract(Vec3.atLowerCornerOf(plant.getBlockPos()));
            pose.pushPose();
            pose.translate(at.x, at.y, at.z);
            built(plant, partial, pose, buffers, light);
            pose.popPose();
        }
        pose.pushPose();
        pose.translate(0.5, VehiclePlant.BED, 0.5);
        pose.mulPose(yaw(plant));
        machinery.part("HallBase", new Vector3f(), new Quaternionf(), pose, buffers, light);
        machinery.part("HallGlow", new Vector3f(), new Quaternionf(), pose, buffers, LightTexture.FULL_BRIGHT);
        Bridge[] bridges = building ? hall.motion.bridges(progress) : PARKED;
        float away = hall == null || hall.homing == 0 ? 0 : VehiclePlantMotion.swing((hall.homing - partial) / HOMING);
        float up = hall == null ? 1 : VehiclePlantMotion.swing(Mth.lerp(partial, hall.raisedBefore, hall.raised));
        float stock = building ? Math.min(progress * 60, 1 - 0.75F * progress) : 0;
        for (int b = 0; b < bridges.length; b++) {
            float[] turned = new float[2];
            for (int side = 0; side < 2 && hall != null; side++) {
                turned[side] = Mth.lerp(partial, hall.wheelBefore[b][side], hall.wheel[b][side]);
            }
            bridge(away > 0 ? bridges[b].to(hall.left[b], away) : bridges[b], up, turned, stock, pose, buffers, light);
        }
        float propped = building ? hall.build.propped(hall.motion.time(progress)) : 0;
        if (propped > 0) {
            for (Vector3f jack : hall.build.jacks()) {
                Vector3f foot = new Vector3f(jack.x, 0, jack.z);
                machinery.part("Pad", foot, new Quaternionf(), pose, buffers, light);
                machinery.stretched("Post", foot, jack.y * propped, new Quaternionf(), pose, buffers, light);
            }
        }
        pose.popPose();
    }

    private void bridge(Bridge of, float up, float[] turned, float stock, PoseStack pose, MultiBufferSource buffers, int light) {
        Quaternionf straight = new Quaternionf();
        for (int side = 0; side < 2; side++) {
            float out = side == 0 ? 1 : -1;
            Quaternionf facing = new Quaternionf().rotateY(side == 0 ? 0 : Mth.PI);
            Vector3f hinge = new Vector3f(out * HINGE_X, HINGE_Y, of.z());
            machinery.part("HallTower", new Vector3f(0, 0, of.z()), facing, pose, buffers, light);
            pose.pushPose();
            pose.rotateAround(new Quaternionf().rotateZ(-out * RAISED * up), hinge.x, hinge.y, hinge.z);
            machinery.part("HallBoom", hinge, facing, pose, buffers, light);
            if (side == 0) {
                hoist(of, pose, buffers, light);
            }
            AircraftAssembly.Arm arm = of.arms()[side];
            Vector3f top = new Vector3f(arm.shoulder()).add(0, TURRET, 0);
            float drop = RAILS + CARRIAGE - top.y;
            machinery.part("Carriage", new Vector3f(top.x, RAILS, of.z()), straight, pose, buffers, light);
            machinery.stretched("Ram", top, drop / 2, straight, pose, buffers, light);
            machinery.stretched("Mast", new Vector3f(top).add(0, drop / 2, 0), drop / 2, straight, pose, buffers, light);
            arm(arm, turned[side], pose, buffers, light);
            pose.popPose();

            Vector3f cart = new Vector3f(side == 0 ? RAIL : -RAIL, 0, of.cart());
            Quaternionf inwards = new Quaternionf().rotateY(side == 0 ? Mth.HALF_PI : -Mth.HALF_PI);
            machinery.part("Cart", cart, inwards, pose, buffers, light);
            machinery.part("Bin", cart.add(0, TRAY, 0), inwards, pose, buffers, light);
            if (side == 0) {
                machinery.part("Wagon", new Vector3f(RAIL - 1.5F, 0, of.cart()), straight, pose, buffers, light);
            }
            if (stock > 0) {
                machinery.part("Stock", cart.sub(0, STOCK * (1 - stock), 0), inwards, pose, buffers, light);
            }
        }
    }

    private void hoist(Bridge of, PoseStack pose, MultiBufferSource buffers, int light) {
        Quaternionf straight = new Quaternionf();
        Vector3f magnet = new Vector3f(of.hook().x, Math.min(of.hook().y, RAILS - HOOK), of.z());
        machinery.part("Trolley", new Vector3f(magnet.x, RAILS, magnet.z), straight, pose, buffers, light);
        machinery.part("Magnet", magnet, straight, pose, buffers, light);
        machinery.stretched("Cable", new Vector3f(magnet).add(0, MAGNET, 0), RAILS + TROLLEY - magnet.y - MAGNET, straight, pose, buffers, light);
    }

    /**
     * Axis of an arm's joints, {@code out} from shoulder to wrist. Level when it reaches in over the floor; the sense never
     * changes, so the elbow stays on the inside while the wrist passes under the shoulder on its way into a bin.
     */
    static Vector3f hinge(Vector3f out, float side) {
        float in = -side * out.x, level = Mth.clamp((in - 0.1F) / 0.3F, 0, 1);
        Vector3f across = new Vector3f(0, 0, -side).fma(side * out.z, out);
        return across.lerp(new Vector3f(-out.z, 0, out.x).mul(in > 0 ? 1 : 0), level * level * (3 - 2 * level)).normalize();
    }

    /** Hangs from its shoulder, elbow up. */
    private void arm(AircraftAssembly.Arm arm, float turned, PoseStack pose, MultiBufferSource buffers, int light) {
        Vector3f shoulder = arm.shoulder(), normal = new Vector3f(arm.normal()).normalize();
        Vector3f out = new Vector3f(arm.at()).fma(VehiclePlantRenderer.TOOL, normal).sub(shoulder);
        float distance = Mth.clamp(out.length(), 0.6F, 2 * LINK - 0.01F);
        out.normalize();
        Vector3f wrist = new Vector3f(shoulder).fma(distance, out), across = hinge(out, Math.signum(shoulder.x));
        Vector3f elbow = new Vector3f(shoulder).lerp(wrist, 0.5F)
                .fma(Mth.sqrt(LINK * LINK - distance * distance / 4), new Vector3f(across).cross(out));
        machinery.part("Turret", shoulder, VehiclePlantMotion.along(new Vector3f(0, -1, 0), across), pose, buffers, light);
        machinery.part("HallUpper", shoulder, VehiclePlantMotion.along(new Vector3f(elbow).sub(shoulder), across), pose, buffers, light);
        machinery.part("HallFore", elbow, VehiclePlantMotion.along(new Vector3f(wrist).sub(elbow), across), pose, buffers, light);
        Quaternionf hub = VehiclePlantMotion.along(normal, across).rotateX(turned);
        machinery.part("Hub", wrist, hub, pose, buffers, light);
        for (String tool : VehiclePlantRenderer.TOOLS) {
            machinery.part(tool, wrist, hub, pose, buffers, light);
            hub.rotateX(VehiclePlantRenderer.THIRD);
        }
    }

    @Override
    public void built(VehiclePlantTile plant, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        if (plant.release instanceof Hall hall && hall.ready) {
            hall.build.draw(hall.motion.time(plant.progress(partial)), new Matrix4f(pose.last().pose()), light);
        }
    }

    @Override
    public List<float[]> stages(VehiclePlantTile plant) {
        return plant.release instanceof Hall hall ? hall.stages : List.of();
    }

    @Override
    public int getViewDistance() {
        return VehiclePlantRenderer.VIEW;
    }

    @Override
    public boolean shouldRenderOffScreen(VehiclePlantTile plant) {
        return true;
    }

    @Override
    public AABB getRenderBoundingBox(VehiclePlantTile plant) {
        return new AABB(plant.getBlockPos()).inflate(27);
    }
}
