package com.wf.wfntm.gun.client;

import com.wf.mineassault.fx.client.GunFx;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.client.LocalGun;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What the jet does to the local player who holds it: it slams the gun back as the valve opens, leans on it and shudders
 * while it runs, and lets it lurch forward as it stops. The view is thrown up a little, creeps, and comes back.
 */
final class NtmExtinguisherKick {
    /** Metres the running jet holds the gun back; metres a second the opening valve throws it; the arms as a spring. */
    private static final float LEAN = 0.035F, SLAM = 2.4F, STIFF = 21, DAMPED = 0.38F;
    /** Degrees: muzzle up per metre back; view thrown up by the opening, held up by the running jet; shudder of the view. */
    private static final float CLIMB = 120, JOLT = 2.6F, LIFT = 2.4F, RUMBLE = 0.18F;
    /** Share of the gun's movement left when aimed. */
    private static final float AIMED = 0.45F;
    /** Shoulder the gun swings about, view space. */
    private static final float DOWN = 0.3F, AHEAD = 0.2F;

    private static final Matrix4f HAND = new Matrix4f();
    /** The gun that is kicked; how far back it is and how fast; jet 0..1; view: owed up, held up, side; shake 0..1. */
    @Nullable
    private static Item gun;
    private static float back, speed, push, owed, lifted, side, shake, last;
    private static boolean open;

    private NtmExtinguisherKick() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener(NtmExtinguisherKick::frame);
        NeoForge.EVENT_BUS.addListener(NtmExtinguisherKick::rumble);
        // round MineAssault's own listener, which draws the gun and cancels
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, NtmExtinguisherKick::before);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, NtmExtinguisherKick::after);
    }

    /** {@code nozzle} in the world, moved as the gun in the local player's hands is. */
    static Vec3 moved(Vec3 nozzle, Camera camera) {
        Vec3 cam = camera.getPosition();
        Quaternionf turn = camera.rotation();
        Vector3f v = nozzle.subtract(cam).toVector3f().rotate(turn.conjugate(new Quaternionf()));
        return cam.add(new Vec3(HAND.transformPosition(v).rotate(turn)));
    }

    private static float wave(float now, float a, float b, float c) {
        return (Mth.sin(now * a) + 0.7F * Mth.sin(now * b + 1) + 0.5F * Mth.sin(now * c + 2)) / 2.2F;
    }

    private static void frame(RenderFrameEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.isPaused()) {
            return;
        }
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false), now = GunFx.now(pt), dt = Math.clamp(now - last, 0, 0.1F);
        last = now;
        boolean runs = p.getMainHandItem().getItem() instanceof GunItem && NtmExtinguisherFx.sprays(p, now);
        if (runs) {
            gun = p.getMainHandItem().getItem();
        } else if (gun != null && !p.getMainHandItem().is(gun)) {
            gun = null;
            back = speed = push = 0;
        }
        float hold = gun instanceof GunItem g ? NtmImfeClient.hold(p, g.def()) : 0;
        if (runs && !open) {
            speed += SLAM * hold;
            owed += JOLT * hold;
            shake = hold;
        }
        open = runs;
        push += ((runs ? hold : 0) - push) * (1 - (float) Math.exp(-dt / 0.05F));
        shake *= (float) Math.exp(-dt / 0.14F);
        for (float t = dt; t > 0; t -= 0.004F) {
            float step = Math.min(t, 0.004F);
            speed += (STIFF * STIFF * (LEAN * push - back) - 2 * DAMPED * STIFF * speed) * step;
            back += speed * step;
        }

        float arms = Mth.lerp(LocalGun.ads(pt), 1, AIMED), z = back * arms, shudder = (push + 1.5F * shake) * arms;
        HAND.translation(0.0035F * shudder * wave(now, 83, 131, 47), -DOWN + 0.0042F * shudder * wave(now, 97, 61, 149), -AHEAD + z)
                .rotateX((CLIMB * z + 0.5F * shudder * wave(now, 71, 113, 29)) * Mth.DEG_TO_RAD)
                .rotateZ(0.9F * shudder * wave(now, 59, 101, 37) * Mth.DEG_TO_RAD)
                .translate(0, DOWN, AHEAD);

        // the jolt at once, then what the jet holds up; both are given back
        float jolt = owed * (1 - (float) Math.exp(-dt / 0.035F));
        owed -= jolt;
        lifted += jolt;
        float up = jolt, ease = (LIFT * push - lifted) * (1 - (float) Math.exp(-dt / (runs ? 0.6F : 0.3F)));
        lifted += ease;
        up += ease;
        float aside = 0.55F * push * wave(now, 2.3F, 3.9F, 1.1F) - side;
        side += aside;
        if (Math.abs(up) + Math.abs(aside) > 1.0e-4F) {
            float x = Math.clamp(p.getXRot() - up, -90, 90);
            p.xRotO += x - p.getXRot();
            p.yRotO += aside;
            p.setXRot(x);
            p.setYRot(p.getYRot() + aside);
        }
    }

    private static void rumble(ViewportEvent.ComputeCameraAngles event) {
        if (push + shake < 0.01F) {
            return;
        }
        float now = GunFx.now((float) event.getPartialTick());
        event.setPitch(event.getPitch() + RUMBLE * push * wave(now, 67, 109, 41));
        event.setRoll(event.getRoll() + RUMBLE * push * wave(now, 53, 89, 31) + 1.1F * shake * Mth.sin(now * 46));
    }

    private static void before(RenderHandEvent event) {
        if (event.getHand() == InteractionHand.MAIN_HAND) {
            event.getPoseStack().pushPose();
            if (gun != null) {
                event.getPoseStack().mulPose(HAND);
            }
        }
    }

    private static void after(RenderHandEvent event) {
        if (event.getHand() == InteractionHand.MAIN_HAND) {
            event.getPoseStack().popPose();
        }
    }
}
