package com.wf.wfntm.turret.client;

import com.wf.wfntm.turret.NtmTurretMenu;
import com.wf.wfntm.turret.NtmTurretMenu.Op;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** NTM {@code GUITurretMobFilter} (242 x 124) on the station's CA mob filter. Coordinates = NTM's. */
public final class NtmMobFilterScreen extends AbstractContainerScreen<NtmTurretMenu> {

    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath("hbm",
            "textures/gui/gui_turret_mob_filter.png");
    private static final int ROWS = 8, ROW_H = 10, LIST_W = 86, LIST_H = 83, MOBS_X = 6, FILTER_X = 132, LIST_Y = 31;
    private static final float TEXT_SCALE = 0.7F;
    private static final long DOUBLE_CLICK_MS = 250L;

    private final List<String> mobs = new ArrayList<>();
    private final List<String> shown = new ArrayList<>();
    private EditBox search;
    private int mobScroll, filterScroll;
    private int mobSelected = -1, filterSelected = -1;
    private long lastClick;
    private int lastList = -1, lastRow = -1;

    public NtmMobFilterScreen(NtmTurretMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 242;
        imageHeight = 124;
        for (ResourceLocation id : BuiltInRegistries.ENTITY_TYPE.keySet()) {
            if (NtmTurretMenu.filterable(id)) {
                mobs.add(id.toString());
            }
        }
        mobs.sort(String::compareTo);
        shown.addAll(mobs);
    }

    @Override
    protected void init() {
        super.init();
        search = new EditBox(font, leftPos + 8, topPos + 14, 84, 14, Component.empty());
        search.setBordered(false);
        search.setTextColor(-1);
        search.setMaxLength(20);
        search.setResponder(this::filterMobs);
        addRenderableWidget(search);
        setInitialFocus(search);
    }

    private CompoundTag station() {
        return menu.state().getCompound("Station");
    }

    private List<String> filter() {
        List<String> out = new ArrayList<>();
        station().getList("Filter", Tag.TAG_STRING).forEach(t -> out.add(t.getAsString()));
        return out;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        g.blit(TEXTURE, leftPos, topPos, 0, 0, imageWidth, imageHeight);
        list(g, shown, mobScroll, mobSelected, MOBS_X);
        list(g, filter(), filterScroll, filterSelected, FILTER_X);
        g.blit(TEXTURE, leftPos + 227, topPos + 5, station().getBoolean("Blacklist") ? 0 : 10, 124, 10, 12);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    private void list(GuiGraphics g, List<String> values, int scroll, int selected, int x) {
        int first = Math.min(scroll, Math.max(0, values.size() - ROWS));
        int max = (int) (84 / TEXT_SCALE) - 2;
        for (int row = 0; row < ROWS && first + row < values.size(); row++) {
            int index = first + row;
            String name = font.plainSubstrByWidth(name(values.get(index)), max);
            g.pose().pushPose();
            g.pose().translate(leftPos + x + 2, topPos + LIST_Y + row * ROW_H + 1, 0);
            g.pose().scale(TEXT_SCALE, TEXT_SCALE, 1F);
            g.drawString(font, name, 0, 0, index == selected ? 0xFFFFFFFF : 0xFFE0E0E0, false);
            g.pose().popPose();
        }
    }

    private static String name(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) {
            return id;
        }
        String name = Component.translatable(BuiltInRegistries.ENTITY_TYPE.get(rl).getDescriptionId()).getString();
        return name.isEmpty() ? id : name;
    }

    private void filterMobs(String value) {
        String v = value.toLowerCase(Locale.ROOT);
        shown.clear();
        for (String id : mobs) {
            if (id.toLowerCase(Locale.ROOT).contains(v) || name(id).toLowerCase(Locale.ROOT).contains(v)) {
                shown.add(id);
            }
        }
        mobSelected = -1;
        mobScroll = 0;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        List<String> filter = filter();
        boolean addTwice = pick(x, y, shown, 0, MOBS_X);
        boolean removeTwice = pick(x, y, filter, 1, FILTER_X);
        if (over(x, y, 227, 5, 10, 12)) {
            return send(Op.BLACKLIST, station().getBoolean("Blacklist") ? 0 : 1, "");
        }
        if (over(x, y, 112, 31, 18, 18) || addTwice) {
            return mobSelected < 0 || mobSelected >= shown.size() ? click() : send(Op.FILTER_ADD, 0, shown.get(mobSelected));
        }
        if (over(x, y, 112, 52, 18, 18) || removeTwice) {
            if (filterSelected < 0 || filterSelected >= filter.size()) {
                return click();
            }
            String id = filter.get(filterSelected);
            filterSelected = filter.size() > 1 ? 0 : -1;
            filterScroll = 0;
            return send(Op.FILTER_REMOVE, 0, id);
        }
        return over(x, y, MOBS_X, LIST_Y, LIST_W, LIST_H) || over(x, y, FILTER_X, LIST_Y, LIST_W, LIST_H)
                || super.mouseClicked(x, y, button);
    }

    /** Selects the clicked row; true on a second click of the same row inside {@link #DOUBLE_CLICK_MS}. */
    private boolean pick(double x, double y, List<String> values, int list, int listX) {
        if (!over(x, y, listX, LIST_Y, LIST_W, LIST_H)) {
            return false;
        }
        int row = (int) (y - (topPos + LIST_Y)) / ROW_H;
        int index = (list == 0 ? mobScroll : filterScroll) + row;
        if (row < 0 || row >= ROWS || index >= values.size()) {
            return false;
        }
        long now = System.currentTimeMillis();
        boolean twice = list == lastList && row == lastRow && now - lastClick < DOUBLE_CLICK_MS;
        lastClick = now;
        lastList = list;
        lastRow = row;
        if (list == 0) {
            mobSelected = index;
        } else {
            filterSelected = index;
        }
        return twice;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (over(x, y, MOBS_X, LIST_Y, LIST_W, LIST_H)) {
            mobScroll = scroll(mobScroll, shown.size(), scrollY);
            return true;
        }
        if (over(x, y, FILTER_X, LIST_Y, LIST_W, LIST_H)) {
            filterScroll = scroll(filterScroll, filter().size(), scrollY);
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    private static int scroll(int current, int size, double amount) {
        return Math.max(0, Math.min(Math.max(0, size - ROWS), current + (amount < 0 ? 1 : -1)));
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (search.isFocused() && key != 256) {
            return search.keyPressed(key, scan, modifiers) || search.canConsumeInput();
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

    private boolean over(double x, double y, int bx, int by, int w, int h) {
        return x >= leftPos + bx && x < leftPos + bx + w && y >= topPos + by && y < topPos + by + h;
    }
}
