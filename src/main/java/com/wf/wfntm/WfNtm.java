package com.wf.wfntm;

import com.wf.wfntm.ammo.NtmAmmo;
import com.wf.wfntm.armor.NtmArmour;
import com.wf.wfntm.armor.NtmModules;
import com.wf.wfntm.armor.NtmSuitFeatures;
import com.wf.wfntm.colony.NtmGlyphids;
import com.wf.wfntm.convert.NtmConversions;
import com.wf.wfntm.damage.NtmDamage;
import com.wf.wfntm.demolition.NtmDetonators;
import com.wf.wfntm.emp.NtmEmp;
import com.wf.wfntm.explosion.NtmBlasts;
import com.wf.wfntm.gun.NtmCells;
import com.wf.wfntm.hazard.NtmRadiation;
import com.wf.wfntm.hazard.NtmRespiration;
import com.wf.wfntm.mine.NtmMines;
import com.wf.wfntm.missile.NtmAirDefence;
import com.wf.wfntm.missile.NtmMissiles;
import com.wf.wfntm.missile.client.CustomMissileLook;
import com.wf.wfntm.player.NtmPlayerHooks;
import com.wf.wfntm.player.client.NtmPlayerClientHooks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;

@Mod(WfNtm.MOD_ID)
public final class WfNtm {

    public static final String MOD_ID = "wfntm";

    public WfNtm(IEventBus modBus) {
        NtmEmp.init();
        NtmMissiles.init();
        NtmAirDefence.init();
        NtmBlasts.init();
        com.wf.wfntm.volatility.NtmVolatile.init();
        com.wf.wfntm.balefire.NtmBalefire.init(modBus);
        com.wf.wfntm.ammo.NtmProjectileHits.init();
        NtmRadiation.init();
        NtmRespiration.init();
        NtmDamage.init();
        NtmGlyphids.init();
        NtmMines.init();
        NtmDetonators.init();
        NtmPlayerHooks.init();
        NtmCells.init();
        com.wf.wfntm.fire.NtmFire.init();
        com.wf.wfntm.gun.NtmFlamers.init(modBus);
        com.wf.wfntm.gun.NtmExtinguisher.init(modBus);
        com.wf.wfntm.gun.NtmGrapple.init(modBus);
        com.wf.wfntm.player.NtmFlight.init();
        com.wf.wfntm.gun.NtmGluon.init();
        com.wf.wfntm.gun.NtmTau.init(modBus);
        com.wf.wfntm.gun.NtmImfe.init(modBus);
        com.wf.wfntm.gun.NtmTesla.init();
        com.wf.wfntm.gun.NtmBlastDamage.init();
        com.wf.wfntm.gun.NtmBayonet.init();
        com.wf.wfntm.gun.NtmVehicleHits.init();
        NtmConversions.init();
        com.wf.wfntm.grenade.NtmGrenades.init();
        NtmConversions.register(com.wf.wfntm.gun.NtmGuns::convert); // before the armour: that one matches any item by name
        NtmArmour.init(modBus);
        NtmAmmo.init(modBus);
        NtmSuitFeatures.init();
        NtmModules.init();
        com.wf.wfntm.spray.NtmSprays.init();
        com.wf.wfntm.satellite.NtmPdaSatellites.init();
        com.wf.wfntm.radar.NtmPdaRadar.init();
        com.wf.wfntm.radar.NtmRadarVehicles.init();
        com.wf.wfntm.drone.NtmDrones.init(modBus);
        com.wf.wfntm.strike.NtmPdaStrikes.init(modBus);
        if (net.neoforged.neoforge.gametest.GameTestHooks.isGametestEnabled()) {
            com.wf.wfntm.satellite.NtmPdaSatelliteGameTests.register();
        }
        com.wf.wfntm.turret.NtmTurrets.init(modBus);
        com.wf.wfntm.turret.NtmTurretConversion.init();
        com.wf.wfntm.plant.VehiclePlant.init(modBus);
        if (com.wf.wfntm.empyrean.NtmCoverage.EMPYREAN) {
            com.wf.wfntm.empyrean.EmpyreanCompat.init(modBus);
        }
        if (FMLEnvironment.dist == Dist.CLIENT) {
            CustomMissileLook.init();
            modBus.addListener(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent.class,
                    event -> event.enqueueWork(com.wf.wfntm.strike.client.StrikeApp::register));
            com.wf.wfntm.grenade.client.NtmGrenadeTooltip.init();
            com.wf.wfntm.grenade.client.NtmDynamiteClient.init(modBus);
            com.wf.wfntm.ammo.client.NtmAmmoClient.init(modBus);
            com.wf.wfntm.balefire.client.NtmBalefireClient.init(modBus);
            com.wf.wfntm.drone.client.NtmDroneJets.init(modBus);
            com.wf.wfntm.gun.client.NtmGunDump.init();
            com.wf.wfntm.gun.client.NtmGluonClient.init();
            com.wf.wfntm.gun.client.NtmImfeClient.init();
            NtmPlayerClientHooks.init();
            com.wf.wfntm.armor.client.NtmSuitHud.init(modBus);
            com.wf.wfntm.spray.client.NtmSprayLooks.init();
            com.wf.wfntm.gun.NtmExtinguisher.initClient();
            com.wf.wfntm.gun.client.NtmGrappleClient.init();
            com.wf.wfntm.turret.client.NtmBeams.init();
            com.wf.wfntm.plant.client.VehiclePlantRenderer.init(modBus);
            com.wf.wfntm.plant.client.VehiclePlantViewer.init();
            modBus.addListener(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent.class, event -> {
                event.register(com.wf.wfntm.turret.NtmTurretMenu.TYPE.get(), com.wf.wfntm.turret.client.NtmTurretScreen::new);
                event.register(com.wf.wfntm.turret.NtmTurretMenu.FILTER.get(),
                        com.wf.wfntm.turret.client.NtmMobFilterScreen::new);
                event.register(com.wf.wfntm.plant.VehiclePlant.MENU.get(), com.wf.wfntm.plant.client.VehiclePlantScreen::of);
            });
        }
    }
}
