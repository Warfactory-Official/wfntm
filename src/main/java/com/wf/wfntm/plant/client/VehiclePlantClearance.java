package com.wf.wfntm.plant.client;

import com.wf.combinedassault.render.gem.VehicleAssembly;
import com.wf.wfntm.mixin.VehicleAssemblyAccessor;
import com.wf.wfntm.mixin.VehicleAssemblyUnitAccessor;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;

/** How far an arm is from the floor and from as much of the vehicle as stands at a time. Rig coordinates, floor at 0. */
final class VehiclePlantClearance {

    private static final float CELL = 0.15F;
    /** Distances are kept up to this. */
    private static final float FAR = 0.6F;
    /** Share of its time a part is in its place from: {@link VehicleAssembly}'s own. */
    private static final float PLACED = 0.55F;
    /** Between samples along a limb. */
    private static final float STEP = 0.15F;
    /** Of a tool at work, from its contact: meant to touch. */
    private static final float TIP = 0.3F;
    /** Half thickness of link, hub and tool. */
    private static final float LINK = 0.17F;
    private static final float HUB = 0.2F;
    private static final float HEAD = 0.14F;
    /** Gripper's plate: from the wrist, half as wide as it is. */
    private static final float PLATE = 0.7F;
    private static final float PLATE_WIDE = 0.3F;

    private final Vector3f low = new Vector3f(Float.MAX_VALUE);
    private final int nx, ny, nz;
    /** Progress each field holds from, ascending; distance to the skin by cell. */
    private final float[] from;
    private final float[][] fields;

    VehiclePlantClearance(VehicleAssembly assembly) {
        VehicleAssemblyAccessor skin = (VehicleAssemblyAccessor) (Object) assembly;
        Vector3f[][] points = new Vector3f[skin.wfntm$touch().points.length][];
        Vector3f high = new Vector3f(-Float.MAX_VALUE);
        for (int i = 0; i < points.length; i++) {
            points[i] = Arrays.stream(skin.wfntm$touch().points[i]).map(p -> skin.wfntm$frame().transformPosition(p, new Vector3f())).toArray(Vector3f[]::new);
            for (Vector3f p : points[i]) {
                low.min(p);
                high.max(p);
            }
        }
        low.sub(FAR, FAR, FAR);
        high.add(FAR, FAR, FAR);
        nx = Mth.ceil((high.x - low.x) / CELL) + 1;
        ny = Mth.ceil((high.y - low.y) / CELL) + 1;
        nz = Mth.ceil((high.z - low.z) / CELL) + 1;
        Map<Float, java.util.List<Integer>> placed = new TreeMap<>();
        for (Object of : skin.wfntm$units()) {
            VehicleAssemblyUnitAccessor unit = (VehicleAssemblyUnitAccessor) of;
            placed.computeIfAbsent(Mth.lerp(PLACED, unit.wfntm$start(), unit.wfntm$end()), k -> new java.util.ArrayList<>()).addAll(unit.wfntm$shards());
        }
        from = new float[placed.size()];
        fields = new float[from.length][];
        float[] field = new float[nx * ny * nz];
        Arrays.fill(field, FAR);
        int at = 0;
        for (var parts : placed.entrySet()) {
            field = field.clone();
            for (int shard : parts.getValue()) {
                for (Vector3f p : points[shard]) {
                    stamp(field, p);
                }
            }
            from[at] = parts.getKey();
            fields[at++] = field;
        }
    }

    private void stamp(float[] field, Vector3f p) {
        int r = Mth.ceil(FAR / CELL), cx = Math.round((p.x - low.x) / CELL), cy = Math.round((p.y - low.y) / CELL), cz = Math.round((p.z - low.z) / CELL);
        for (int x = Math.max(0, cx - r); x <= Math.min(nx - 1, cx + r); x++) {
            float dx = low.x + x * CELL - p.x;
            for (int y = Math.max(0, cy - r); y <= Math.min(ny - 1, cy + r); y++) {
                float dy = low.y + y * CELL - p.y;
                for (int z = Math.max(0, cz - r); z <= Math.min(nz - 1, cz + r); z++) {
                    float dz = low.z + z * CELL - p.z, square = dx * dx + dy * dy + dz * dz;
                    int i = (x * ny + y) * nz + z;
                    if (square < field[i] * field[i]) {
                        field[i] = (float) Math.sqrt(square);
                    }
                }
            }
        }
    }

    private float distance(float[] field, float px, float py, float pz) {
        float x = (px - low.x) / CELL, y = (py - low.y) / CELL, z = (pz - low.z) / CELL;
        int i = Mth.floor(x), j = Mth.floor(y), k = Mth.floor(z);
        if (field == null || i < 0 || j < 0 || k < 0 || i > nx - 2 || j > ny - 2 || k > nz - 2) {
            return FAR;
        }
        int at = (i * ny + j) * nz + k, up = nz, on = ny * nz;
        return (float) Mth.lerp3(x - i, y - j, z - k, field[at], field[at + on], field[at + up], field[at + on + up],
                field[at + 1], field[at + on + 1], field[at + up + 1], field[at + on + up + 1]);
    }

    /** Hub's side that keeps the idle heads level with the wrist, so neither hangs to the floor; zero where the tool points up or down. */
    static Vector3f level(Vector3f normal) {
        return new Vector3f(VehiclePlantRenderer.UP).fma(-normal.y, normal);
    }

    static Vector3f elbow(Vector3f shoulder, Vector3f wrist) {
        Vector3f out = new Vector3f(wrist).sub(shoulder);
        float half = VehiclePlantRenderer.REACH / 2, distance = out.length();
        out.div(Math.max(distance, 1.0E-4F));
        Vector3f raised = new Vector3f(VehiclePlantRenderer.UP).fma(-out.y, out);
        if (raised.lengthSquared() < 1.0E-4F) {
            raised.set(0, 0, 1);
        }
        return new Vector3f(shoulder).fma(distance / 2, out)
                .fma((float) Math.sqrt(Math.max(0, half * half - distance * distance / 4)), raised.normalize());
    }

    /**
     * How deep the arm is in the vehicle or the floor.
     *
     * @param work   head at work
     * @param turned hub's turn off the head at work
     * @return {worst, sum over all samples}
     */
    float[] depth(float progress, Vector3f shoulder, Vector3f at, Vector3f normal, Vector3f side, int work, float turned) {
        int now = from.length - 1;
        while (now >= 0 && from[now] > progress) {
            now--;
        }
        float[] field = now < 0 ? null : fields[now], out = new float[2];
        Vector3f wrist = new Vector3f(at).fma(VehiclePlantRenderer.TOOL, normal), elbow = elbow(shoulder, wrist);
        limb(field, elbow, wrist, 0, LINK, out);
        limb(field, wrist, wrist, 0, HUB, out);
        Vector3f across = new Vector3f(side).cross(normal);
        for (int head = 0; head < 3; head++) {
            float angle = turned + head * VehiclePlantRenderer.THIRD;
            Vector3f tip = new Vector3f(wrist).fma(-VehiclePlantRenderer.TOOL * Mth.cos(angle), normal)
                    .fma(-VehiclePlantRenderer.TOOL * Mth.sin(angle), across);
            limb(field, wrist, tip, head == 0 ? TIP : 0, HEAD, out);
            if (head != 0 && (work + head) % 3 == VehiclePlantMotion.GRIP) {
                Vector3f plate = new Vector3f(wrist).lerp(tip, PLATE / VehiclePlantRenderer.TOOL);
                limb(field, plate, plate, 0, PLATE_WIDE, out);
            }
        }
        return out;
    }

    private void limb(float[] field, Vector3f a, Vector3f b, float spared, float thick, float[] out) {
        float length = a.distance(b), used = Math.max(0, length - spared);
        int steps = Math.max(1, Mth.ceil(used / STEP));
        for (int i = 0; i <= steps; i++) {
            float t = length == 0 ? 0 : used / length * i / steps;
            float x = Mth.lerp(t, a.x, b.x), y = Mth.lerp(t, a.y, b.y), z = Mth.lerp(t, a.z, b.z);
            float in = thick - Math.min(y, distance(field, x, y, z));
            if (in > 0) {
                out[0] = Math.max(out[0], in);
                out[1] += in;
            }
        }
    }
}
