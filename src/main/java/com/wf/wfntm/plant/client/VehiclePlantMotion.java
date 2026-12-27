package com.wf.wfntm.plant.client;

import com.wf.combinedassault.render.gem.VehicleAssembly;
import com.wf.combinedassault.render.gem.VehicleAssembly.Work;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * One build's whole programme for the arms and the crane, worked out once. {@link VehicleAssembly#jobs} says what each lane
 * holds and where it welds, but its tools cross the hull within a tick or two and turn on the spot. So only loads and spray
 * gun keep its paths; between them the arm is sent the way a body shop's is: off the work, over to the next spot at a speed it
 * could reach, changing heads on the way, on to it, and still while it welds. As many of the spots as there is time for.
 * One key a tick at the recipe's own speed.
 */
final class VehiclePlantMotion {

    /** Heads on a wrist. */
    static final int TORCH = 0;
    static final int GRIP = 1;
    static final int SPRAY = 2;

    /** Ticks each way a path is averaged over: tool, base. */
    private static final int GLIDE = 4;
    private static final int GLIDE_BASE = 14;
    /** Ticks a base takes out of its parking place at the start and back at the end, and a head to turn back. */
    private static final float PARK = 40;
    /** Ticks a move takes: a block, a radian, a change of heads, at least. The tool's top speed is 1.9 / {@link #A_BLOCK}. */
    private static final float A_BLOCK = 4.6F;
    private static final float A_RADIAN = 9;
    private static final int CHANGE = 14;
    private static final int LEAST = 6;
    /** How far off the work it moves, and changes heads. */
    private static final float BACK_OFF = 0.45F;
    /** How far over a bin's rim a tool comes and goes. */
    private static final float OVER_RIM = 0.9F;
    /** Ticks on a spot: least, most. */
    private static final int SPOT = 12;
    private static final int SPOT_LONG = 30;
    /** Spots nearer than this to each other are one. */
    private static final float APART = 0.3F;
    /** Bases stand this far short of their tool along the rail: an arm never has to fold straight over itself. */
    private static final float ASIDE = 1;
    /** Least distance over the bed from base to wrist. */
    private static final float ELBOW_ROOM = 0.8F;
    /** Ways round the vehicle tried for a move: how far off the straight one. */
    private static final float[] DETOURS = {0, 0.4F, 0.8F, 1.2F, 1.7F, 2.3F, 3};
    /** Tilts tried for a tool on a spot. */
    private static final float[] TILTS = {0.4F, 0.8F, 1.2F};
    /** This deep in anything a spot is left out. */
    private static final float TOO_DEEP = 0.1F;
    /** Ticks between two bolts. */
    private static final int BOLT = 22;

    /** {@link #GRIPPED}: a load leaves its rack; {@link #SET}: it is on the vehicle. */
    enum Cue {
        GRIPPED, SET, CHANGE, STRIKE, BOLT, SPRAY_ON, SPRAY_OFF, STANDS
    }

    record Event(float tick, int lane, Cue cue, Vector3f at) {
    }

    /** One lane, by tick. */
    static final class Path {
        final Vector3f[] at, normal;
        /** Hub's +x, square to {@link #normal}. */
        final Vector3f[] side;
        final Vector3f[] shoulder;
        final Work[] work;
        /** Head in use, and the hub's turn for it. */
        final int[] head;
        final float[] turned;
        /** Bolts on what it holds in place instead of welding it. */
        final boolean[] bolts;
        final boolean[] tracks;

        private Path(int keys) {
            at = new Vector3f[keys];
            normal = new Vector3f[keys];
            side = new Vector3f[keys];
            shoulder = new Vector3f[keys];
            work = new Work[keys];
            head = new int[keys];
            turned = new float[keys];
            bolts = new boolean[keys];
            tracks = new boolean[keys];
        }

        /** Blocks a tick the arm moves by at {@code tick}: tool, base and head together. */
        float speed(float tick) {
            int i = Mth.clamp((int) tick, 0, at.length - 2);
            float speed = at[i].distance(at[i + 1]);
            return shoulder[i] == null ? speed
                    : speed + shoulder[i].distance(shoulder[i + 1]) + 0.25F * Math.abs(turned[i + 1] - turned[i])
                    + 0.4F * normal[i].distance(normal[i + 1]);
        }

        Work work(float tick) {
            return work[Mth.clamp((int) tick, 0, work.length - 1)];
        }
    }

    final Path[] lanes = new Path[VehicleAssembly.LANES];
    /** By time. */
    final List<Event> events = new ArrayList<>();
    final int ticks;
    private final VehiclePlantClearance clearance;
    private final VehicleAssembly.Rig rig;

    VehiclePlantMotion(VehicleAssembly assembly, VehicleAssembly.Rig rig, VehicleAssembly.Scheme scheme, int ticks) {
        this.ticks = ticks;
        this.rig = rig;
        clearance = new VehiclePlantClearance(assembly);
        for (int lane = 0; lane < lanes.length; lane++) {
            lanes[lane] = new Path(ticks + 1);
        }
        List<VehicleAssembly.Job> jobs = new ArrayList<>();
        for (int i = 0; i <= ticks; i++) {
            assembly.jobs((float) i / ticks, jobs);
            for (VehicleAssembly.Job job : jobs) {
                Path path = lanes[job.lane()];
                path.at[i] = new Vector3f(job.at());
                path.normal[i] = new Vector3f(job.normal());
                path.work[i] = job.work();
            }
        }
        stages(assembly, scheme);
        for (int lane = 0; lane < lanes.length; lane++) {
            Path path = lanes[lane];
            if (lane < VehicleAssembly.ARMS) {
                reach(path);
                route(path, lane, new Pose(rig.rests()[lane], VehiclePlantRenderer.UP, TORCH));
            }
            glide(path, lane);
            if (lane < VehicleAssembly.ARMS) {
                sides(path, new Vector3f(rig.travel()[lane]).normalize(lane < 2 ? 1 : -1)); // along the bed, as the renderer rests it
                base(path, rig, lane);
            }
            events(path, lane);
        }
        events.sort(Comparator.comparingDouble(Event::tick));
    }

    /** What is bolted on, not welded, and when tracks are laid: the assembly tells neither, but its props go once both are done. */
    private void stages(VehicleAssembly assembly, VehicleAssembly.Scheme scheme) {
        int down = 0;
        while (down < ticks && assembly.propped((float) down / ticks) >= 1) {
            down++;
        }
        if (down >= ticks) {
            return;
        }
        float frame = scheme.stages().get(VehicleAssembly.Stage.CHASSIS), wheels = scheme.stages().get(VehicleAssembly.Stage.RUNNING);
        float laid = assembly.tracked() ? scheme.stages().get(VehicleAssembly.Stage.TRACKS) : 0, all = frame + wheels + laid;
        int from = Math.round(down * frame / all), to = Math.round(down * (frame + wheels) / all);
        for (int lane = 0; lane < VehicleAssembly.ARMS; lane++) {
            for (int i = from; i < down; i++) {
                (i < to ? lanes[lane].bolts : lanes[lane].tracks)[i] = true;
            }
        }
        // Out from under it a little after its weight is on its own wheels.
        events.add(new Event(down, VehicleAssembly.CRANE, Cue.STANDS, assembly.stands().stream()
                .reduce(new Vector3f(), Vector3f::add).div(Math.max(1, assembly.stands().size()))));
    }

    private static int head(Work work) {
        return work == Work.CARRY ? GRIP : work == Work.SPRAY ? SPRAY : TORCH;
    }

    private record Pose(Vector3f at, Vector3f normal, int head) {

        /** Ticks to go from here to {@code to}, {@code detour} off the straight way. */
        int to(Pose to, Vector3f detour) {
            float straight = at.distance(to.at), off = 3 * detour.length();
            return Math.round(Math.max(Math.max(LEAST, head == to.head ? 0 : CHANGE),
                    Math.max((float) Math.sqrt(straight * straight + off * off) * A_BLOCK, normal.angle(to.normal) * A_RADIAN)));
        }
    }

    /** A move as {@link #leg} makes it, {@code s} of the way and {@code up} 0..1..0 off it. */
    private static Vector3f along(Pose a, Pose b, Vector3f detour, float t, Vector3f normal) {
        float off = Math.min(BACK_OFF, a.at.distance(b.at) * 0.3F + (a.head == b.head ? 0 : BACK_OFF)), up = Mth.sin(t * Mth.PI);
        // Down into a bin at the end, not through its side.
        float rim = b.head == GRIP && b.normal.y > 0.99F ? OVER_RIM : 0;
        return new Vector3f(a.at).lerp(b.at, swing(t)).fma(off * up * up, normal).fma(up * up, detour)
                .add(0, rim * Mth.square(Mth.sin((float) Math.pow(t, 1.8) * Mth.PI)), 0);
    }

    private static Vector3f turning(Pose a, Pose b, float t) {
        return new Quaternionf().slerp(new Quaternionf().rotationTo(a.normal, b.normal), swing(t)).transform(new Vector3f(a.normal));
    }

    /** About where {@link #base} will stand for it. */
    private Vector3f stand(int lane, Vector3f wrist) {
        Vector3f start = rig.shoulders()[lane], along = rig.travel()[lane];
        float length = along.length();
        return new Vector3f(start).fma(Mth.clamp((new Vector3f(wrist).sub(start).dot(along) / length - ASIDE) / length, 0, 1), along);
    }

    private float[] depth(int lane, int tick, Vector3f at, Vector3f normal, int head, float turned) {
        Vector3f side = VehiclePlantClearance.level(normal);
        side = side.lengthSquared() < 1.0E-3F ? new Vector3f(0, 0, 1) : side.normalize();
        return clearance.depth((float) tick / ticks, stand(lane, new Vector3f(at).fma(rig.tool(), normal)), at, normal, side, head, turned);
    }

    /** Shortest way off the straight one that keeps the arm out of the vehicle; the least bad where none does. */
    private Vector3f detour(int lane, int tick, Pose a, Pose b) {
        Vector3f out = new Vector3f(rig.shoulders()[lane]).mul(1, 0, 1).sub(new Vector3f(rig.shoulders()[lane ^ 1]).mul(1, 0, 1)).normalize(), best = new Vector3f();
        float turn = turn(b.head) - turn(a.head), least = Float.MAX_VALUE;
        turn = (float) Math.IEEEremainder(turn, Mth.TWO_PI);
        for (float far : DETOURS) {
            for (int way = 0; way < (far == 0 ? 1 : 3); way++) {
                Vector3f off = way == 0 ? new Vector3f(0, far, 0) : way == 1 ? new Vector3f(out).mul(far) : new Vector3f(out).add(0, 1, 0).normalize(far);
                float cost = 0.15F * far;
                for (int i = 1; i < 12; i++) {
                    float t = i / 12F;
                    Vector3f normal = turning(a, b, t), at = along(a, b, off, t, normal);
                    cost += depth(lane, tick, at, normal, b.head, turn * (swing(t) - 1))[1];
                    float over = new Vector3f(at).fma(rig.tool(), normal).distance(stand(lane, new Vector3f(at).fma(rig.tool(), normal))) - rig.reach();
                    cost += 2 * Math.max(0, over);
                }
                if (cost < least) {
                    least = cost;
                    best = off;
                }
            }
        }
        return best;
    }

    /** The way to hold a torch on {@code at} that keeps the arm out of the vehicle, nearest to {@code normal}; null = none does. */
    private Pose clear(int lane, int tick, Vector3f at, Vector3f normal, boolean must) {
        Vector3f best = null, a = new Vector3f(normal.y, normal.z, normal.x).cross(normal).normalize(), b = new Vector3f(a).cross(normal);
        float least = Float.MAX_VALUE, deep = 0;
        for (int i = 0; i <= TILTS.length * 10; i++) {
            float tilt = i == 0 ? 0 : TILTS[(i - 1) / 10], round = i % 10 * Mth.TWO_PI / 10;
            Vector3f to = new Vector3f(normal).mul(Mth.cos(tilt)).fma(Mth.sin(tilt) * Mth.cos(round), a).fma(Mth.sin(tilt) * Mth.sin(round), b).normalize();
            Vector3f wrist = new Vector3f(at).fma(rig.tool(), to);
            if (to.y < -0.3F || i > 0 && wrist.distance(stand(lane, wrist)) > rig.reach() - 0.1F) {
                continue;
            }
            float[] in = depth(lane, tick, at, to, TORCH, 0);
            float cost = in[1] + 0.12F * tilt;
            if (cost < least) {
                least = cost;
                best = to;
                deep = in[0];
            }
        }
        return best == null || deep > TOO_DEEP && !must ? null : new Pose(at, best == null ? normal : best, TORCH);
    }

    private static Pose pose(Path path, int i) {
        return new Pose(new Vector3f(path.at[i]), new Vector3f(path.normal[i]), head(path.work[i]));
    }

    private static boolean kept(Work work) {
        return work == Work.CARRY || work == Work.SPRAY;
    }

    /** Parts are taken out of their bin from above. */
    private void reach(Path path) {
        for (int i = 0; i <= ticks; i++) {
            if (path.work[i] != Work.CARRY || path.tracks[i]) {
                continue;
            }
            int from = i;
            while (i <= ticks && path.work[i] == Work.CARRY) {
                i++;
            }
            for (int k = from; k < i; k++) {
                path.normal[k] = GripTilt.facing(path.normal[k], (float) (k - from) / (i - from));
            }
        }
    }

    /** Fills in what is between two loads. */
    private void route(Path path, int lane, Pose rest) {
        for (int i = 0; i <= ticks; i++) {
            if (kept(path.work[i])) {
                path.head[i] = head(path.work[i]);
                path.turned[i] = i == 0 ? turn(path.head[i]) : path.turned[i - 1] + shortest(path.turned[i - 1], path.head[i]);
                continue;
            }
            int from = i;
            while (i <= ticks && !kept(path.work[i])) {
                i++;
            }
            between(path, lane, from, i, from == 0 ? rest : pose(path, from - 1), i > ticks ? rest : pose(path, i), rest);
            i--;
        }
    }

    private void between(Path path, int lane, int from, int end, Pose now, Pose then, Pose rest) {
        List<Pose> spots = spots(path, lane, from, end);
        for (int i = from; i < end; i++) {
            path.work[i] = Work.MOVE;
        }
        // The key before is where the last load was let go.
        int start = Math.max(from - 1, 0), time = start;
        List<Pose> chosen = new ArrayList<>();
        Pose at = now;
        while (!spots.isEmpty()) {
            Pose here = at, next = spots.stream().min(Comparator.comparingDouble(p -> p.at.distanceSquared(here.at))).orElseThrow();
            spots.remove(next);
            int there = at.to(next, detour(lane, end, at, next));
            if (time + there + SPOT + next.to(then, detour(lane, end, next, then)) <= end) {
                time += there + SPOT;
                chosen.add(next);
                at = next;
            }
        }
        int longer = chosen.isEmpty() ? 0 : Math.clamp((end - time - at.to(then, detour(lane, end, at, then))) / chosen.size(), 0, SPOT_LONG - SPOT);
        time = start;
        at = now;
        for (Pose spot : chosen) {
            Vector3f round = detour(lane, end, at, spot);
            int there = time + at.to(spot, round);
            leg(path, time, there, at, spot, round);
            time = there + SPOT + longer;
            hold(path, there, time, spot, Work.WELD);
            at = spot;
        }
        // Long enough to go home in between.
        Vector3f home = detour(lane, end, at, rest), back = detour(lane, end, rest, then);
        if (end - time > at.to(rest, home) + rest.to(then, back) + 2 * SPOT) {
            int there = time + at.to(rest, home) * 5 / 4;
            leg(path, time, there, at, rest, home);
            time = end - rest.to(then, back) * 5 / 4;
            hold(path, there, Math.max(there, time), rest, Work.MOVE);
            time = Math.max(there, time);
            at = rest;
        }
        Vector3f round = detour(lane, end, at, then);
        int there = Math.min(end, time + at.to(then, round) * 3 / 2);
        leg(path, time, there, at, then, round);
        hold(path, there, end, then, Work.MOVE);
    }

    /** Where the assembly's tool stood still to weld. */
    private List<Pose> spots(Path path, int lane, int from, int end) {
        List<Pose> out = new ArrayList<>();
        List<Vector3f> seen = new ArrayList<>();
        for (int i = from; i < end; i++) {
            int first = i;
            while (i < end && path.work[i] == Work.WELD) {
                i++;
            }
            if (i == first) {
                continue;
            }
            int before = out.size();
            for (int k = first + 1; k < i; k++) {
                Vector3f at = path.at[k];
                if (at.distance(path.at[k - 1]) < 0.01F && seen.stream().noneMatch(p -> p.distance(at) < APART)) {
                    seen.add(at);
                    Pose spot = clear(lane, end, new Vector3f(at), path.normal[k], false);
                    if (spot != null) {
                        out.add(spot);
                    }
                }
            }
            if (out.size() == before) {
                Pose middle = pose(path, (first + i) / 2);
                out.add(clear(lane, end, middle.at, middle.normal, true));
            }
        }
        return out;
    }

    private void leg(Path path, int from, int to, Pose a, Pose b, Vector3f detour) {
        float turn = from == 0 ? turn(a.head) : path.turned[from], by = shortest(turn, b.head);
        for (int i = from; i <= Math.min(to, ticks); i++) {
            float t = (float) (i - from) / Math.max(1, to - from);
            // Its first and last key belong to what it goes from and to, which is in the same place.
            if (i > from || from == 0) {
                path.turned[i] = turn + by * swing(t);
                path.head[i] = b.head;
            }
            if (kept(path.work[i])) {
                continue;
            }
            path.normal[i] = turning(a, b, t);
            path.at[i] = along(a, b, detour, t, path.normal[i]);
        }
        if (a.head != b.head) {
            events.add(new Event(from + 0.8F * (to - from), indexOf(path), Cue.CHANGE, new Vector3f(b.at)));
        }
    }

    private void hold(Path path, int from, int to, Pose pose, Work work) {
        for (int i = from; i <= Math.min(to, ticks); i++) {
            path.turned[i] = i == 0 ? turn(pose.head) : path.turned[Math.min(i - 1, Math.max(from - 1, 0))];
            path.head[i] = pose.head;
            if (kept(path.work[i])) {
                continue;
            }
            path.at[i] = new Vector3f(pose.at);
            path.normal[i] = new Vector3f(pose.normal);
            path.work[i] = i < to ? work : Work.MOVE;
        }
    }

    private static float turn(int head) {
        return -VehiclePlantRenderer.THIRD * head;
    }

    private static float shortest(float from, int head) {
        return (float) Math.IEEEremainder(turn(head) - from, Mth.TWO_PI);
    }

    private int indexOf(Path path) {
        return List.of(lanes).indexOf(path);
    }

    /** Starts and stops without a jolt: no speed and no acceleration at either end. */
    static float swing(float t) {
        return t * t * t * (t * (t * 6 - 15) + 10);
    }

    /** Averages tool and direction, less the nearer a load is: that one is held where it is drawn. */
    private void glide(Path path, int lane) {
        int[] free = new int[ticks + 1];
        for (int i = 0, since = ticks; i <= ticks; i++) {
            since = path.work[i] == Work.CARRY && !path.tracks[i] ? 0 : since + 1;
            free[i] = since;
        }
        for (int i = ticks, until = ticks; i >= 0; i--) {
            until = path.work[i] == Work.CARRY && !path.tracks[i] ? 0 : until + 1;
            free[i] = Math.min(Math.min(free[i], until), path.tracks[i] ? 3 * GLIDE : lane == VehicleAssembly.CRANE ? 2 * GLIDE : GLIDE);
            free[i] = Math.min(free[i], Math.min(i, ticks - i));
        }
        Vector3f[] at = average(path.at, free), normal = average(path.normal, free);
        for (int i = 0; i <= ticks; i++) {
            path.at[i] = at[i];
            path.normal[i] = normal[i].lengthSquared() < 1.0E-3F ? new Vector3f(i == 0 ? VehiclePlantRenderer.UP : path.normal[i - 1])
                    : normal[i].normalize();
        }
    }

    /** Hann-weighted over {@code half[i]} keys each way. */
    private static Vector3f[] average(Vector3f[] keys, int[] half) {
        Vector3f[] out = new Vector3f[keys.length];
        for (int i = 0; i < keys.length; i++) {
            Vector3f sum = new Vector3f();
            float all = 0;
            for (int k = -half[i]; k <= half[i]; k++) {
                float weight = 1 + Mth.cos(Mth.PI * k / (half[i] + 1));
                sum.fma(weight, keys[Mth.clamp(i + k, 0, keys.length - 1)]);
                all += weight;
            }
            out[i] = sum.div(all);
        }
        return out;
    }

    /** Carries the hub's side along the path instead of working it out afresh, so that it never flips; drifts level. */
    private void sides(Path path, Vector3f parked) {
        Vector3f side = null;
        for (int i = 0; i <= ticks; i++) {
            Vector3f normal = path.normal[i], level = VehiclePlantClearance.level(normal);
            if (side == null) {
                side = level.lengthSquared() > 1.0E-3F ? level.normalize() : new Vector3f(parked);
            } else if (level.lengthSquared() > 0.04F) {
                level.normalize();
                side.fma(level.dot(side) < 0 ? -0.06F : 0.06F, level);
            }
            side.fma(-side.dot(normal), normal);
            if (side.lengthSquared() < 1.0E-4F) {
                side.set(normal.y, normal.z, normal.x).cross(normal);
            }
            path.side[i] = new Vector3f(side.normalize());
        }
        float turn = side.angleSigned(parked, path.normal[ticks]);
        for (int i = Math.max(0, ticks - (int) PARK); i <= ticks; i++) {
            path.side[i].rotateAxis(turn * swing(1 - (ticks - i) / PARK), path.normal[i].x, path.normal[i].y, path.normal[i].z);
        }
    }

    /**
     * The base's place on its rail: heavy, so averaged long. Averaging cannot take it out of its tool's reach: what it averages
     * already suits every key it is averaged into.
     */
    private void base(Path path, VehicleAssembly.Rig rig, int lane) {
        Vector3f start = rig.shoulders()[lane], along = rig.travel()[lane];
        float length = along.length();
        Vector3f way = new Vector3f(along).div(length);
        float parked = rig.shoulder(lane, rig.rests()[lane]).sub(start).dot(way);
        float[] near = new float[ticks + 1], least = new float[ticks + 1], most = new float[ticks + 1];
        for (int i = 0; i <= ticks; i++) {
            Vector3f wrist = new Vector3f(path.at[i]).fma(rig.tool(), path.normal[i]).sub(start);
            near[i] = wrist.dot(way);
            wrist.fma(-near[i], way);
            float reach = rig.reach() - 0.05F, spare = root(reach * reach - wrist.lengthSquared());
            least[i] = Mth.clamp(near[i] - spare, 0, length);
            most[i] = Mth.clamp(near[i] - root(ELBOW_ROOM * ELBOW_ROOM - wrist.x * wrist.x - wrist.z * wrist.z), least[i], length);
        }
        float[] wanted = new float[ticks + 1];
        for (int i = 0; i <= ticks; i++) {
            float low = least[i], high = most[i];
            for (int k = Math.max(0, i - GLIDE_BASE); k <= Math.min(ticks, i + GLIDE_BASE); k++) {
                low = Math.max(low, least[k]);
                high = Math.min(high, most[k]);
            }
            wanted[i] = low > high ? (low + high) / 2 : Mth.clamp(near[i] - ASIDE, low, high);
        }
        for (int i = 0; i <= ticks; i++) {
            float sum = 0, all = 0;
            for (int k = -GLIDE_BASE; k <= GLIDE_BASE; k++) {
                float weight = 1 + Mth.cos(Mth.PI * k / (GLIDE_BASE + 1));
                sum += weight * wanted[Mth.clamp(i + k, 0, ticks)];
                all += weight;
            }
            float away = swing(Math.min(1, Math.min(i, ticks - i) / PARK));
            path.shoulder[i] = new Vector3f(start).fma(Math.max(Mth.lerp(away, parked, sum / all), least[i]), way);
        }
    }

    private static float root(float square) {
        return (float) Math.sqrt(Math.max(0, square));
    }

    private void events(Path path, int lane) {
        int bolted = -BOLT;
        for (int i = 1; i <= ticks; i++) {
            Work was = path.work[i - 1], is = path.work[i];
            if (is == Work.WELD && path.bolts[i] && i - bolted >= BOLT) {
                bolted = i;
                events.add(new Event(i, lane, Cue.BOLT, path.at[i]));
            }
            if (was == is) {
                continue;
            }
            Cue cue = is == Work.CARRY ? Cue.GRIPPED : is == Work.SPRAY ? Cue.SPRAY_ON : is == Work.WELD && !path.bolts[i] ? Cue.STRIKE : null;
            if (was == Work.CARRY) {
                events.add(new Event(i, lane, Cue.SET, path.at[i]));
            } else if (was == Work.SPRAY) {
                events.add(new Event(i, lane, Cue.SPRAY_OFF, path.at[i]));
            }
            if (cue != null) {
                events.add(new Event(i, lane, cue, path.at[i]));
            }
        }
    }

    // Between keys: cubic, so that speed has no steps either.

    static Vector3f at(Vector3f[] keys, float tick) {
        int i = Mth.clamp((int) tick, 0, keys.length - 1);
        float t = Mth.clamp(tick - i, 0, 1);
        Vector3f a = keys[Math.max(i - 1, 0)], b = keys[i], c = keys[Math.min(i + 1, keys.length - 1)], d = keys[Math.min(i + 2, keys.length - 1)];
        return new Vector3f(Mth.catmullrom(t, a.x, b.x, c.x, d.x), Mth.catmullrom(t, a.y, b.y, c.y, d.y), Mth.catmullrom(t, a.z, b.z, c.z, d.z));
    }

    static float at(float[] keys, float tick) {
        int i = Mth.clamp((int) tick, 0, keys.length - 1);
        return Mth.lerp(Mth.clamp(tick - i, 0, 1), keys[i], keys[Math.min(i + 1, keys.length - 1)]);
    }

    /** Turns a part's +y along {@code y} and its +x as near {@code x} as that lets it. */
    static Quaternionf along(Vector3f y, Vector3f x) {
        Vector3f up = new Vector3f(y).normalize(), side = new Vector3f(x).fma(-x.dot(up), up);
        if (side.lengthSquared() < 1.0E-4F) {
            side.set(up.y, up.z, up.x).cross(up);
        }
        side.normalize();
        return new Quaternionf().setFromNormalized(new org.joml.Matrix3f(side, up, new Vector3f(side).cross(up)));
    }
}
