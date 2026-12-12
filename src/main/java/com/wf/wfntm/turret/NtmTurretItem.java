package com.wf.wfntm.turret;

import com.wf.combinedassault.vehicle.item.VehicleSpawnItem;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.turret.client.NtmTurretItemRenderer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Consumer;

import static com.wf.combinedassault.vehicle.entity.ICustomVehicle.TAG_VEHICLE_ID;

/** Spawn item of {@link NtmTurret#IDS}: NTM {@code hbm:turret_<id>} item model in place of CA's slot icon. */
public class NtmTurretItem extends VehicleSpawnItem {

    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(WfNtm.MOD_ID);
    public static final DeferredItem<NtmTurretItem> TURRET = ITEMS.register("turret",
            () -> new NtmTurretItem(new Item.Properties().durability(1)));

    static {
        NtmTurret.IDS.forEach(id -> VehicleSpawnItem.register(NtmTurrets.rl(id), TURRET));
    }

    public NtmTurretItem(Properties properties) {
        super(properties);
    }

    static void register(IEventBus modBus) {
        ITEMS.register(modBus);
    }

    /** NTM turret item of {@code stack}'s vehicle. */
    public static ItemStack ntm(ItemStack stack) {
        ResourceLocation id = ResourceLocation.parse(stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().getString(TAG_VEHICLE_ID));
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("hbm", "turret_" + id.getPath())));
    }

    @Override
    @SuppressWarnings("removal")
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(new IClientItemExtensions() {

            @Override
            public NtmTurretItemRenderer getCustomRenderer() {
                return NtmTurretItemRenderer.get();
            }
        });
    }
}
