package com.wf.wfntm.plant.client;

import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A build whose parts lie in their bins with the gripped side up and turn upright on the way out. Without it they stand in
 * them as they do on the vehicle, and a gripper from above goes through them.
 */
public interface GripTilt {

    /** Shares of a carry: lifted straight out first, then turned. */
    float LIFT = 0.1F;
    float TURN = 0.45F;

    void wfntm$tilt();

    /** Which way a part's gripped side faces, {@code normal} once it is turned. */
    static Vector3f facing(Vector3f normal, float carried) {
        Vector3f up = new Vector3f(0, 1, 0);
        return new Quaternionf().slerp(new Quaternionf().rotationTo(up, normal), VehiclePlantMotion.swing(Mth.clamp((carried - LIFT) / TURN, 0, 1)))
                .transform(up);
    }
}
