package com.wf.wfntm.plant.client;

import com.wf.combinedassault.render.gem.AircraftAssembly.Shop;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

/** An aircraft hall's hoist: down into the crate beside the left parts cart, up, over and down to where the load goes. Vehicle axes. */
public final class HoistWay {

    /** CombinedAssault's: share of a round until the load is taken; of its way until it is over its place. */
    private static final float FETCH = 0.22F, OVER = 0.6F;
    /** Shares of the way: up until, across from. */
    private static final float UP = 0.4F, ACROSS = 0.16F;
    /** Of the time to fetch it: lowered from. */
    private static final float LOWERED = 0.45F;

    private HoistWay() {
    }

    public static boolean ours(Shop shop) {
        return shop.reach() == AircraftHallRenderer.SHOP.reach() && shop.tool() == AircraftHallRenderer.SHOP.tool();
    }

    /** {@code to}: where CombinedAssault has it at {@code c}, straight across below the rails. */
    public static Vector3f carried(Shop shop, Vector3f to, Vector3f grip, float c) {
        float there = ease(c / OVER);
        Vector3f from = new Vector3f(shop.hi().x - 1.5F, shop.lo().y, there < 0.999F ? (to.z - there * grip.z) / (1 - there) : grip.z);
        float across = ease((c - ACROSS) / (OVER + 0.1F - ACROSS)), top = Math.max(shop.hi().y - shop.hook(), grip.y);
        return new Vector3f(Mth.lerp(across, from.x, grip.x), c < 0.5F ? Mth.lerp(ease(c / UP), from.y, top) : to.y, Mth.lerp(across, from.z, grip.z));
    }

    /** {@code hook} without a load to fetch stays over the middle. */
    public static Vector3f fetching(Shop shop, Vector3f hook, float t) {
        float middle = (shop.lo().x + shop.hi().x) / 2;
        return t >= FETCH || Math.abs(hook.x - middle) < 1.0E-3F ? hook
                : new Vector3f(hook.x, Mth.lerp(ease((t / FETCH - LOWERED) / (1 - LOWERED)), hook.y, shop.lo().y), hook.z);
    }

    private static float ease(float t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
