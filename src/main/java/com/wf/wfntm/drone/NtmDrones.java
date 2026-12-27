package com.wf.wfntm.drone;

import com.hbm.entity.item.EntityDeliveryDrone;
import com.hbm.entity.item.EntityDroneBase;
import com.hbm.entity.item.EntityRequestDrone;
import com.hbm.items.ModEntityItems;
import com.hbm.items.tool.ItemDrone.EnumDroneType;
import com.wf.combinedassault.pack.CommonAssetsManager;
import com.wf.combinedassault.vehicle.VehicleContent;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.mixin.DeliveryDroneAccessor;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.List;

/**
 * NTM's transport, express and logistics drones are CombinedAssault vehicles ({@link NtmDroneVehicle}, pack
 * {@code wfntm_drones}). Any NTM drone that comes into a level, new or from a save, is swapped for one.
 */
public final class NtmDrones {
    private static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, WfNtm.MOD_ID);
    // registry name = vehicle id
    public static final DeferredHolder<EntityType<?>, EntityType<NtmDroneVehicle>> PATROL =
            VehicleContent.registerVehicle(ENTITIES, "drone_patrol", NtmDroneVehicle::new, false);
    public static final DeferredHolder<EntityType<?>, EntityType<NtmDroneVehicle>> EXPRESS =
            VehicleContent.registerVehicle(ENTITIES, "drone_express", NtmDroneVehicle::new, false);
    public static final DeferredHolder<EntityType<?>, EntityType<NtmDroneVehicle>> REQUEST =
            VehicleContent.registerVehicle(ENTITIES, "drone_request", NtmDroneVehicle::new, false);

    /** From a loading chunk, where nothing may be added: joins at the end of the tick. */
    private static final List<NtmDroneVehicle> LOADED = new ArrayList<>();

    private NtmDrones() {
    }

    public static void init(IEventBus modBus) {
        ENTITIES.register(modBus);
        NeoForge.EVENT_BUS.addListener(NtmDrones::onJoin);
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> {
            List<NtmDroneVehicle> now = List.copyOf(LOADED);
            LOADED.clear();
            now.forEach(vehicle -> vehicle.level().addFreshEntity(vehicle));
        });
    }

    private static void onJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof EntityDroneBase drone)) {
            return;
        }
        NtmDroneVehicle vehicle = vehicle(level, drone);
        if (vehicle == null) {
            return;
        }
        event.setCanceled(true);
        if (event.loadedFromDisk()) {
            LOADED.add(vehicle);
        } else {
            level.addFreshEntity(vehicle);
        }
    }

    /** Null: the vehicle pack is not loaded, NTM's drone stays as it is. */
    private static NtmDroneVehicle vehicle(ServerLevel level, EntityDroneBase drone) {
        var type = drone instanceof EntityRequestDrone ? REQUEST
                : ((EntityDeliveryDrone) drone).isExpress() ? EXPRESS : PATROL;
        AbstractVehicle made = CommonAssetsManager.vehicleDataManager().getVehicleData(type.getId())
                .map(data -> data.construct(level, drone.position(), 0, drone.getYRot())).orElse(null);
        if (!(made instanceof NtmDroneVehicle vehicle)) {
            return null;
        }
        vehicle.setDisplayId(type.getId());
        vehicle.setUUID(drone.getUUID()); // PDA links go by it
        vehicle.adopt(drone);
        return vehicle;
    }

    /** The NTM item a drone packs up into, which is what docks take. */
    public static ItemStack item(NtmDroneVehicle vehicle) {
        if (!(vehicle.brain() instanceof EntityDeliveryDrone drone)) {
            return ModEntityItems.drone.stack(EnumDroneType.REQUEST);
        }
        boolean chunks = ((DeliveryDroneAccessor) drone).wfntm$chunkLoading();
        return ModEntityItems.drone.stack(drone.isExpress()
                ? chunks ? EnumDroneType.PATROL_EXPRESS_CHUNKLOADING : EnumDroneType.PATROL_EXPRESS
                : chunks ? EnumDroneType.PATROL_CHUNKLOADING : EnumDroneType.PATROL);
    }
}
