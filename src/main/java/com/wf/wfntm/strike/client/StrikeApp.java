package com.wf.wfntm.strike.client;

import com.hbm.items.tool.ItemBombCaller;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.strike.NtmPdaStrikes;
import com.wf.wflib.pda.api.client.PdaApp;
import com.wf.wflib.pda.api.client.PdaApps;
import com.wf.wflib.pda.api.client.PdaShell;
import com.wf.wflib.ui.api.Signals;
import com.wf.wflib.ui.api.Subject;
import com.wf.wflib.ui.api.WidgetDef;
import com.wf.wflib.ui.api.widget.Button;
import com.wf.wflib.ui.api.widget.Point;
import com.wf.wflib.ui.api.widget.Sized;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.wf.wflib.ui.api.Ui.at;
import static com.wf.wflib.ui.api.Ui.list;
import static com.wf.wflib.ui.api.Ui.place;
import static com.wf.wflib.ui.api.Ui.stack;
import static com.wf.wflib.ui.api.Ui.text;
import static com.wf.wflib.ui.api.Ui.when;

/** PDA "Air Strike": the carried designators on the left, the target on the right, CALL pressed twice. */
public final class StrikeApp implements PdaApp {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "strike");
    private static final StrikeApp INSTANCE = new StrikeApp();
    static final Subject<StrikeApp> APP = Subject.register("wfntm_strike", StrikeApp.class, () -> INSTANCE);
    static final Subject<Row> ROW = Subject.register("wfntm_strike_row", Row.class);
    private static final int STEP = 10;

    record Row(String payload, String name, int count) {
    }

    private static String selected = "";
    private static int x;
    private static int z;
    private static boolean armed;

    private StrikeApp() {
    }

    public static void register() {
        Signals.num(APP, "count", a -> rows().size());
        Signals.items(APP, "rows", a -> rows(), ROW);
        Signals.num(APP, "x", a -> x);
        Signals.num(APP, "z", a -> z);
        Signals.num(APP, "range", a -> distance());
        Signals.bool(APP, "reach", a -> distance() <= NtmPdaStrikes.RANGE);
        Signals.bool(APP, "ready", a -> current() != null);
        Signals.text(APP, "call", 24, a -> armed ? "CONFIRM STRIKE" : "CALL STRIKE");
        Signals.text(APP, "chosen", 40, a -> current() == null ? "SELECT A STRIKE" : current().name());
        Signals.text(ROW, "name", 40, Row::name);
        Signals.num(ROW, "count", Row::count);
        Signals.bool(ROW, "selected", r -> r.payload().equals(selected));
        PdaApps.register(INSTANCE, 935);
    }

    private static List<Row> rows() {
        LocalPlayer player = Minecraft.getInstance().player;
        Map<String, Row> found = new LinkedHashMap<>();
        if (player != null) {
            Inventory inventory = player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                ItemStack stack = inventory.getItem(i);
                if (stack.getItem() instanceof ItemBombCaller caller) {
                    String name = Component.translatable("wfntm.pda.strike." + caller.payload).getString();
                    found.merge(caller.payload, new Row(caller.payload, name, stack.getCount()),
                            (a, b) -> new Row(a.payload(), a.name(), a.count() + b.count()));
                }
            }
        }
        return new ArrayList<>(found.values());
    }

    private static Row current() {
        for (Row row : rows()) {
            if (row.payload().equals(selected)) {
                return row;
            }
        }
        return null;
    }

    private static double distance() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player == null ? 0 : Math.hypot(x + 0.5 - player.getX(), z + 0.5 - player.getZ());
    }

    /** Where the player is looking, the designator's own reach. */
    private static void aim() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            HitResult hit = player.pick(NtmPdaStrikes.RANGE, 1.0f, false);
            x = (int) Math.floor(hit.getLocation().x);
            z = (int) Math.floor(hit.getLocation().z);
            armed = false;
        }
    }

    private static void call() {
        if (current() != null && distance() <= NtmPdaStrikes.RANGE) {
            if (armed) {
                PacketDistributor.sendToServer(new NtmPdaStrikes.Call(selected, x, z));
            }
            armed = !armed;
        }
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public Component title() {
        return Component.translatable("wfntm.pda.app.strike");
    }

    @Override
    public boolean visible(LocalPlayer player) {
        return !rows().isEmpty();
    }

    @Override
    public void opened() {
        aim();
    }

    @Override
    public WidgetDef build() {
        float listW = 150;
        float h = PdaShell.APP_HEIGHT - 16;
        float rowW = listW - 8;
        WidgetDef row = new Button(item -> {
            selected = ((Row) item).payload();
            armed = false;
        }, "true", "wfntm_strike_row.selected ? " + PdaShell.PRESS + " : 0", PdaShell.HOVER, PdaShell.PRESS, "0",
                0, 0, 0, 0, rowW, 20, Point.TOP_LEFT, new Sized(Float.toString(rowW), "20", Point.TOP_LEFT, false,
                stack(at("5", "6", text("{wfntm_strike_row.name}", PdaShell.TEXT)),
                        place(Float.toString(rowW - 6), "6", Point.TOP_RIGHT,
                                text("x{wfntm_strike_row.count}", PdaShell.DIM)))));
        float px = listW + 16;
        float pw = PdaShell.APP_WIDTH - px - 8;
        return stack(
                at("8", "8", PdaShell.panel(listW, h)),
                at("14", "13", text("DESIGNATORS", PdaShell.DIM)),
                at("12", "28", list("wfntm_strike.rows", 20, 1, Float.toString(rowW), Float.toString(h - 24),
                        PdaShell.EDGE, row)),
                at(Float.toString(px), "8", PdaShell.panel(pw, h)),
                at(Float.toString(px + 8), "13", PdaShell.fit("{wfntm_strike.chosen}", PdaShell.ACCENT, pw - 16)),
                at(Float.toString(px + 8), "32", text("TARGET  X {wfntm_strike.x}  Z {wfntm_strike.z}", PdaShell.TEXT)),
                at(Float.toString(px + 8), "45", text("RANGE  {wfntm_strike.range}m",
                        "wfntm_strike.reach ? " + PdaShell.DIM + " : " + PdaShell.ALERT)),
                at(Float.toString(px + 8), "64", button("X -", 36, () -> x -= STEP)),
                at(Float.toString(px + 48), "64", button("X +", 36, () -> x += STEP)),
                at(Float.toString(px + 96), "64", button("Z -", 36, () -> z -= STEP)),
                at(Float.toString(px + 136), "64", button("Z +", 36, () -> z += STEP)),
                at(Float.toString(px + 8), "82", button("AIM HERE", 76, StrikeApp::aim)),
                at(Float.toString(px + 8), Float.toString(h - 14),
                        when("wfntm_strike.ready && wfntm_strike.reach",
                                button("{wfntm_strike.call}", pw - 16, StrikeApp::call))));
    }

    private static WidgetDef button(String label, float width, Runnable press) {
        return new Button(item -> {
            press.run();
            if (!label.startsWith("{")) {
                armed = false;
            }
        }, "true", PdaShell.PANEL, PdaShell.HOVER, PdaShell.PRESS, PdaShell.EDGE, 1, 0, 0, 0, width, 14, Point.CENTER,
                text(label, PdaShell.TEXT));
    }
}
