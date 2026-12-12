package com.wf.wfntm.turret.client;

import com.wf.combinedassault.firecontrol.FireControl;
import com.wf.combinedassault.firecontrol.TargetClasses;
import com.wf.wfntm.turret.NtmTurretMenu;
import com.wf.wfntm.turret.NtmTurretMenu.Op;
import com.wf.wfntm.turret.NtmTurrets;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * NTM {@code GUITurretBase} on a CA fire-control station: switch = OFF / on, toggles = CA target classes, whitelist
 * prev / next / add / delete (names on the chip), power bar = vehicle energy, mode button (Greg, HIMARS) = CA modes,
 * kill tally, Fritz tank = spray pod, ammo tooltip over the empty grid. Coordinates = NTM's.
 */
public final class NtmTurretScreen extends AbstractContainerScreen<NtmTurretMenu> {

    private static final Map<String, String> TEXTURES = Map.ofEntries(Map.entry("chekhov", "base"),
            Map.entry("friendly", "friendly"), Map.entry("jeremy", "cannon"), Map.entry("tauon", "tau"),
            Map.entry("richard", "richard"), Map.entry("howard", "howard"), Map.entry("howard_damaged", "howard"),
            Map.entry("maxwell", "maxwell"), Map.entry("fritz", "fritz"), Map.entry("arty", "arty"),
            Map.entry("himars", "himars"), Map.entry("sentry", "sentry"), Map.entry("sentry_damaged", "sentry"));
    private static final int SWITCH_X = 115, SWITCH_Y = 26, SWITCH_SIZE = 18;
    private static final int MODE_X = 151, MODE_Y = 16, MODE_SIZE = 18;
    private static final int TOGGLE_Y = 30, TOGGLE_SIZE = 10;
    private static final int[] TOGGLE_X = {8, 22, 36, 50};
    private static final ResourceLocation[] TOGGLE_CLASS = {TargetClasses.PLAYERS, TargetClasses.PASSIVE,
            TargetClasses.HOSTILE, NtmTurrets.MACHINES};
    private static final String[] TOGGLE_KEY = {"turret.players", "turret.animals", "turret.mobs", "turret.machines"};
    private static final int PREV_X = 7, NEXT_X = 43, LIST_Y = 80, NAME_Y = 98, LIST_SIZE = 18;
    private static final int POWER_X = 152, POWER_Y = 45, POWER_W = 16, POWER_H = 52;
    private static final int TALLY_X = 77, TALLY_Y = 50, TALLY_FULL = 36;
    private static final int TANK_X = 134, TANK_Y = 63, TANK_W = 7, TANK_H = 52;
    private static final int GRID_X = 79, GRID_Y = 62, GRID_SIZE = 54;

    private final ResourceLocation texture;
    private EditBox field;
    private int index;

    public NtmTurretScreen(NtmTurretMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 222;
        inventoryLabelY = imageHeight - 94;
        String path = menu.turret().getDisplayId().getPath();
        texture = ResourceLocation.fromNamespaceAndPath("hbm",
                "textures/gui/weapon/gui_turret_" + TEXTURES.getOrDefault(path, "base") + ".png");
    }

    @Override
    protected void init() {
        super.init();
        field = new EditBox(font, leftPos + 10, topPos + 65, 50, 14, Component.empty());
        field.setBordered(false);
        field.setMaxLength(FireControl.MAX_NAME);
        field.setTextColor(0x00FF00);
        addWidget(field);
    }

    private CompoundTag station() {
        return menu.state().getCompound("Station");
    }

    private static List<String> strings(CompoundTag tag, String key) {
        List<String> out = new ArrayList<>();
        tag.getList(key, Tag.TAG_STRING).forEach(t -> out.add(t.getAsString()));
        return out;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        g.blit(texture, leftPos, topPos, 0, 0, imageWidth, imageHeight);
        hover(g, mouseX, mouseY, PREV_X, LIST_Y, 176, 58);
        hover(g, mouseX, mouseY, NEXT_X, LIST_Y, 194, 58);
        hover(g, mouseX, mouseY, PREV_X, NAME_Y, 176, 76);
        hover(g, mouseX, mouseY, NEXT_X, NAME_Y, 194, 76);
        CompoundTag s = station();
        if (s.isEmpty()) {
            return;
        }
        float capacity = menu.state().getFloat("Capacity");
        int filled = capacity <= 0 ? 0 : (int) (menu.state().getFloat("Energy") / capacity * 53);
        if (filled > 0) {
            g.blit(texture, leftPos + POWER_X, topPos + 97 - filled, 194, 52 - filled, POWER_W, filled);
        }
        if (!FireControl.Mode.OFF.name().equals(s.getString("Mode"))) {
            g.blit(texture, leftPos + SWITCH_X, topPos + SWITCH_Y, 176, 40, SWITCH_SIZE, SWITCH_SIZE);
        }
        List<String> on = strings(s, "Classes");
        for (int i = 0; i < TOGGLE_CLASS.length; i++) {
            if (on.contains(TOGGLE_CLASS[i].toString())) {
                g.blit(texture, leftPos + TOGGLE_X[i], topPos + TOGGLE_Y, 176, i * 10, TOGGLE_SIZE, TOGGLE_SIZE);
            }
        }
        int modeV = modeOverlayV(s);
        if (modeV >= 0) {
            g.blit(texture, leftPos + MODE_X, topPos + MODE_Y, 210, modeV, MODE_SIZE, MODE_SIZE);
        }
        tally(g, menu.state().getInt("Kills"));
        if (menu.state().contains("Tank")) {
            NtmTurretGauge.tank(g, menu.state(), leftPos + TANK_X, topPos + TANK_Y + TANK_H, TANK_W, TANK_H);
        }
    }

    /** NTM stattrak: 36+ = one bar; else groups of five, last group partial. */
    private void tally(GuiGraphics g, int tallies) {
        if (tallies >= TALLY_FULL) {
            g.blit(texture, leftPos + TALLY_X, topPos + TALLY_Y, 176, 120, 63, 6);
            return;
        }
        int steps = (int) Math.ceil(tallies / 5D);
        int m = tallies % 5;
        for (int step = 0; step < steps; step++) {
            if (step < steps - 1 || m == 0) {
                g.blit(texture, leftPos + TALLY_X + 9 * step, topPos + TALLY_Y, 194, 94, 9, 6);
            } else {
                g.blit(texture, leftPos + TALLY_X + 9 * step, topPos + TALLY_Y, 176, 94, m * 2, 6);
            }
        }
    }

    /** NTM mode overlay: Greg cannon 0 / manual 18, HIMARS manual 0; artillery none. */
    private int modeOverlayV(CompoundTag s) {
        String path = menu.turret().getDisplayId().getPath();
        String mode = s.getString("Mode");
        if (path.equals("arty")) {
            return mode.equals(FireControl.Mode.AUTO_DIRECT.name()) ? 0 : mode.equals(FireControl.Mode.QUEUE.name()) ? 18 : -1;
        }
        return path.equals("himars") && mode.equals(FireControl.Mode.QUEUE.name()) ? 0 : -1;
    }

    private boolean hasModeButton() {
        String path = menu.turret().getDisplayId().getPath();
        return path.equals("arty") || path.equals("himars");
    }

    private void hover(GuiGraphics g, int mouseX, int mouseY, int x, int y, int u, int v) {
        if (over(x, y, LIST_SIZE, LIST_SIZE, mouseX, mouseY)) {
            g.blit(texture, leftPos + x, topPos + y, u, v, LIST_SIZE, LIST_SIZE);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, imageWidth / 2 - font.width(title) / 2, 6, 4210752, false);
        g.drawString(font, playerInventoryTitle, 8, inventoryLabelY, 4210752, false);
        List<String> names = strings(station(), "Whitelist");
        index = names.isEmpty() ? 0 : Math.min(index, names.size() - 1);
        String selected = names.isEmpty() ? ChatFormatting.ITALIC + Component.translatable("turret.none").getString()
                : names.get(index);
        String typed = field.getValue();
        if (field.isFocused()) {
            String cursor = System.currentTimeMillis() % 1000 < 500 ? " " : "||";
            int caret = Math.min(field.getCursorPosition(), typed.length());
            typed = typed.substring(0, caret) + cursor + typed.substring(caret);
        }
        g.pose().pushPose();
        g.pose().scale(0.5F, 0.5F, 1F);
        g.drawString(font, selected, 24, 102, 0x00FF00, false);
        g.drawString(font, typed, 24, 138, 0x00FF00, false);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        tooltips(g, mouseX, mouseY);
        renderTooltip(g, mouseX, mouseY);
    }

    private void tooltips(GuiGraphics g, int mouseX, int mouseY) {
        CompoundTag s = station();
        if (s.isEmpty()) {
            return;
        }
        if (menu.state().contains("Tank") && over(TANK_X, TANK_Y, TANK_W, TANK_H, mouseX, mouseY)) {
            g.renderComponentTooltip(font, NtmTurretGauge.tankInfo(menu.state()), mouseX, mouseY);
            return;
        }
        if (menu.getCarried().isEmpty() && over(GRID_X, GRID_Y, GRID_SIZE, GRID_SIZE, mouseX, mouseY)
                && (hoveredSlot == null || !hoveredSlot.hasItem())) {
            NtmTurretGauge.ammo(g, font, NtmTurretAmmo.of(menu.turret().getDisplayId().getPath()), mouseX, mouseY);
            return;
        }
        if (over(POWER_X, POWER_Y, POWER_W, POWER_H, mouseX, mouseY)) {
            g.renderTooltip(font, Component.literal(Math.round(menu.state().getFloat("Energy")) + " / "
                    + Math.round(menu.state().getFloat("Capacity"))), mouseX, mouseY);
            return;
        }
        List<String> on = strings(s, "Classes");
        for (int i = 0; i < TOGGLE_CLASS.length; i++) {
            if (over(TOGGLE_X[i], TOGGLE_Y, TOGGLE_SIZE, TOGGLE_SIZE, mouseX, mouseY)) {
                boolean enabled = on.contains(TOGGLE_CLASS[i].toString());
                g.renderTooltip(font, Component.translatable(TOGGLE_KEY[i], Component.translatable(enabled
                        ? "turret.on" : "turret.off").withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.RED)),
                        mouseX, mouseY);
                return;
            }
        }
        if (hasModeButton() && over(MODE_X, MODE_Y, MODE_SIZE, MODE_SIZE, mouseX, mouseY)) {
            List<Component> lines = new ArrayList<>();
            for (String line : Component.translatable(modeKey(s)).getString().split("\\$", -1)) {
                lines.add(Component.literal(line));
            }
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        }
    }

    private String modeKey(CompoundTag s) {
        String mode = s.getString("Mode");
        if (menu.turret().getDisplayId().getPath().equals("arty")) {
            return mode.equals(FireControl.Mode.AUTO_DIRECT.name()) ? "turret.arty.cannon"
                    : mode.equals(FireControl.Mode.QUEUE.name()) ? "turret.arty.manual" : "turret.arty.artillery";
        }
        return mode.equals(FireControl.Mode.QUEUE.name()) ? "turret.arty.manual_rocket" : "turret.arty.artillery_rocket";
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        CompoundTag s = station();
        boolean overField = field.isMouseOver(x, y);
        field.setFocused(overField);
        if (overField) {
            setFocused(field);
        }
        if (s.isEmpty()) {
            return super.mouseClicked(x, y, button);
        }
        List<String> modes = strings(s, "Modes");
        String mode = s.getString("Mode");
        if (over(SWITCH_X, SWITCH_Y, SWITCH_SIZE, SWITCH_SIZE, x, y)) {
            String to = FireControl.Mode.OFF.name().equals(mode)
                    ? modes.stream().filter(m -> !m.equals(FireControl.Mode.OFF.name())).findFirst().orElseThrow()
                    : FireControl.Mode.OFF.name();
            return send(Op.MODE, FireControl.Mode.valueOf(to).ordinal(), "");
        }
        for (int i = 0; i < TOGGLE_X.length; i++) {
            if (over(TOGGLE_X[i], TOGGLE_Y, TOGGLE_SIZE, TOGGLE_SIZE, x, y)) {
                return send(Op.CLASS, 0, TOGGLE_CLASS[i].toString());
            }
        }
        List<String> names = strings(s, "Whitelist");
        if (!names.isEmpty() && over(PREV_X, LIST_Y, LIST_SIZE, LIST_SIZE, x, y)) {
            index = Math.floorMod(index - 1, names.size());
            return click();
        }
        if (!names.isEmpty() && over(NEXT_X, LIST_Y, LIST_SIZE, LIST_SIZE, x, y)) {
            index = (index + 1) % names.size();
            return click();
        }
        if (over(PREV_X, NAME_Y, LIST_SIZE, LIST_SIZE, x, y)) {
            String name = field.getValue().strip();
            field.setValue("");
            return name.isEmpty() ? click() : send(Op.WHITELIST_ADD, 0, name);
        }
        if (over(NEXT_X, NAME_Y, LIST_SIZE, LIST_SIZE, x, y)) {
            return names.isEmpty() ? click() : send(Op.WHITELIST_REMOVE, index, "");
        }
        if (hasModeButton() && over(MODE_X, MODE_Y, MODE_SIZE, MODE_SIZE, x, y)) {
            List<String> live = modes.stream().filter(m -> !m.equals(FireControl.Mode.OFF.name())).toList();
            String next = live.get((live.indexOf(mode) + 1) % live.size());
            return send(Op.MODE, FireControl.Mode.valueOf(next).ordinal(), "");
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (field.isFocused() && key != 256) {
            return field.keyPressed(key, scan, modifiers) || field.canConsumeInput();
        }
        return super.keyPressed(key, scan, modifiers);
    }

    private boolean send(Op op, int value, String text) {
        menu.send(op, value, text);
        return click();
    }

    private static boolean click() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        return true;
    }

    /** NTM hit test: {@code left <= x < left + w, top < y <= top + h}. */
    private boolean over(int x, int y, int w, int h, double mouseX, double mouseY) {
        return mouseX >= leftPos + x && mouseX < leftPos + x + w && mouseY > topPos + y && mouseY <= topPos + y + h;
    }
}
