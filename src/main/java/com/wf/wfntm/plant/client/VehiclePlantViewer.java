package com.wf.wfntm.plant.client;

import com.hbm.handler.jei.JEIGenericRecipeHandler;
import com.hbm.inventory.recipes.loader.GenericRecipe;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.plant.VehiclePlant;
import dev.golem.core.viewer.ViewerPlugin;
import dev.golem.core.viewer.ViewerPlugins;
import dev.golem.core.viewer.ViewerType;
import net.minecraft.world.item.ItemStack;

/** One plant's page in JEI, REI and EMI: NTM's own for machines of its recipe engine. */
public final class VehiclePlantViewer implements ViewerPlugin {

    private final VehiclePlant.Kind kind;
    private final Class<? extends VehiclePlantScreen> screen;
    private final ViewerType<GenericRecipe> type;
    private JEIGenericRecipeHandler page;

    private VehiclePlantViewer(VehiclePlant.Kind kind, String type, Class<? extends VehiclePlantScreen> screen) {
        this.kind = kind;
        this.screen = screen;
        this.type = ViewerType.create(WfNtm.MOD_ID, type, GenericRecipe.class);
    }

    public static void init() {
        ViewerPlugins.register(new VehiclePlantViewer(VehiclePlant.Kind.GROUND, "vehicle_assembly", VehiclePlantScreen.Ground.class));
        ViewerPlugins.register(new VehiclePlantViewer(VehiclePlant.Kind.AIRCRAFT, "aircraft_assembly", VehiclePlantScreen.Aircraft.class));
    }

    @Override
    public void categories(Categories viewer) {
        ItemStack plant = new ItemStack(kind.block().get());
        page = new JEIGenericRecipeHandler(type, plant.getHoverName(), kind.recipes, plant)
                .extras(JEIGenericRecipeHandler.Extras.POWER);
        viewer.add(page);
    }

    @Override
    public void recipes(Recipes viewer) {
        viewer.add(type, page.buildRecipes());
    }

    @Override
    public void stations(Stations viewer) {
        viewer.add(type, new ItemStack(kind.block().get()));
    }

    /** The progress bar. */
    @Override
    public void clickAreas(ClickAreas viewer) {
        viewer.add(screen, 62, 126, 150, 16, type);
    }
}
