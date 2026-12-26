package com.wf.wfntm.grenade.client;

import com.wf.mineassault.grenade.client.GrenadeClient;
import com.wf.mineassault.grenade.client.LiveGrenadeView;
import com.wf.mineassault.grenade.client.LocalGrenade;
import com.wf.wflib.platform.event.RenderPasses;
import com.wf.wflib.platform.world.Levels;
import com.wf.wfntm.grenade.NtmGrenades;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** The lighter and the burning wick of dynamite in hand. */
public final class NtmDynamiteClient implements LiveGrenadeView {
    /** Off fist relative to the wick's foot, and the lighter's case relative to that fist; view space metres. */
    private static final Vector3fc UNDER_WICK = new Vector3f(-0.046F, -0.105F, 0);
    private static final Vector3fc IN_FIST = new Vector3f(0.006F, 0.045F, 0.032F);
    private static final Vec3 UP = new Vec3(0, 1, 0);

    private NtmDynamiteClient() {
    }

    public static void init(IEventBus modBus) {
        WickFx.register(modBus);
        LiveGrenadeView.register(NtmGrenades.STICK, new NtmDynamiteClient());
        NeoForge.EVENT_BUS.addListener(NtmDynamiteClient::onRenderLevel);
    }

    @Override
    public Vector3fc offHand(Vector3fc pinch) {
        return UNDER_WICK;
    }

    @Override
    public void draw(Frame f) {
        if (f.mode() != LocalGrenade.Mode.IDLE && f.sincePull() < Lighter.GONE) {
            Lighter.draw(f.view(), new Vector3f(f.offHand()).add(IN_FIST), f.sincePull(), f.light(), f.buffers());
        }
        if ((f.mode() == LocalGrenade.Mode.HOLD || f.mode() == LocalGrenade.Mode.COOKING) && WickFx.ready()) {
            // low on the wick: its tip leaves the frame when the stick is wound back
            Vector3f tip = f.turn().transform(new Vector3f(0, 0.022F, 0)).add(f.pin());
            WickFx.burning(f.buffers(), new Matrix4f(f.view()), tip, new Quaternionf(), new Vector3f(0, 1, 0), 0.022F,
                    (f.player().tickCount + f.partialTick()) / 20F, 0.6F);
        }
    }

    /** Other players' hands. */
    private static void onRenderLevel(RenderLevelStageEvent e) {
        RenderPasses.Level pass = RenderPasses.afterParticles(e);
        Minecraft mc = Minecraft.getInstance();
        if (pass == null || mc.level == null || !WickFx.ready()) {
            return;
        }
        float pt = pass.partialTick();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        for (Player p : mc.level.players()) {
            long pulled = GrenadeClient.pulledAt(p);
            if (pulled < 0 || !NtmGrenades.isStick(p.getMainHandItem())
                    || Levels.time(mc.level) - pulled < NtmGrenades.LIGHT_TICKS) {
                continue;
            }
            Vec3 look = p.getViewVector(pt);
            Vec3 at = p.getEyePosition(pt).add(look.scale(0.35)).add(look.cross(UP).normalize().scale(0.35))
                    .add(0, -0.3, 0).subtract(pass.camera());
            WickFx.burning(buffers, pass.pose(), at.toVector3f(), pass.facing(), new Vector3f(0, 1, 0), 0.08F,
                    (p.tickCount + pt) / 20F, 0.6F);
        }
        WickFx.end(buffers);
    }
}
