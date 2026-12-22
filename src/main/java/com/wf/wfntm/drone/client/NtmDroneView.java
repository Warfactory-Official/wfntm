package com.wf.wfntm.drone.client;

import com.hbm.entity.item.EntityDroneBase;
import com.wf.wfntm.drone.NtmPilotable;
import com.wf.wflib.cam.api.CameraMode;
import com.wf.wflib.cam.api.client.ScreenSensor;
import com.wf.wflib.cam.api.client.DroneCamHud;
import com.wf.wflib.pda.api.client.PdaClient;
import com.wf.wflib.stream.api.client.DetachedView;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;

/** The remote pilot's view from an NTM drone, as WFLib's {@code DronePilotView} does for its own. */
public final class NtmDroneView {
    /** Entity id flown last tick, 0 = none. */
    private static int piloted;

    private NtmDroneView() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(NtmDroneView::onTick);
        NeoForge.EVENT_BUS.addListener(NtmDroneView::onCameraAngles);
    }

    private static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Entity host = DetachedView.host();
        if (host instanceof EntityDroneBase drone) {
            if (mc.getCameraEntity() != drone) {
                mc.setCameraEntity(drone);
            }
            piloted = drone.getId();
            float link = ((NtmPilotable) drone).wfntm$link();
            DroneCamHud.pilot(link, mc.options.keyShift, false);
            ScreenSensor.set(CameraMode.OPTICAL, link);
        } else if (piloted != 0) {
            int left = piloted;
            piloted = 0;
            ScreenSensor.set(null, 1.0f);
            if (mc.player != null) {
                mc.setCameraEntity(mc.player);
                PdaClient.watch(left);
            }
        }
    }

    private static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (piloted != 0 && mc.player != null && mc.getCameraEntity() != null
                && mc.getCameraEntity().getId() == piloted) {
            float partialTick = (float) event.getPartialTick();
            event.setYaw(mc.player.getViewYRot(partialTick));
            event.setPitch(mc.player.getViewXRot(partialTick));
        }
    }
}
