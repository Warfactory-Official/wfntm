package com.wf.wfntm.plant.client;

import com.wf.combinedassault.render.gem.VehicleAssembly;
import com.wf.combinedassault.render.gem.VehicleAssembly.Work;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.plant.VehiclePlantTile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * What a plant sounds like, taken from {@link VehiclePlantMotion}: motors as loud and high as they are fast, everything else
 * on the tick it is seen. Files: tools/vehicle_plant_sounds.py.
 */
final class VehiclePlantSounds {

    /** Tool speed, blocks a tick, a motor is at its loudest at. */
    private static final float FAST = 0.3F;
    /** Ticks: a jump of the programme longer than this is a jump, not work to be heard. */
    private static final int SKIP = 10;

    private final VehiclePlantTile plant;
    private final Vec3 origin;
    private final VehiclePlantMotion motion;
    private final Map<String, Loop> loops = new HashMap<>();
    private float heard = -1;
    private int next;

    /** {@code motion}: null = its owner calls what is heard. */
    VehiclePlantSounds(VehiclePlantTile plant, Vec3 origin, @Nullable VehiclePlantMotion motion) {
        this.plant = plant;
        this.origin = origin;
        this.motion = motion;
    }

    /** Once a client tick, working or not; {@code now}: tick of the programme. */
    void tick(float now) {
        float went = now - heard;
        if (went < 0 || went > SKIP) {
            next = 0;
            while (next < motion.events.size() && motion.events.get(next).tick() < now) {
                next++;
            }
            went = 0;
        }
        heard = now;
        for (; next < motion.events.size() && motion.events.get(next).tick() <= now; next++) {
            play(motion.events.get(next));
        }
        for (int lane = 0; lane < VehicleAssembly.ARMS; lane++) {
            VehiclePlantMotion.Path path = motion.lanes[lane];
            Vector3f at = VehiclePlantMotion.at(path.at, now);
            Work work = went > 0 ? path.work(now) : Work.MOVE;
            boolean bolts = path.bolts[(int) now], tracks = path.tracks[(int) now];
            motor("servo", lane, VehiclePlantMotion.at(path.shoulder, now), path.speed(now) * went, 0.42F);
            loop("weld", lane, at, work == Work.WELD && !bolts ? 0.5F : 0, 0.94F + 0.04F * lane);
            loop("spray", lane, at, work == Work.SPRAY ? 0.4F : 0, 0.95F + 0.04F * lane);
            loop("tracks", lane, at, work == Work.CARRY && tracks ? 1 : 0, 0.95F + 0.05F * lane);
        }
        VehiclePlantMotion.Path crane = motion.lanes[VehicleAssembly.CRANE];
        Vector3f hook = VehiclePlantMotion.at(crane.at, now), step = VehiclePlantMotion.at(crane.at, now + 1).sub(hook);
        float up = Math.abs(step.y) * went, flat = Mth.sqrt(step.x * step.x + step.z * step.z) * went;
        Vector3f bridge = new Vector3f(hook.x, 6, hook.z);
        motor("crane", 0, bridge, flat, 0.9F);
        motor("hoist", 0, bridge, up, 0.6F);
        loop("magnet", 0, hook, crane.work(now) == Work.CARRY ? 0.22F : 0, 1);
        loop("hall", 0, new Vector3f(0, 1, 0), went > 0 ? 0.35F : 0, 1);
    }

    void motor(String name, int lane, Vector3f at, float speed, float loudest) {
        float s = Mth.clamp(speed / FAST, 0, 1);
        loop(name, lane, at, s < 0.02F ? 0 : loudest * Mth.sqrt(s), 0.72F + 0.5F * s + 0.03F * lane);
    }

    private void play(VehiclePlantMotion.Event event) {
        boolean crane = event.lane() == VehicleAssembly.CRANE;
        VehiclePlantMotion.Path path = motion.lanes[event.lane()];
        boolean tracks = !crane && path.tracks[(int) event.tick()];
        Vec3 at = origin.add(new Vec3(event.at()));
        switch (event.cue()) {
            case GRIPPED -> play(crane ? "tool" : "grip", at, crane ? 0.8F : 0.6F, crane ? 0.7F : 1);
            case SET -> {
                play(crane ? "load" : "panel", at, crane ? 0.65F : tracks ? 0.3F : 0.4F, 1);
                play("release", at, 0.45F, crane ? 0.8F : 1);
            }
            case CHANGE -> play("tool", at, 0.55F, 1.1F);
            case STRIKE -> play("strike", at, 0.65F, 1);
            case BOLT -> play("wrench", at, 0.5F, 1);
            case SPRAY_ON, SPRAY_OFF -> play("valve", at, 0.7F, 1);
            case STANDS -> play("stands", at, 0.7F, 0.9F);
        }
    }

    static void start(VehiclePlantTile plant) {
        play(plant, "start", center(plant), 0.7F, 1);
    }

    static void done(VehiclePlantTile plant) {
        play(plant, "done", center(plant), 0.7F, 1);
    }

    private static Vec3 center(VehiclePlantTile plant) {
        return Vec3.atCenterOf(plant.getBlockPos().above(2));
    }

    void play(String name, Vec3 at, float volume, float pitch) {
        play(plant, name, at, volume, pitch);
    }

    private static void play(VehiclePlantTile plant, String name, Vec3 at, float volume, float pitch) {
        RandomSource random = plant.getLevel().random;
        Minecraft.getInstance().getSoundManager().play(new SimpleSoundInstance(sound(name), SoundSource.BLOCKS, plant.getVolume(volume),
                pitch * (0.95F + 0.1F * random.nextFloat()), RandomSource.create(random.nextLong()), at.x, at.y, at.z));
    }

    private static SoundEvent sound(String name) {
        return SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "vehicle_plant." + name));
    }

    void loop(String name, int lane, Vector3f at, float volume, float pitch) {
        Loop loop = loops.get(name + lane);
        if (loop == null || loop.isStopped()) {
            if (volume <= 0) {
                return;
            }
            loop = new Loop(name);
            loops.put(name + lane, loop);
            loop.wants(at, volume, pitch);
            Minecraft.getInstance().getSoundManager().play(loop);
        }
        loop.wants(at, volume, pitch);
    }

    /** Glides to what it is asked for; stops itself once silent or no longer asked. */
    private final class Loop extends AbstractTickableSoundInstance {
        private float wanted;
        private float tone;
        private int asked;

        Loop(String name) {
            super(sound(name), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
            looping = true;
            delay = 0;
            volume = 0.001F;
            pitch = 0;
        }

        void wants(Vector3f at, float volume, float pitch) {
            x = origin.x + at.x;
            y = origin.y + at.y;
            z = origin.z + at.z;
            wanted = plant.getVolume(volume);
            tone = pitch;
            if (this.pitch == 0) {
                this.pitch = pitch;
            }
            asked = 0;
        }

        @Override
        public void tick() {
            if (++asked > 3 || plant.isRemoved()) {
                wanted = 0;
            }
            volume += (wanted - volume) * 0.45F;
            pitch += (tone - pitch) * 0.4F;
            if (wanted <= 0 && volume < 0.004F) {
                stop();
            }
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }
    }
}
