package com.wf.wfntm.plant.client;

import com.hbm.client.model.WavefrontObj;
import com.hbm.inventory.recipes.loader.GenericRecipe;
import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.combinedassault.render.fx.WorkshopFx;
import com.wf.combinedassault.render.gem.VehicleAssembly;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.mixin.VehicleAssemblyAccessor;
import com.wf.wfntm.plant.VehiclePlant;
import com.wf.wfntm.plant.VehiclePlantTile;
import com.wf.wfntm.plant.VehicleRecipes;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import static net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;

/**
 * CombinedAssault's {@link VehicleAssembly} worked on by four arms and a travelling crane (tools/vehicle_plant_model.py).
 * Rig coordinates: machine frame of {@link VehiclePlant}, turned and moved to the vehicle's origin.
 */
public final class VehiclePlantRenderer implements BlockEntityRenderer<VehiclePlantTile> {

    /** Lengths of tools/vehicle_plant_model.py: both links of an arm together, wrist to a tool's contact, bed to shoulder. */
    static final float REACH = 4.4F;
    static final float TOOL = 0.9F;
    private static final float SHOULDER = 1.125F;
    /** Bed to runway; trolley's underside over that; magnet's height. */
    private static final float RUNWAY = 6.25F;
    private static final float TROLLEY = 0.28F;
    private static final float MAGNET = 0.4F;
    private static final float BED = 0.25F;
    private static final float ARM_X = 4;
    /** Bins at the bed's corners; where in them a part is gripped, over the bed. */
    private static final float BIN_X = 3;
    private static final float BIN_Z = 5.45F;
    private static final float BIN_GRIP = 0.55F;
    /** Height of a bin's stock, which sinks as it is used. */
    private static final float STOCK = 9 / 16F;
    /** The overhead store: where the crane is given its load, its curtain and where the hook waits before it. */
    private static final float STORE_Z = -5.4F;
    private static final float CURTAIN_Z = -4.28F;
    private static final float CURTAIN_Y = 5.75F;
    private static final float WAIT_Z = -3.2F;
    /** Ticks each way the curtain's swing is averaged over. */
    private static final int SWISH = 4;
    private static final float HOOK = 5.4F;
    /** One third of a turn apart on the wrist; the first is out when idle. */
    private static final String[] TOOLS = {"Torch", "Grip", "Spray"};
    static final float THIRD = Mth.TWO_PI / 3;
    /** Share of its time the assembly is told it has: a third fewer, larger groups of plates, and time for the arms to move them. */
    private static final float PACE = 0.42F;
    private static final int VIEW = 128;
    private static final float JOIN = 30;
    /** {@link VehicleAssembly#STANDARD} with a walker's legs, and time to fetch wheels and doors without a rush; stages a vehicle has nothing for are left out. */
    private static final VehicleAssembly.Scheme SCHEME;

    static {
        var stages = new java.util.LinkedHashMap<VehicleAssembly.Stage, Float>();
        VehicleAssembly.STANDARD.stages().forEach((stage, share) -> {
            stages.put(stage, switch (stage) {
                case RUNNING -> 0.22F;
                case OPENING, ARMAMENT -> 0.13F;
                default -> share;
            });
            if (stage == VehicleAssembly.Stage.CHASSIS) {
                stages.put(VehicleAssembly.Stage.LEGS, 0.2F);
            }
        });
        SCHEME = new VehicleAssembly.Scheme(stages, null, false, false, null);
    }

    private static final long PATIENCE = 10_000;
    static final Vector3f UP = new Vector3f(0, 1, 0);
    private static final Vector3f[] ENGINES = {new Vector3f(0.8F, 0.9F, 1.2F), new Vector3f(1.1F, 1, 1.7F)};
    private static final DustParticleOptions PRIMER = new DustParticleOptions(new Vector3f(0.55F, 0.55F, 0.55F), 1);

    private static final RenderType TYPE = RenderType.entityCutoutNoCull(
            ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "textures/machine/vehicle_plant.png"));
    private final WavefrontObj model = WavefrontObj.load(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "models/machine/vehicle_plant.obj"));

    /** What one plant is showing; lives in its {@link VehiclePlantTile#release}. */
    private static final class Build implements Runnable {
        final ResourceLocation vehicle;
        final Vec3 origin;
        final VehicleAssembly assembly;
        final VehicleAssembly.Rig rig;
        final long opened;
        float last;
        /** Ticks since {@link #ready}; the arms glide in where the work had begun without them. */
        int shown;
        boolean late;
        boolean begun;
        boolean ready;
        /** Takes too long for a tick. */
        CompletableFuture<VehiclePlantMotion> planning;
        /** Once {@link #ready}. */
        VehiclePlantMotion motion;
        VehiclePlantSounds sounds;

        Build(ResourceLocation vehicle, Vec3 origin, VehicleAssembly assembly, VehicleAssembly.Rig rig) {
            this.vehicle = vehicle;
            this.origin = origin;
            this.assembly = assembly;
            this.rig = rig;
            this.opened = Util.getMillis();
        }

        @Override
        public void run() {
            assembly.release();
        }
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(EntityRenderersEvent.RegisterRenderers.class,
                event -> event.registerBlockEntityRenderer(VehiclePlant.TILE.get(), context -> new VehiclePlantRenderer()));
    }

    @org.jetbrains.annotations.Nullable
    private static Build build(VehiclePlantTile plant) {
        GenericRecipe recipe = plant.module.getRecipe();
        ResourceLocation vehicle = plant.module.progress > 0 ? VehicleRecipes.vehicle(recipe) : null;
        if (plant.release instanceof Build build) {
            // shortcut: opened while models reload it never gets one, so it is opened again; loops where cutting takes longer than this
            if (build.vehicle.equals(vehicle) && (build.ready || Util.getMillis() - build.opened < PATIENCE)) {
                return build;
            }
            build.run();
            plant.release = null;
        }
        Vec3 origin = vehicle == null ? null : VehiclePlant.origin(plant.getBlockPos(), plant.facing(), vehicle);
        if (origin == null) {
            return null;
        }
        VehicleAssembly.Rig rig = rig(plant, origin);
        VehicleAssembly assembly = VehicleAssembly.open(vehicle, (ClientLevel) plant.getLevel(), origin, plant.facing().toYRot(),
                Math.round(recipe.duration * PACE), rig, SCHEME);
        if (assembly == null) {
            return null;
        }
        ((GripTilt) (Object) assembly).wfntm$tilt();
        Build build = new Build(vehicle, origin, assembly, rig);
        plant.release = build;
        return build;
    }

    /** Lane bit 0 = the vehicle's right (-x), bit 1 = its rear (-z). */
    private static VehicleAssembly.Rig rig(VehiclePlantTile plant, Vec3 origin) {
        Vector3f shift = Vec3.atBottomCenterOf(plant.getBlockPos()).subtract(origin).toVector3f();
        float yaw = (float) Math.toRadians(-plant.facing().toYRot());
        Function<Vector3f, Vector3f> turn = v -> v.rotateY(yaw);
        Vector3f[] pickups = new Vector3f[VehicleAssembly.LANES], rests = new Vector3f[VehicleAssembly.LANES];
        Vector3f[] shoulders = new Vector3f[VehicleAssembly.ARMS], travel = new Vector3f[VehicleAssembly.ARMS];
        for (int lane = 0; lane < VehicleAssembly.ARMS; lane++) {
            float x = lane % 2 == 0 ? 1 : -1, z = lane < 2 ? 1 : -1;
            pickups[lane] = turn.apply(new Vector3f(x * BIN_X, BED + BIN_GRIP, z * BIN_Z)).add(shift);
            rests[lane] = turn.apply(new Vector3f(x * 3.2F, 2.4F, z * 2.5F)).add(shift);
            shoulders[lane] = turn.apply(new Vector3f(x * ARM_X, BED + SHOULDER, z * 0.7F)).add(shift);
            travel[lane] = turn.apply(new Vector3f(0, 0, z * 2.9F));
        }
        pickups[VehicleAssembly.CRANE] = turn.apply(new Vector3f(0, HOOK, STORE_Z)).add(shift);
        rests[VehicleAssembly.CRANE] = turn.apply(new Vector3f(0, HOOK, WAIT_Z)).add(shift);
        return new VehicleAssembly.Rig(pickups, rests, shoulders, travel, REACH, TOOL, ENGINES);
    }

    /** Opens the next build, sparks, primer and sounds. */
    public static void tick(VehiclePlantTile plant) {
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Build before = plant.release instanceof Build old ? old : null;
        if (plant.module.progress == 0 && before != null && before.ready && before.last > 0.9F) {
            VehiclePlantSounds.done(plant);
        }
        Build build = eye.closerThan(Vec3.atCenterOf(plant.getBlockPos()), VIEW) ? build(plant) : null;
        if (build == null) {
            return;
        }
        if (!build.begun && plant.module.didProcess) {
            build.begun = true;
            if (plant.module.progress * plant.module.getRecipe().duration < 20) {
                VehiclePlantSounds.start(plant);
            }
        }
        if (build.planning == null && build.assembly.ready(Util.backgroundExecutor())) {
            int ticks = plant.module.getRecipe().duration;
            build.planning = CompletableFuture.supplyAsync(() -> new VehiclePlantMotion(build.assembly, build.rig, SCHEME, ticks), Util.backgroundExecutor());
        }
        if (!build.ready && build.planning != null && build.planning.isDone()) {
            build.motion = build.planning.join();
            build.sounds = new VehiclePlantSounds(plant, build.origin, build.motion);
            build.ready = true;
            build.late = plant.progress(1) * build.motion.ticks > 20;
        }
        if (!build.ready) {
            return;
        }
        float progress = plant.progress(1), now = progress * build.motion.ticks;
        build.last = progress;
        build.shown++;
        build.sounds.tick(now);
        if (!plant.module.didProcess) {
            return;
        }
        ClientLevel level = (ClientLevel) plant.getLevel();
        for (int lane = 0; lane < VehicleAssembly.ARMS; lane++) {
            VehiclePlantMotion.Path path = build.motion.lanes[lane];
            VehicleAssembly.Work work = path.work(now);
            Vector3f normal = VehiclePlantMotion.at(path.normal, now);
            Vec3 at = build.origin.add(new Vec3(VehiclePlantMotion.at(path.at, now)));
            if (work == VehicleAssembly.Work.WELD && !path.bolts[(int) now]) {
                WorkshopFx.weld(level, at, new Vec3(normal));
            } else if (work == VehicleAssembly.Work.SPRAY) {
                level.addParticle(PRIMER, at.x, at.y, at.z, -normal.x * 0.1, -normal.y * 0.1, -normal.z * 0.1);
            }
        }
    }

    @Override
    public void render(VehiclePlantTile plant, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        // The core's own cell is in the bed: light of the air over it.
        light = LevelRenderer.getLightColor(plant.getLevel(), plant.getBlockPos().above());
        Build build = plant.release instanceof Build open ? open : null;
        Vec3 origin = build == null ? Vec3.atBottomCenterOf(plant.getBlockPos()) : build.origin;
        VehicleAssembly.Rig rig = build == null ? rig(plant, origin) : build.rig;
        Vec3 from = origin.subtract(Vec3.atLowerCornerOf(plant.getBlockPos()));
        pose.pushPose();
        pose.translate(from.x, from.y, from.z);
        Vector3f core = Vec3.atBottomCenterOf(plant.getBlockPos()).subtract(origin).toVector3f().add(0, BED, 0);
        Quaternionf yaw = new Quaternionf().rotateY((float) Math.toRadians(-plant.facing().toYRot()));
        part("Frame", core, yaw, pose, buffers, light);
        part("Store", core, yaw, pose, buffers, light);
        bins(core, yaw, build != null && build.ready ? plant.progress(partial) : 0, pose, buffers, light);
        if (build != null && build.ready) {
            float progress = plant.progress(partial);
            built(plant, partial, pose, buffers, light);
            float now = progress * build.motion.ticks;
            float joined = build.late ? VehiclePlantMotion.swing(Math.min(1, (build.shown + partial) / JOIN)) : 1;
            for (int lane = 0; lane < VehicleAssembly.ARMS; lane++) {
                VehiclePlantMotion.Path path = build.motion.lanes[lane];
                Vector3f rest = rig.rests()[lane];
                arm(rig.shoulder(lane, rest).lerp(VehiclePlantMotion.at(path.shoulder, now), joined),
                        new Vector3f(rest).lerp(VehiclePlantMotion.at(path.at, now), joined),
                        new Vector3f(UP).lerp(VehiclePlantMotion.at(path.normal, now), joined),
                        new Vector3f(0, 0, 1).rotate(yaw).lerp(VehiclePlantMotion.at(path.side, now), joined), VehiclePlantMotion.at(path.turned, now), pose, buffers, light);
            }
            crane(core, yaw, new Vector3f(rig.rests()[VehicleAssembly.CRANE])
                    .lerp(VehiclePlantMotion.at(build.motion.lanes[VehicleAssembly.CRANE].at, now), joined), pose, buffers, light);
            float open = 0;
            for (int k = -SWISH; k <= SWISH; k++) {
                open += open(core, yaw, VehiclePlantMotion.at(build.motion.lanes[VehicleAssembly.CRANE].at, now + k)) / (2 * SWISH + 1);
            }
            curtain(core, yaw, open * joined, pose, buffers, light);
            float propped = build.assembly.propped(progress);
            if (propped > 0) {
                for (Vector3f stand : build.assembly.stands()) {
                    Vector3f foot = new Vector3f(stand.x, 0, stand.z);
                    part("Pad", foot, yaw, pose, buffers, light);
                    stretched("Post", foot, stand.y * propped, yaw, pose, buffers, light);
                }
            }
        } else {
            for (int lane = 0; lane < VehicleAssembly.ARMS; lane++) {
                Vector3f rest = rig.rests()[lane];
                arm(rig.shoulder(lane, rest), rest, UP, new Vector3f(0, 0, 1).rotate(yaw), 0, pose, buffers, light);
            }
            crane(core, yaw, rig.rests()[VehicleAssembly.CRANE], pose, buffers, light);
            curtain(core, yaw, 0, pose, buffers, light);
        }
        pose.popPose();
    }

    /** The vehicle as far as it is built, {@code pose} at its origin. */
    void built(VehiclePlantTile plant, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        if (!(plant.release instanceof Build build && build.ready)) {
            return;
        }
        float progress = plant.progress(partial);
        build.assembly.draw(progress, new Matrix4f(pose.last().pose()), light);
        Matrix4f at = new Matrix4f();
        if (build.assembly.engine(progress, at)) {
            pose.pushPose();
            pose.mulPose(at);
            model.renderPart(build.assembly.tracked() ? "EngineBig" : "EngineSmall", pose.last(), buffers.getBuffer(TYPE), light, NO_OVERLAY);
            pose.popPose();
        }
    }

    /** From when to when each of its stages takes, shares of the build; empty while there is none. */
    static Map<VehicleAssembly.Stage, float[]> stages(VehiclePlantTile plant) {
        return plant.release instanceof Build build && build.ready
                ? ((VehicleAssemblyAccessor) (Object) build.assembly).wfntm$windows() : Map.of();
    }

    /** How far the build is raised onto its soles, for what has legs. */
    static float lift(VehiclePlantTile plant, Vec3 hull) {
        return plant.release instanceof Build build && build.ready
                ? ((VehicleAssemblyAccessor) (Object) build.assembly).wfntm$frame().transformPosition(hull.toVector3f()).y - (float) hull.y : 0;
    }

    /** Two links, elbow up, the wrist's tool at {@code turned} 0 touching {@code at} along {@code normal}. */
    private void arm(Vector3f shoulder, Vector3f at, Vector3f normal, Vector3f side, float turned, PoseStack pose, MultiBufferSource buffers,
                     int light) {
        normal = new Vector3f(normal).normalize();
        Vector3f wrist = new Vector3f(at).fma(TOOL, normal);
        Vector3f out = new Vector3f(wrist).sub(shoulder);
        float distance = Math.min(out.length(), REACH - 0.01F);
        out.normalize();
        wrist.set(shoulder).fma(distance, out);
        Vector3f across = new Vector3f(out).cross(UP);
        if (across.lengthSquared() < 1.0E-4F) {
            across.set(1, 0, 0);
        }
        across.normalize();
        Vector3f elbow = VehiclePlantClearance.elbow(shoulder, wrist);

        part("Pedestal", new Vector3f(shoulder.x, shoulder.y - SHOULDER, shoulder.z), new Quaternionf(), pose, buffers, light);
        part("Turret", shoulder, VehiclePlantMotion.along(UP, across), pose, buffers, light);
        part("Lower", shoulder, VehiclePlantMotion.along(new Vector3f(elbow).sub(shoulder), across), pose, buffers, light);
        part("Upper", elbow, VehiclePlantMotion.along(new Vector3f(wrist).sub(elbow), across), pose, buffers, light);
        Quaternionf hub = VehiclePlantMotion.along(normal, side).rotateX(turned);
        part("Hub", wrist, hub, pose, buffers, light);
        for (String tool : TOOLS) {
            part(tool, wrist, hub, pose, buffers, light);
            hub.rotateX(THIRD);
        }
    }

    /** What is in them comes up as a build begins and is used up over it. */
    private void bins(Vector3f core, Quaternionf yaw, float progress, PoseStack pose, MultiBufferSource buffers, int light) {
        float stock = Math.min(progress * 60, 1 - 0.75F * progress);
        for (int lane = 0; lane < VehicleAssembly.ARMS; lane++) {
            Vector3f at = new Vector3f(lane % 2 == 0 ? BIN_X : -BIN_X, 0, lane < 2 ? BIN_Z : -BIN_Z).rotate(yaw).add(core);
            Quaternionf turn = new Quaternionf(yaw).rotateY(lane < 2 ? 0 : Mth.PI);
            part("Bin", at, turn, pose, buffers, light);
            if (stock > 0) {
                part("Stock", at.sub(0, STOCK * (1 - stock), 0), turn, pose, buffers, light);
            }
        }
    }

    /** How far the curtain is out of the way of what {@code hook} takes through it. */
    private static float open(Vector3f core, Quaternionf yaw, Vector3f hook) {
        float z = new Vector3f(hook).sub(core).rotate(new Quaternionf(yaw).conjugate()).z;
        return VehiclePlantMotion.swing(Mth.clamp(Math.min((z - STORE_Z) / 0.5F, (WAIT_Z - z) / 0.8F), 0, 1));
    }

    private void curtain(Vector3f core, Quaternionf yaw, float open, PoseStack pose, MultiBufferSource buffers, int light) {
        for (int i = 0; i < 11; i++) {
            float x = (i - 5) * 7.7F / 16;
            Quaternionf swung = new Quaternionf(yaw).rotateX(-open * (1.1F + 0.05F * Math.abs(i - 5)));
            part("Strip", new Vector3f(x, CURTAIN_Y, CURTAIN_Z).rotate(yaw).add(core), swung, pose, buffers, light);
        }
    }

    /** Bridge over the bed, trolley on it, magnet on its cables at {@code hook}. */
    private void crane(Vector3f core, Quaternionf yaw, Vector3f hook, PoseStack pose, MultiBufferSource buffers, int light) {
        Vector3f off = new Vector3f(hook).sub(core).rotate(new Quaternionf(yaw).conjugate());
        part("Bridge", new Vector3f(0, RUNWAY, off.z).rotate(yaw).add(core), yaw, pose, buffers, light);
        part("Trolley", new Vector3f(off.x, RUNWAY, off.z).rotate(yaw).add(core), yaw, pose, buffers, light);
        part("Magnet", hook, yaw, pose, buffers, light);
        stretched("Cable", new Vector3f(hook).add(0, MAGNET, 0), RUNWAY + TROLLEY - off.y - MAGNET, yaw, pose, buffers, light);
    }

    private void part(String name, Vector3f at, Quaternionf turn, PoseStack pose, MultiBufferSource buffers, int light) {
        stretched(name, at, 1, turn, pose, buffers, light);
    }

    /** {@code height}: of its own, along its y. */
    private void stretched(String name, Vector3f at, float height, Quaternionf turn, PoseStack pose, MultiBufferSource buffers, int light) {
        if (height <= 0) {
            return;
        }
        pose.pushPose();
        pose.translate(at.x, at.y, at.z);
        pose.mulPose(turn);
        pose.scale(1, height, 1);
        model.renderPart(name, pose.last(), buffers.getBuffer(TYPE), light, NO_OVERLAY);
        pose.popPose();
    }

    @Override
    public int getViewDistance() {
        return VIEW;
    }

    @Override
    public boolean shouldRenderOffScreen(VehiclePlantTile plant) {
        return true;
    }

    @Override
    public AABB getRenderBoundingBox(VehiclePlantTile plant) {
        return new AABB(plant.getBlockPos()).inflate(9);
    }
}
