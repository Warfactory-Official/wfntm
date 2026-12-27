package com.wf.wfntm.plant.client;

import com.hbm.inventory.gui.GUIScreenRecipeSelector;
import com.hbm.inventory.gui.GuiUtil;
import com.hbm.inventory.gui.IUpgradeInfoProviderSource;
import com.hbm.inventory.RecipesCommon.AStack;
import com.hbm.inventory.recipes.loader.GenericRecipe;
import com.hbm.items.ModItems;
import com.hbm.items.machine.ItemBlueprints;
import com.hbm.tileentity.IUpgradeInfoProvider;
import com.hbm.util.BobMathUtil;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.plant.VehiclePlant;
import com.wf.wfntm.plant.VehiclePlantMenu;
import com.wf.wfntm.plant.VehiclePlantTile;
import dev.golem.core.gui.CompatContainerScreen;
import dev.golem.core.gui.GuiDraw;
import dev.golem.core.gui.MouseInput;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.IntStream;

/** Laid out like NTM's assembly machine and missile assembly station; textures: tools/vehicle_plant_gui.py. */
public abstract class VehiclePlantScreen extends CompatContainerScreen<VehiclePlantMenu> implements IUpgradeInfoProviderSource {

    private static final int SHEET = 272;
    private static final int GREEN = 0xFF00FF00;
    private static final int ORANGE = 0xFFFF8000;
    private static final int RED = 0xFFFF0000;
    /** The monitor's text. */
    private static final int MONITOR = 48;

    private final ResourceLocation texture;
    /** Names of the lamps, left to right as in {@link PlantRenderer#stages}. */
    private final List<String> lamps;
    private final VehiclePlantView view = new VehiclePlantView();

    private VehiclePlantScreen(VehiclePlantMenu menu, Inventory inventory, Component title, String... lamps) {
        super(menu, inventory, title, 256, 256);
        texture = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "textures/gui/" + menu.plant.kind().id + ".png");
        this.lamps = List.of(lamps);
    }

    public static VehiclePlantScreen of(VehiclePlantMenu menu, Inventory inventory, Component title) {
        return menu.plant.kind() == VehiclePlant.Kind.GROUND ? new Ground(menu, inventory, title) : new Aircraft(menu, inventory, title);
    }

    /** Classes of their own: recipe viewers tell click areas apart by them. */
    static final class Ground extends VehiclePlantScreen {
        private Ground(VehiclePlantMenu menu, Inventory inventory, Component title) {
            super(menu, inventory, title, "chassis", "running", "engine", "interior", "body", "opening", "armament", "paint");
        }
    }

    static final class Aircraft extends VehiclePlantScreen {
        private Aircraft(VehiclePlantMenu menu, Inventory inventory, Component title) {
            super(menu, inventory, title, "airframe", "gear", "interior", "wings", "engines", "opening", "armament", "paint");
        }
    }

    @Override
    protected void extractLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        GuiDraw.text(graphics, font, title, 110 - font.width(title) / 2, 6, 0xFF404040, false);
        GuiDraw.text(graphics, font, playerInventoryTitle, 48, imageHeight - 96 + 2, 0xFF404040, false);
        State state = state();
        Component text = state == State.WORKING ? Component.literal(timeLeft()) : state.text();
        float scale = Math.min(1, (float) MONITOR / font.width(text));
        graphics.pose().pushPose();
        graphics.pose().translate(34, 109.5F, 0);
        graphics.pose().scale(scale, scale, 1);
        graphics.pose().translate(-font.width(text) / 2F, -font.lineHeight / 2F, 0);
        GuiDraw.text(graphics, font, text, 0, 0, state.colour, false);
        graphics.pose().popPose();
    }

    private enum State {
        IDLE(ORANGE), BLOCKED(ORANGE), WORKING(GREEN), POWER(RED), PARTS(RED);

        final int colour;

        State(int colour) {
            this.colour = colour;
        }

        Component text() {
            return Component.translatable("gui.wfntm.vehicle_plant." + name().toLowerCase(Locale.ROOT));
        }
    }

    private State state() {
        VehiclePlantTile plant = menu.plant;
        GenericRecipe recipe = plant.module.getRecipe();
        return recipe == null ? State.IDLE : plant.blocked ? State.BLOCKED : plant.module.didProcess ? State.WORKING
                : IntStream.range(0, inputs().length).anyMatch(i -> held(i) < inputs()[i].stacksize) ? State.PARTS : State.POWER;
    }

    private AStack[] inputs() {
        GenericRecipe recipe = menu.plant.module.getRecipe();
        return recipe == null || recipe.inputItem == null ? new AStack[0] : recipe.inputItem;
    }

    private int held(int input) {
        return menu.slots.get(4 + input).getItem().getCount();
    }

    private String timeLeft() {
        VehiclePlantTile plant = menu.plant;
        int seconds = (int) Math.ceil((1 - plant.module.progress) * plant.module.getRecipe().duration / plant.rate().speed() / 20);
        return "%d:%02d".formatted(seconds / 60, seconds % 60);
    }

    @Override
    public void extractBackground(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        blit(graphics, 0, 0, 0, 0, 256, 151);
        blit(graphics, 40, 154, 40, 154, 176, 102);
        VehiclePlantTile plant = menu.plant;
        GenericRecipe recipe = plant.module.getRecipe();
        int charge = (int) (plant.power * 61 / Math.max(1, plant.maxPower));
        blit(graphics, 232, 79 - charge, 0, 215 - charge, 16, charge);
        blit(graphics, 62, 126, 0, 256, (int) Math.ceil(150 * plant.module.progress), 16);
        GuiDraw.item(graphics, recipe == null ? new ItemStack(ModItems.template_folder.get()) : recipe.getIcon(), leftPos + 8, topPos + 126);
        if (recipe == null) {
            return;
        }
        // NTM's: a recipe is set, there is power for it
        boolean working = plant.module.didProcess;
        blit(graphics, 51, 121, working ? 21 : 18, 198, 3, 6);
        if (working || plant.power >= recipe.power * plant.rate().power()) {
            blit(graphics, 56, 121, working ? 21 : 18, 198, 3, 6);
        }
        for (int i = 0; i < inputs().length; i++) {
            int x = 8 + i % 3 * 18, y = 18 + i / 3 * 18;
            blit(graphics, x - 1, y - 1, 18, held(i) < inputs()[i].stacksize ? 154 : 172, 18, 18);
            if (held(i) == 0) {
                GuiDraw.item(graphics, inputs()[i].getCyclingDisplayStack(), leftPos + x, topPos + y);
                GuiDraw.blit(graphics, texture, leftPos + x, topPos + y, x, y, 16, 16, 256, SHEET, 0x80FFFFFF);
            }
        }
        List<float[]> stages = minecraft.getBlockEntityRenderDispatcher().getRenderer(plant) instanceof PlantRenderer renderer
                ? renderer.stages(plant) : List.of();
        for (int i = 0; i < lamps.size(); i++) {
            // still to do; the one at work blinks; its vehicle has none: unlit
            float[] window = stages.isEmpty() ? null : stages.get(i);
            double progress = plant.module.progress;
            boolean done = window != null && (progress >= window[1] || progress > window[0] && Util.getMillis() / 500 % 2 == 0);
            if (window != null || stages.isEmpty()) {
                blit(graphics, 74 + 18 * i, 89, done ? 18 : 24, 190, 6, 8);
            }
        }
        view.draw(graphics, plant, leftPos + 82, topPos + 18, 130, 64, partial);
    }

    private void blit(GuiGraphics graphics, int x, int y, int u, int v, int width, int height) {
        GuiDraw.blit(graphics, texture, leftPos + x, topPos + y, u, v, width, height, 256, SHEET);
    }

    @Override
    protected boolean mouseClicked(MouseInput event, boolean doubleClick) {
        if (!isHovering(8, 126, 16, 16, event.x(), event.y())) {
            return false;
        }
        GUIScreenRecipeSelector.openSelector(menu.plant.kind().recipes, menu.plant.getBlockPos(), menu.plant.module.recipe, 0,
                ItemBlueprints.grabPool(menu.plant.getItem(1)), this);
        return true;
    }

    /** What a build takes of the part in input {@code i} and what is there of it. */
    private Component count(int i) {
        int needed = inputs()[i].stacksize;
        return Component.literal(held(i) + " / " + needed).withStyle(held(i) < needed ? ChatFormatting.RED : ChatFormatting.GREEN);
    }

    /** Input the pointer is on, -1 = none the recipe uses. */
    private int hoveredInput() {
        int input = hoveredSlot == null ? -1 : menu.slots.indexOf(hoveredSlot) - 4;
        return input >= 0 && input < inputs().length ? input : -1;
    }

    @Override
    protected List<Component> getTooltipFromContainerItem(ItemStack stack) {
        List<Component> lines = new ArrayList<>(super.getTooltipFromContainerItem(stack));
        if (hoveredInput() >= 0) {
            lines.add(1, count(hoveredInput()));
        }
        return lines;
    }

    @Override
    protected void extractOwnTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        VehiclePlantTile plant = menu.plant;
        GenericRecipe recipe = plant.module.getRecipe();
        List<Component> lines = List.of();
        if (isHovering(232, 18, 16, 61, mouseX, mouseY)) {
            lines = GuiUtil.energyTooltip(plant.power, plant.maxPower);
        } else if (isHovering(8, 126, 16, 16, mouseX, mouseY)) {
            lines = recipe != null ? recipe.print() : List.of(Component.translatable("gui.recipe.setRecipe").withStyle(ChatFormatting.YELLOW));
        } else if (recipe != null && isHovering(7, 100, 54, 18, mouseX, mouseY)) {
            Component use = Component.translatable("gui.wfntm.vehicle_plant.use",
                    BobMathUtil.getShortNumber((long) (recipe.power * plant.rate().power())) + "HE/t");
            lines = List.of(Component.translatable("gui.wfntm.vehicle_plant.time", timeLeft()), use);
        } else if (isHovering(70, 88, 142, 29, mouseX, mouseY)) { // isHovering adds a pixel on each side: 69 to 212, eight lamps
            lines = List.of(Component.translatable("gui.wfntm.vehicle_plant.stage."
                    + lamps.get((mouseX - leftPos - 69) / 18)));
        } else if (recipe != null && isHovering(82, 18, 130, 64, mouseX, mouseY)) {
            lines = List.of(recipe.getIcon().getHoverName());
        } else if (hoveredInput() >= 0 && held(hoveredInput()) == 0 && menu.getCarried().isEmpty()) {
            lines = List.of(inputs()[hoveredInput()].getCyclingDisplayStack().getHoverName(), count(hoveredInput()));
        }
        if (!lines.isEmpty()) {
            GuiDraw.tooltip(graphics, font, lines, Optional.empty(), mouseX, mouseY);
        }
    }

    @Override
    public IUpgradeInfoProvider getUpgradeInfoProvider() {
        return menu.plant;
    }
}
