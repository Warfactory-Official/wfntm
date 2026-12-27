package com.wf.wfntm.plant;

import com.hbm.inventory.recipes.loader.DataGenericRecipes;
import com.hbm.inventory.recipes.loader.GenericRecipe;
import com.wf.wfntm.WfNtm;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.Nullable;

/**
 * Recipe types {@code wfntm:vehicle_assembly} and {@code wfntm:aircraft_assembly}: NTM's generic recipe
 * schema, one output = CombinedAssault's spawn item of the vehicle. The plant puts the vehicle itself on its bed.
 */
public final class VehicleRecipes extends DataGenericRecipes<GenericRecipe> {

    public static final VehicleRecipes GROUND = new VehicleRecipes("vehicle_assembly"), AIRCRAFT = new VehicleRecipes("aircraft_assembly");

    private VehicleRecipes(String type) {
        super(WfNtm.MOD_ID, type);
    }

    /** The table's type registers with the mod's content: call at mod construction. */
    static void declare() {
    }

    /** null = output is not a vehicle */
    @Nullable
    public static ResourceLocation vehicle(@Nullable GenericRecipe recipe) {
        if (recipe == null || recipe.outputItem == null || recipe.outputItem.length != 1) {
            return null;
        }
        String id = recipe.outputItem[0].getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag()
                .getString("CombinedAssaultId");
        return id.isEmpty() ? null : ResourceLocation.tryParse(id);
    }
}
