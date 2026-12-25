package com.wf.wfntm.empyrean;

import java.util.Arrays;
import java.util.SplittableRandom;

/**
 * The large shape of a planet, on the unit sphere: drifting plates (Cortial et al. 2019, without the simulation: how two
 * plates move tells what their border is), impact basins and shield volcanoes. A plain function of a direction, so it
 * has no seams.
 */
final class Geology {
    /**
     * @param plates how many plates there are
     * @param land share of them that carries a continent
     * @param tilt how much higher one side of the planet stands than the other
     * @param rough how much noise breaks up what the plates give
     * @param basins how many impact basins, the largest {@code basinSize} in radius (radians)
     * @param shields how many shield volcanoes, the largest {@code shieldSize} in radius
     */
    record Style(int plates, double land, double tilt, double rough, int basins, double basinSize, int shields, double shieldSize) {
    }

    enum Channel {
        /** Share of the planet that lies lower, 0 to 1. */
        LAND,
        /** Mountain belts, where plates meet: 0, up to about 1. */
        BELT,
        /** Troughs where plates part: 0 to 1 at the bottom. */
        RIFT,
        /** Shield volcanoes: 0 to 1 at the summit's rim. */
        SHIELD,
        /** Distance from the equator, 0 to 1 at a pole, its lines bent. */
        LATITUDE
    }

    /** A place on the sphere; {@code size}: an older or stronger one's say in things. */
    private record Spot(double x, double y, double z, double size) {
        double distance2(double px, double py, double pz) {
            return (px - x) * (px - x) + (py - y) * (py - y) + (pz - z) * (pz - z);
        }
    }

    private static final double BELT_WIDTH = .085, RIFT_WIDTH = .04;
    private static final int RANKS = 64, SAMPLES = 6000;

    private final int seed;
    private final Style style;
    private final Spot[] plates, basins, shields;
    private final double[] crust;
    /** Each plate's axis, as long as it turns fast. */
    private final double[][] spin;
    private final double[] high;
    private final double[] ranks = new double[RANKS + 1];

    Geology(long world, Style style) {
        SplittableRandom random = new SplittableRandom(world);
        this.style = style;
        seed = random.nextInt();
        plates = new Spot[style.plates];
        crust = new double[style.plates];
        spin = new double[style.plates][];
        double turn = random.nextDouble() * Math.PI * 2;
        for (int i = 0; i < plates.length; i++) {
            // evenly spread, then shaken: no two in one place, no two alike
            double y = 1 - (2 * i + 1.0) / plates.length, a = turn + i * 2.399963;
            double shake = 1.1 / Math.sqrt(plates.length), r = Math.sqrt(1 - y * y);
            plates[i] = spot(r * Math.cos(a) + shake * (2 * random.nextDouble() - 1), y + shake * (2 * random.nextDouble() - 1),
                    r * Math.sin(a) + shake * (2 * random.nextDouble() - 1), .25 / plates.length * random.nextDouble());
            crust[i] = i < Math.round(style.land * plates.length) ? 1 : -1;
            Spot axis = any(random, 0);
            double speed = .4 + .6 * random.nextDouble();
            spin[i] = new double[]{axis.x * speed, axis.y * speed, axis.z * speed};
        }
        for (int i = plates.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            double swap = crust[i];
            crust[i] = crust[j] + .5 * (random.nextDouble() - .5);
            crust[j] = swap;
        }
        Spot up = any(random, 0);
        high = new double[]{up.x, up.y, up.z};
        basins = spots(random, style.basins, style.basinSize);
        shields = spots(random, style.shields, style.shieldSize);
        double[] all = new double[SAMPLES];
        for (int i = 0; i < SAMPLES; i++) {
            double y = 1 - (2 * i + 1.0) / SAMPLES, r = Math.sqrt(1 - y * y), a = i * 2.399963;
            all[i] = land(r * Math.cos(a), y, r * Math.sin(a));
        }
        Arrays.sort(all);
        for (int i = 0; i <= RANKS; i++) {
            ranks[i] = all[Math.min(SAMPLES - 1, i * SAMPLES / RANKS)];
        }
    }

    private static Spot spot(double x, double y, double z, double size) {
        double length = Math.sqrt(x * x + y * y + z * z);
        return new Spot(x / length, y / length, z / length, size);
    }

    private static Spot any(SplittableRandom random, double size) {
        double y = 2 * random.nextDouble() - 1, a = random.nextDouble() * Math.PI * 2, r = Math.sqrt(1 - y * y);
        return new Spot(r * Math.cos(a), y, r * Math.sin(a), size);
    }

    /** Few large ones and many small, as impacts are. */
    private static Spot[] spots(SplittableRandom random, int count, double largest) {
        Spot[] all = new Spot[count];
        for (int i = 0; i < count; i++) {
            all[i] = any(random, largest * (.8 + .4 * random.nextDouble()) / Math.pow(1 + i, .45));
        }
        return all;
    }

    /** {@code x, y, z}: a direction from the planet's centre, of length 1. */
    double at(Channel channel, double x, double y, double z) {
        return switch (channel) {
            case LAND -> rank(land(x, y, z));
            case BELT -> border(x, y, z, true);
            case RIFT -> border(x, y, z, false);
            case SHIELD -> shield(x, y, z);
            // Empyrean's poles are on its x axis
            case LATITUDE -> Math.clamp(Math.abs(x) + .16 * fbm(x, y, z, 4, 8, 11), 0.0, 1.0);
        };
    }

    private double rank(double value) {
        int i = Arrays.binarySearch(ranks, value);
        if (i >= 0) {
            return (double) i / RANKS;
        }
        int above = -i - 1;
        if (above == 0) {
            return 0;
        }
        if (above > RANKS) {
            return 1;
        }
        return (above - 1 + (value - ranks[above - 1]) / (ranks[above] - ranks[above - 1])) / RANKS;
    }

    private double land(double x, double y, double z) {
        double[] p = bend(x, y, z);
        double sum = 0, weights = 0, nearest = nearest(p);
        for (int i = 0; i < plates.length; i++) {
            double weight = weight(i, p, nearest, .16);
            sum += weight * crust[i];
            weights += weight;
        }
        double broken = fbm(x, y, z, 2.1, 9, 23);
        double height = sum / weights + style.tilt * (x * high[0] + y * high[1] + z * high[2]) + style.rough * broken;
        for (Spot basin : basins) {
            double far = basin.distance2(x + .35 * (p[0] - x), y + .35 * (p[1] - y), z + .35 * (p[2] - z)) / (basin.size * basin.size);
            if (far < 2.25) {
                double t = Math.sqrt(far) * (1 + .3 * broken);
                // a level floor, a wall, a raised rim that runs out
                height += -2.2 * (1 - smooth(.72, 1, t)) + .5 * smooth(.85, 1.03, t) * (1 - smooth(1.03, 1.5, t));
            }
        }
        return height;
    }

    /** How hard plates press together, or pull apart, at the borders near a place. */
    private double border(double x, double y, double z, boolean closing) {
        double[] p = bend(x, y, z);
        double width = closing ? BELT_WIDTH : RIFT_WIDTH, nearest = nearest(p), sum = 0, weights = 0;
        for (int i = 0; i < plates.length; i++) {
            double weight = weight(i, p, nearest, width * .35);
            if (weight == 0) {
                continue;
            }
            weights += weight;
            for (int j = 0; j < plates.length; j++) {
                if (i == j) {
                    continue;
                }
                double nx = plates[j].x - plates[i].x, ny = plates[j].y - plates[i].y, nz = plates[j].z - plates[i].z;
                double apart = Math.sqrt(nx * nx + ny * ny + nz * nz);
                double away = (reach(j, p) - reach(i, p)) / (2 * apart);
                if (away > width * 2.2) {
                    continue;
                }
                double wx = spin[i][0] - spin[j][0], wy = spin[i][1] - spin[j][1], wz = spin[i][2] - spin[j][2];
                double closes = ((wy * p[2] - wz * p[1]) * nx + (wz * p[0] - wx * p[2]) * ny + (wx * p[1] - wy * p[0]) * nz) / apart;
                double force = Math.min(1, 1.6 * (closing ? closes : -closes));
                if (force > 0) {
                    sum += weight * force * Math.exp(-away * away / (width * width) * 1.5);
                }
            }
        }
        double border = Math.min(1, sum / weights);
        if (border < .01) {
            return 0;
        }
        return closing ? border * (.35 + .75 * ridges(x, y, z)) : smooth(.18, .8, border + .12 * fbm(x, y, z, 9, 4, 31));
    }

    private double shield(double x, double y, double z) {
        double most = 0;
        for (Spot shield : shields) {
            double far = shield.distance2(x, y, z) / (shield.size * shield.size);
            if (far < 1) {
                double t = Math.sqrt(far) * (1 + .12 * fbm(x, y, z, 3 / shield.size, 3, 47));
                double height = t < .13 ? .8 + .13 * smooth(.09, .13, t) : Math.pow(Math.max(0, 1 - (t - .13) / .87), 1.7);
                most = Math.max(most, height);
            }
        }
        return most;
    }

    private double reach(int plate, double[] p) {
        return plates[plate].distance2(p[0], p[1], p[2]) - plates[plate].size;
    }

    private double nearest(double[] p) {
        double nearest = 9;
        for (int i = 0; i < plates.length; i++) {
            nearest = Math.min(nearest, reach(i, p));
        }
        return nearest;
    }

    /** A plate's say in a place: whole in its middle, shared near a border. */
    private double weight(int plate, double[] p, double nearest, double softness) {
        double t = (reach(plate, p) - nearest) / softness;
        return t > 6 ? 0 : Math.exp(-t);
    }

    /** The place whose plate this one belongs to: borders wander as these do. */
    private double[] bend(double x, double y, double z) {
        return new double[]{x + .3 * fbm(x, y, z, 1.7, 7, 1), y + .3 * fbm(x, y, z, 1.7, 7, 2), z + .3 * fbm(x, y, z, 1.7, 7, 3)};
    }

    /** Musgrave's ridged noise: crests, each finer one strongest on the last. 0 to about 1. */
    private double ridges(double x, double y, double z) {
        double sum = 0, size = .5, last = 1, scale = 11;
        for (int i = 0; i < 6; i++) {
            double ridge = 1 - Math.abs(noise(x * scale, y * scale, z * scale, 60 + i)) * 1.6;
            ridge = Math.max(0, ridge) * Math.max(0, ridge) * last;
            sum += ridge * size;
            last = Math.min(1, ridge * 1.6);
            size *= .55;
            scale *= 2.1;
        }
        return Math.min(1, sum);
    }

    private double fbm(double x, double y, double z, double scale, int octaves, int salt) {
        double sum = 0, size = .5;
        for (int i = 0; i < octaves; i++) {
            sum += size * noise(x * scale, y * scale, z * scale, salt * 16 + i);
            size *= .5;
            scale *= 2.03;
        }
        return sum;
    }

    static double smooth(double from, double to, double value) {
        double t = Math.clamp((value - from) / (to - from), 0.0, 1.0);
        return t * t * (3 - 2 * t);
    }

    /** Perlin's gradient noise, about -1 to 1. */
    private double noise(double x, double y, double z, int salt) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y), iz = (int) Math.floor(z);
        double fx = x - ix, fy = y - iy, fz = z - iz;
        double u = fx * fx * fx * (fx * (fx * 6 - 15) + 10), v = fy * fy * fy * (fy * (fy * 6 - 15) + 10), w = fz * fz * fz * (fz * (fz * 6 - 15) + 10);
        int s = seed + salt * 0x3C6EF372;
        double low = mix(v, mix(u, corner(ix, iy, iz, s, fx, fy, fz), corner(ix + 1, iy, iz, s, fx - 1, fy, fz)),
                mix(u, corner(ix, iy + 1, iz, s, fx, fy - 1, fz), corner(ix + 1, iy + 1, iz, s, fx - 1, fy - 1, fz)));
        double high = mix(v, mix(u, corner(ix, iy, iz + 1, s, fx, fy, fz - 1), corner(ix + 1, iy, iz + 1, s, fx - 1, fy, fz - 1)),
                mix(u, corner(ix, iy + 1, iz + 1, s, fx, fy - 1, fz - 1), corner(ix + 1, iy + 1, iz + 1, s, fx - 1, fy - 1, fz - 1)));
        return mix(w, low, high);
    }

    private static double mix(double t, double a, double b) {
        return a + t * (b - a);
    }

    static int hash(int x, int y, int z, int salt) {
        int h = salt ^ x * 0x27D4EB2D ^ y * 0x165667B1 ^ z * 0x9E3779B1;
        h = (h ^ h >>> 15) * 0x85EBCA6B;
        h = (h ^ h >>> 13) * 0xC2B2AE35;
        return h ^ h >>> 16;
    }

    private static double corner(int x, int y, int z, int salt, double fx, double fy, double fz) {
        return switch (hash(x, y, z, salt) & 15) {
            case 0, 12 -> fx + fy;
            case 1, 13 -> -fx + fy;
            case 2 -> fx - fy;
            case 3 -> -fx - fy;
            case 4 -> fx + fz;
            case 5 -> -fx + fz;
            case 6 -> fx - fz;
            case 7 -> -fx - fz;
            case 8 -> fy + fz;
            case 9, 14 -> -fy + fz;
            case 10 -> fy - fz;
            default -> -fy - fz;
        };
    }
}
