package com.wf.wfntm.plant.client;

import com.wf.combinedassault.vehicle.entity.ICustomVehicle;
import com.wf.wfntm.WfNtm;
import dev.golem.core.jei.JeiViewer;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.registration.ISubtypeRegistration;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.component.CustomData;

/** Every vehicle is one item of CombinedAssault's: without this JEI takes them all for the same one. Loaded by JEI only. */
@JeiPlugin
public final class VehicleJeiPlugin implements IModPlugin {

    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "vehicles");
    }

    @Override
    public void registerItemSubtypes(ISubtypeRegistration registration) {
        JeiViewer.subtypes(registration, subtypes -> subtypes.interpreter(
                BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("combinedassault", "vehicle_spawn_item")),
                stack -> stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString(ICustomVehicle.TAG_VEHICLE_ID)));
    }
}
