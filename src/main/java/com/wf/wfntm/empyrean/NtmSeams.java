package com.wf.wfntm.empyrean;

import com.golem.spacemod.space.Altitudes;
import com.golem.spacemod.planet.math.CubeFace;
import com.golem.spacemod.planet.math.FaceTopology.Side;
import com.golem.spacemod.planet.world.Crossing;
import com.golem.spacemod.planet.world.PlanetGeometry;
import com.golem.spacemod.planet.world.PlanetLevels;
import com.golem.spacemod.planet.world.SeamViews;
import com.golem.spacemod.planet.world.SeamViews.Planar;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * Raw coordinates across the edges of a cube planet. Its six faces lie apart in the level, so two places close on the
 * planet can be tens of thousands of blocks apart in x/z. Everything here is the identity off a cube planet or without
 * Empyrean; safe to call either way.
 */
public final class NtmSeams {
    // well inside the half gap, so a step past an edge still names the edge it crossed
    private static final double STEP = 64;

    private NtmSeams() {
    }

    /**
     * Where (x, z) is in the unfolded frame of a viewer at (vx, vz): the point to aim at, measure to or draw, so that
     * a straight line from the viewer reaches it. {x, z}, unchanged on the viewer's own face.
     */
    public static double[] seen(Level level, double vx, double vz, double x, double z) {
        return NtmCoverage.EMPYREAN ? Cube.seen(level, vx, vz, x, z) : new double[] {x, z};
    }

    /** {@link #seen(Level, double, double, double, double)}, height kept. */
    public static Vec3 seen(Level level, Vec3 viewer, Vec3 at) {
        double[] p = seen(level, viewer.x, viewer.z, at.x, at.z);
        return p[0] == at.x && p[1] == at.z ? at : new Vec3(p[0], at.y, p[1]);
    }

    /** {@code motion} of something at the real place {@code at}, as the viewer sees it go. */
    public static Vec3 seenMotion(Level level, Vec3 viewer, Vec3 at, Vec3 motion) {
        Vec3 a = seen(level, viewer, at);
        if (a == at) {
            return motion;
        }
        Vec3 east = seen(level, viewer, at.add(1, 0, 0)).subtract(a);
        Vec3 south = seen(level, viewer, at.add(0, 0, 1)).subtract(a);
        return new Vec3(east.x * motion.x + south.x * motion.z, motion.y, east.z * motion.x + south.z * motion.z);
    }

    /** Where {@code viewer} sees {@code target}: the point to aim at or go to. */
    public static Vec3 seen(Entity viewer, Entity target) {
        return seen(viewer.level(), viewer.position(), target.position());
    }

    /** What a search of {@code box} round {@code at} found on its own face, with what is as near over the edges. */
    @SuppressWarnings("unchecked")
    public static <T extends Entity> List<T> withBeyond(ServerLevel level, Vec3 at, AABB box, List<T> found,
                                                        Predicate<? super Entity> test) {
        List<Entity> beyond = beyond(level, at, box.getXsize() / 2, test);
        if (beyond.isEmpty()) {
            return found;
        }
        List<T> all = new ArrayList<>(found);
        all.addAll((List<T>) beyond);
        return all;
    }

    /** Where {@code at} lies in the frame of each other face within {@code range} of it. */
    public static List<Vec3> over(ServerLevel level, Vec3 at, double range) {
        return NtmCoverage.EMPYREAN ? Cube.over(level, at, range) : List.of();
    }

    /** Tells what listens for missiles near {@code at} of one, on its own face and in any battery's reach of an edge. */
    public static void threat(ServerLevel level, Vec3 at, Consumer<Vec3> tell) {
        tell.accept(at);
        over(level, at, 512).forEach(tell);
    }

    /** Entities within {@code range} of {@code at} on the faces over the edges; those on its own face are not in it. */
    public static List<Entity> beyond(ServerLevel level, Vec3 at, double range, Predicate<? super Entity> test) {
        Set<Entity> found = new LinkedHashSet<>();
        for (Vec3 there : over(level, at, range)) {
            found.addAll(level.getEntities((Entity) null, new AABB(there, there).inflate(range), test));
        }
        return new ArrayList<>(found);
    }

    /**
     * The real column under a point of a viewer's unfolded frame, however far past an edge: the inverse of
     * {@link #seen}. {@link #real} cannot tell one far out from a place on the face that lies there in the level.
     */
    public static double[] walked(Level level, double vx, double vz, double x, double z) {
        return NtmCoverage.EMPYREAN ? Cube.walked(PlanetLevels.geometry(level), vx, vz, x, z) : new double[] {x, z};
    }

    /** {@link #walked} as maps from the viewer's frame at (x, z), {@code t} 0; null on the viewer's own face. */
    @Nullable
    public static Over home(Level level, double vx, double vz, double x, double z) {
        return NtmCoverage.EMPYREAN ? Cube.home(PlanetLevels.geometry(level), vx, vz, x, z) : null;
    }

    /**
     * {@link #walked} for whole maps of the ground within {@code range} of (vx, vz): one lookup a column, no walk.
     * Null when no edge is that near.
     */
    @Nullable
    public static BiFunction<Double, Double, double[]> ground(Level level, double vx, double vz, double range) {
        return NtmCoverage.EMPYREAN ? Cube.ground(PlanetLevels.geometry(level), vx, vz, range) : null;
    }

    /** An edge crossed at {@code t} of a straight move, with the maps into the next face's frame. */
    public record Over(double t, UnaryOperator<Vec3> place, UnaryOperator<Vec3> turn) {
    }

    /** The first edge a move goes over; null for none, or for a move that starts off its face. */
    @Nullable
    public static Over over(Level level, Vec3 from, Vec3 to) {
        return NtmCoverage.EMPYREAN ? Cube.over(PlanetLevels.geometry(level), from, to) : null;
    }

    /** The map back onto the ground for something past an edge, {@code t} 0; null on a face. */
    @Nullable
    public static Over off(Level level, Vec3 at) {
        return NtmCoverage.EMPYREAN ? Cube.off(PlanetLevels.geometry(level), at) : null;
    }

    /** A block raycast that goes on over the edges; the hit is in the frame of {@code from}. */
    public static BlockHitResult clip(Level level, Vec3 from, Vec3 to,
                                      BiFunction<Vec3, Vec3, BlockHitResult> clip) {
        Over over = over(level, from, to);
        if (over == null) {
            return clip.apply(from, to);
        }
        Vec3 edge = from.lerp(to, over.t());
        BlockHitResult near = clip.apply(from, edge);
        if (near.getType() != HitResult.Type.MISS) {
            return near;
        }
        // shortcut: one edge; a ray over a cube corner's second edge sees air there
        Vec3 start = over.place().apply(edge);
        BlockHitResult far = clip.apply(start, over.place().apply(to));
        Vec3 at = far.getType() == HitResult.Type.MISS ? to
                : edge.add(to.subtract(from).normalize().scale(far.getLocation().distanceTo(start)));
        return far.getType() == HitResult.Type.MISS
                ? BlockHitResult.miss(at, far.getDirection(), far.getBlockPos())
                : new BlockHitResult(at, far.getDirection(), far.getBlockPos(), far.isInside());
    }

    /** The real block column a point just past an edge stands for. */
    public static double[] real(Level level, double x, double z) {
        return NtmCoverage.EMPYREAN ? Cube.real(PlanetLevels.geometry(level), x, z) : new double[] {x, z};
    }

    /**
     * Loads the far side of an edge before something flying at (vx, vz) from (x, z) is moved over it: Empyrean moves
     * it at once, and in an unloaded chunk it would stop ticking.
     */
    public static void load(ServerLevel level, double x, double z, double vx, double vz) {
        double speed = Math.hypot(vx, vz);
        for (int ahead = 0; ahead <= 96; ahead += 32) {
            double px = speed > 0 ? x + vx / speed * ahead : x;
            double pz = speed > 0 ? z + vz / speed * ahead : z;
            double[] at = real(level, px, pz);
            if (at[0] != px || at[1] != pz) {
                BlockPos there = BlockPos.containing(at[0], 0, at[1]);
                // vanilla's short-lived, entity-ticking ticket; it lapses on its own
                level.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(there), 3, there);
                level.getChunkAt(there);
                // and the strip past the edge, where something slow sits for a few ticks before it is moved
                BlockPos past = BlockPos.containing(px, 0, pz);
                level.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(past), 3, past);
            }
        }
    }

    public static double distance(Level level, double vx, double vz, double x, double z) {
        double[] at = seen(level, vx, vz, x, z);
        return Math.hypot(at[0] - vx, at[1] - vz);
    }

    /**
     * The edge something that was at (fromX, fromZ) and is now at (toX, toZ) went over, as a map of the old frame's
     * coordinates into the new one, or null.
     */
    public static double[] carried(Level level, double fromX, double fromZ, double toX, double toZ, double x, double z) {
        return NtmCoverage.EMPYREAN ? Cube.carried(level, fromX, fromZ, toX, toZ, x, z) : null;
    }

    /** Whether Empyrean has put something that had flown up to {@code flown} back to {@code y}, the top of its sky. */
    public static boolean stoppedAtSky(double y, double flown) {
        return NtmCoverage.EMPYREAN && Cube.stoppedAtSky(y, flown);
    }

    // apart so that NtmSeams loads without Empyrean
    private static final class Cube {

        static boolean stoppedAtSky(double y, double flown) {
            return y == Altitudes.HANDOFF_UP && flown > y;
        }

        static double[] real(PlanetGeometry g, double x, double z) {
            double[] at = {x, z};
            if (g == null) {
                return at;
            }
            for (int i = 0; i < 3; i++) {
                Planar over = Crossing.due(g, at[0], at[1], 0);
                if (over == null) {
                    break;
                }
                at = over.apply(at[0], at[1]);
            }
            return at;
        }

        static List<Vec3> over(ServerLevel level, Vec3 at, double range) {
            PlanetGeometry g = PlanetLevels.geometry(level);
            if (g == null) {
                return List.of();
            }
            List<Vec3> there = new ArrayList<>();
            for (SeamViews.View view : SeamViews.around(g, at.x, at.z, range)) {
                if (view.depth() > 0) {
                    double[] p = view.toFace().apply(at.x, at.z);
                    there.add(new Vec3(p[0], at.y, p[1]));
                }
            }
            return there;
        }

        static double[] walked(PlanetGeometry g, double vx, double vz, double x, double z) {
            if (g == null || Crossing.due(g, x, z, 0) == null
                    && SeamViews.faceAt(g, vx, vz) == SeamViews.faceAt(g, x, z)) {
                return new double[] {x, z};
            }
            return walk(g, vx, vz, x, z).apply(x, z);
        }

        static Over home(PlanetGeometry g, double vx, double vz, double x, double z) {
            if (g == null) {
                return null;
            }
            Planar walked = walk(g, vx, vz, x, z);
            return walked == Planar.IDENTITY ? null : map(0, walked);
        }

        static BiFunction<Double, Double, double[]> ground(PlanetGeometry g, double vx, double vz, double range) {
            List<SeamViews.View> views = g == null ? List.of() : SeamViews.around(g, vx, vz, range);
            if (views.size() < 2) {
                return null;
            }
            return (x, z) -> {
                for (SeamViews.View view : views) {
                    double[] p = view.toFace().apply(x, z);
                    if (SeamViews.faceAt(g, p[0], p[1]) == view.face() && Crossing.due(g, p[0], p[1], 0) == null) {
                        return p;
                    }
                }
                return new double[] {x, z};
            };
        }

        private static Planar walk(PlanetGeometry g, double vx, double vz, double x, double z) {
            Planar walked = Planar.IDENTITY;
            int steps = (int) Math.ceil(Math.hypot(x - vx, z - vz) / STEP);
            for (int i = 1; i <= steps; i++) {
                double[] p = walked.apply(vx + (x - vx) * i / steps, vz + (z - vz) * i / steps);
                Planar over = Crossing.due(g, p[0], p[1], 0);
                if (over != null) {
                    walked = walked.then(over);
                }
            }
            return walked;
        }

        static Over over(PlanetGeometry g, Vec3 from, Vec3 to) {
            if (g == null || Crossing.due(g, from.x, from.z, 0) != null) {
                return null;
            }
            // a step inside the half gap: a longer ray must still name the edge it goes over
            double length = Math.hypot(to.x - from.x, to.z - from.z);
            int steps = Math.max(1, (int) Math.ceil(length / STEP));
            for (int i = 1; i <= steps; i++) {
                Vec3 p = from.lerp(to, (double) i / steps);
                Planar over = Crossing.due(g, p.x, p.z, 0);
                if (over == null) {
                    continue;
                }
                double lo = (double) (i - 1) / steps;
                double hi = (double) i / steps;
                while ((hi - lo) * length > 1.0E-6) {
                    double mid = (lo + hi) / 2;
                    Vec3 m = from.lerp(to, mid);
                    Planar at = Crossing.due(g, m.x, m.z, 0);
                    if (at == null) {
                        lo = mid;
                    } else {
                        hi = mid;
                        over = at;
                    }
                }
                return map(hi, over);
            }
            return null;
        }

        static Over off(PlanetGeometry g, Vec3 at) {
            Planar over = g == null ? null : Crossing.due(g, at.x, at.z, 0);
            return over == null ? null : map(0, over);
        }

        private static Over map(double t, Planar over) {
            return new Over(t, v -> {
                double[] p = over.apply(v.x, v.z);
                return new Vec3(p[0], v.y, p[1]);
            }, v -> {
                double[] d = over.applyDirection(v.x, v.z);
                return new Vec3(d[0], v.y, d[1]);
            });
        }

        static double[] seen(Level level, double vx, double vz, double x, double z) {
            PlanetGeometry g = PlanetLevels.geometry(level);
            if (g == null) {
                return new double[] {x, z};
            }
            double[] to = real(g, x, z);
            CubeFace from = SeamViews.faceAt(g, vx, vz);
            CubeFace face = SeamViews.faceAt(g, to[0], to[1]);
            if (from == null || face == null || from == face) {
                return to;
            }
            SeamViews.Edges edges = SeamViews.edges(g);
            Nearest best = new Nearest(g, vx, vz, to);
            // the neighbours over one edge, and the opposite face (or a corner's far way round) over two
            for (Side first : Side.values()) {
                CubeFace next = edges.neighbour(from, first);
                Planar back = edges.inverse(from, first);
                if (next == face) {
                    best.offer(back.apply(to[0], to[1]));
                }
                for (Side second : Side.values()) {
                    if (edges.neighbour(next, second) == face) {
                        double[] on = edges.inverse(next, second).apply(to[0], to[1]);
                        best.offer(back.apply(on[0], on[1]));
                    }
                }
            }
            return best.at != null ? best.at : to;
        }

        static double[] carried(Level level, double fromX, double fromZ, double toX, double toZ, double x, double z) {
            PlanetGeometry g = PlanetLevels.geometry(level);
            Planar over = g == null ? null : Crossing.missed(g, fromX, fromZ, toX, toZ);
            return over == null ? null : over.apply(x, z);
        }

        /** The nearest unfolding a straight walk really ends at; failing that, the nearest of all. */
        private static final class Nearest {
            private final PlanetGeometry g;
            private final double vx;
            private final double vz;
            private final double[] real;
            private double score = Double.MAX_VALUE;
            double[] at;

            Nearest(PlanetGeometry g, double vx, double vz, double[] real) {
                this.g = g;
                this.vx = vx;
                this.vz = vz;
                this.real = real;
            }

            void offer(double[] q) {
                double d = Math.hypot(q[0] - vx, q[1] - vz);
                // any that arrives beats any that does not
                if (d >= score) {
                    return;
                }
                double s = arrives(q) ? d : d + 1e9;
                if (s < score) {
                    score = s;
                    at = q;
                }
            }

            private boolean arrives(double[] q) {
                double[] end = walk(g, vx, vz, q[0], q[1]).apply(q[0], q[1]);
                return Math.hypot(end[0] - real[0], end[1] - real[1]) < 2;
            }
        }
    }
}
