package com.wf.wfntm.plant.client;

import com.wf.combinedassault.render.gem.AircraftAssembly;
import com.wf.combinedassault.render.gem.AircraftAssembly.Arm;
import com.wf.combinedassault.render.gem.AircraftAssembly.Bridge;
import com.wf.combinedassault.render.gem.VehicleAssembly.Work;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

/**
 * {@link AircraftAssembly}'s bridges without a jerk. It works out where an arm hangs afresh at every instant, which jumps blocks
 * at a time, and has its arms race back to the carts.
 */
final class HallMotion {

    /** CombinedAssault's: end of a round's fetching, its carrying and of the last round. */
    private static final float FETCH = 0.22F, PLACED = 0.66F, PAINT = 0.88F;
    /** The same two in this hall's time. */
    private static final float FETCHED = 0.38F, SET = 0.76F;
    /** Ticks each way an arm's place on its bridge is averaged over; its tool, while it carries nothing. */
    private static final int GLIDE = 12, GLIDE_TOOL = 6;
    /** An arm hangs this far over its wrist when that is less than {@link #BESIDE} away to the side, else it folds through itself. */
    private static final float OVER = 2.4F, BESIDE = 1.5F;
    private static final float HIGHEST = AircraftHallRenderer.SHOP.hi().y - AircraftHallRenderer.SHOP.hang();

    private final AircraftAssembly build;
    private final int ticks, rounds;
    /** By arm and tick. */
    private final Vector3f[][] shoulders, tools;
    private final float reach;

    /** {@code rounds}: 0 = not known, its time is as CombinedAssault has it. */
    HallMotion(AircraftAssembly build, int ticks, int rounds, float reach) {
        this.build = build;
        this.ticks = ticks;
        this.rounds = rounds;
        this.reach = reach;
        shoulders = new Vector3f[2 * AircraftHallRenderer.SHOP.bridges()][ticks + 1];
        tools = new Vector3f[shoulders.length][ticks + 1];
        boolean[][] carries = new boolean[shoulders.length][ticks + 1];
        for (int i = 0; i <= ticks; i++) {
            Bridge[] all = build.bridges(time((float) i / ticks));
            for (int lane = 0; lane < shoulders.length; lane++) {
                Arm arm = all[lane / 2].arms()[lane % 2];
                shoulders[lane][i] = arm.shoulder();
                tools[lane][i] = arm.at();
                carries[lane][i] = arm.work() == Work.CARRY;
            }
        }
        for (int lane = 0; lane < shoulders.length; lane++) {
            int[] wide = free(new boolean[ticks + 1], GLIDE), loose = free(carries[lane], GLIDE_TOOL);
            shoulders[lane] = glide(glide(shoulders[lane], wide), wide);
            tools[lane] = glide(glide(tools[lane], loose), loose);
        }
    }

    /** Ticks to the nearest one that is {@code held} or an end, {@code most} at most. */
    static int[] free(boolean[] held, int most) {
        int[] out = new int[held.length];
        for (int i = 0, since = 0; i < held.length; i++) {
            out[i] = since = held[i] ? 0 : Math.min(most, i == 0 ? 0 : since + 1);
        }
        for (int i = held.length - 1, until = 0; i >= 0; i--) {
            until = held[i] || i == held.length - 1 ? 0 : until + 1;
            out[i] = Math.min(out[i], until);
        }
        return out;
    }

    /** Mean over {@code wide} ticks each way. */
    static Vector3f[] glide(Vector3f[] path, int[] wide) {
        Vector3f[] out = new Vector3f[path.length];
        for (int i = 0; i < path.length; i++) {
            out[i] = new Vector3f();
            for (int k = -wide[i]; k <= wide[i]; k++) {
                out[i].add(path[i + k]);
            }
            out[i].div(2 * wide[i] + 1);
        }
        return out;
    }

    /** CombinedAssault's progress at the hall's: more of a round for fetching. */
    float time(float progress) {
        return time(progress, rounds);
    }

    static float time(float progress, int rounds) {
        if (rounds == 0 || progress <= 0 || progress >= PAINT) {
            return progress;
        }
        float at = progress / PAINT * rounds;
        int round = Math.min((int) at, rounds - 1);
        float t = at - round;
        t = t < FETCHED ? t / FETCHED * FETCH
                : t < SET ? Mth.map(t, FETCHED, SET, FETCH, PLACED) : Mth.map(t, SET, 1, PLACED, 1);
        return (round + t) / rounds * PAINT;
    }

    Bridge[] bridges(float progress) {
        Bridge[] all = build.bridges(time(progress));
        float at = Mth.clamp(progress, 0, 1) * ticks;
        int i = Math.min((int) at, ticks - 1);
        for (int lane = 0; lane < shoulders.length; lane++) {
            Bridge bridge = all[lane / 2];
            Arm arm = bridge.arms()[lane % 2];
            Vector3f shoulder = new Vector3f(shoulders[lane][i]).lerp(shoulders[lane][i + 1], at - i);
            shoulder.z = bridge.z();
            Vector3f tool = arm.work() == Work.CARRY ? arm.at() : new Vector3f(tools[lane][i]).lerp(tools[lane][i + 1], at - i);
            Vector3f wrist = new Vector3f(arm.normal()).normalize(VehiclePlantRenderer.TOOL).add(tool);
            bridge.arms()[lane % 2] = new Arm(within(over(shoulder, wrist), wrist, reach), tool, arm.normal(), arm.work());
        }
        return all;
    }

    private static Vector3f over(Vector3f shoulder, Vector3f wrist) {
        float beside = Mth.clamp((float) Math.hypot(shoulder.x - wrist.x, shoulder.z - wrist.z) / BESIDE - 1, 0, 1);
        shoulder.y = Math.max(shoulder.y, Math.min(wrist.y + Mth.lerp(beside, OVER, 0), HIGHEST));
        return shoulder;
    }

    /** {@code shoulder}, along its bridge and up or down as near to {@code wrist} as it has to be. */
    static Vector3f within(Vector3f shoulder, Vector3f wrist, float reach) {
        float x = shoulder.x - wrist.x, y = shoulder.y - wrist.y, z = shoulder.z - wrist.z;
        float most = Mth.sqrt(Math.max(0, reach * reach - z * z)), flat = Mth.sqrt(x * x + y * y);
        return flat <= most ? shoulder : new Vector3f(wrist.x + x * most / flat, wrist.y + y * most / flat, shoulder.z);
    }
}
