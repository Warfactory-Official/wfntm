package com.wf.wfntm.empyrean.client;

import com.golem.spacemod.api.satellite.Satellite;
import com.golem.spacemod.api.satellite.SatelliteFix;
import com.golem.spacemod.api.satellite.Satellites;
import com.golem.spacemod.planet.math.Vec3;
import com.golem.spacemod.space.Universe;
import com.hbm.packet.ControlEventPayload;
import com.ntmspace.client.gui.GUIOrbitalStationComputer;
import com.ntmspace.orbit.OrbitalStation;
import com.wf.wfntm.empyrean.SpaceStations;
import com.wf.wfntm.empyrean.StationOrbit;
import com.wf.wfntm.empyrean.Sun;
import dev.golem.core.net.GolemNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Locale;
import net.minecraft.client.gui.components.Tooltip;

/** Beside the station computer's screen: the planet from over its north pole, the stations round it, and where to move. */
public final class StationScreen extends AbstractWidget {
    private static final int WIDTH = 122;
    private static final int HEIGHT = 151;
    private static final int RING = 34;
    private static final int PLANET = 22;
    private static final int OWN = 0xFF55FF55;
    private static final int OTHER = 0xFFFF5555;
    private static final int GOAL = 0xFFFFFF55;

    private final Button go;
    private final Button sun;
    private double goal = Double.NaN;

    private StationScreen(int x, int y, BlockPos computer) {
        super(x, y, WIDTH, HEIGHT, Component.translatable("wfntm.station.map"));
        go = Button.builder(Component.translatable("wfntm.station.move"), pressed -> {
            CompoundTag order = new CompoundTag();
            order.putDouble(SpaceStations.MOVE, goal);
            send(computer, order);
        }).bounds(x + 8, y + HEIGHT - 33, WIDTH - 16, 14).build();
        go.active = false;
        sun = Button.builder(Component.translatable("wfntm.station.sun"), pressed -> {
            CompoundTag order = new CompoundTag();
            order.putBoolean(SpaceStations.TO_SUN, true);
            send(computer, order);
        }).bounds(x + 8, y + HEIGHT - 17, WIDTH - 16, 14).build();
        sun.active = false;
    }

    private static void send(BlockPos computer, CompoundTag order) {
        GolemNetwork.sendToServer(ControlEventPayload.CODEC, new ControlEventPayload(computer, order));
        Minecraft.getInstance().player.closeContainer();
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener((ScreenEvent.Init.Post event) -> {
            if (event.getScreen() instanceof GUIOrbitalStationComputer screen && screen.getMenu().computer() != null && own() != null) {
                int x = Math.min(screen.getGuiLeft() + screen.getXSize() + 4, screen.width - WIDTH);
                StationScreen map = new StationScreen(x, screen.getGuiTop(), screen.getMenu().computer().getBlockPos());
                event.addListener(map);
                event.addListener(map.go);
                event.addListener(map.sun);
                Universe.Entry star = Universe.client().star();
                map.sun.active = !star.key().equals(own().body()) && star.body().slot().isPresent();
                map.sun.setTooltip(Tooltip.create(Component.translatable("wfntm.station.sun.cost",
                        Math.round(Sun.deltaV(OrbitalStation.clientStation.orbiting)))));
            }
        });
    }

    /** The station the player is on, while it rests over a planet. */
    private static Satellite own() {
        Satellite own = TripSky.station(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
        return own != null && own.orbit() instanceof StationOrbit held && !held.moving() ? own : null;
    }

    private static boolean atSun() {
        Satellite own = own();
        return own != null && own.body().equals(Universe.client().star().key());
    }

    private int middleX() {
        return getX() + WIDTH / 2;
    }

    private int middleY() {
        return getY() + 44;
    }

    /** Only round the ring: the button below lies on the map. */
    @Override
    protected boolean clicked(double x, double y) {
        double away = Math.hypot(x - middleX(), y - middleY());
        return !atSun() && super.clicked(x, y) && away > 4 && away < RING + 10;
    }

    @Override
    public void onClick(double x, double y) {
        goal = Math.atan2(x - middleX(), y - middleY());
        go.active = true;
    }

    @Override
    protected void renderWidget(GuiGraphics draw, int mouseX, int mouseY, float partial) {
        Satellite own = own();
        Universe.Entry body = own == null ? null : Universe.client().entry(own.body());
        if (body == null) {
            go.active = false;
            return;
        }
        StationOrbit held = (StationOrbit) own.orbit();
        draw.fill(getX(), getY(), getX() + WIDTH, getY() + HEIGHT, 0xFF202428);
        draw.renderOutline(getX(), getY(), WIDTH, HEIGHT, 0xFF6A737B);
        for (int y = -PLANET; y <= PLANET; y++) {
            int half = (int) Math.sqrt(PLANET * PLANET - y * y);
            draw.fill(middleX() - half, middleY() + y, middleX() + half + 1, middleY() + y + 1, atSun() ? 0xFFE8902A : 0xFF3F5F7F);
        }
        // the part of the ring in sight from the goal, or from here while there is none
        double from = Double.isNaN(goal) ? held.longitude() : goal;
        double sight = 2 * Math.acos(body.radius() / (body.radius() + held.altitude()));
        for (int i = 0; i < 180; i++) {
            double at = i * Math.PI / 90;
            dot(draw, at, 0, Math.abs(StationOrbit.turn(from, at)) < sight ? 0xFFB0B8C0 : 0xFF4A5259);
        }
        for (Satellite other : Satellites.client().all()) {
            if (other != own && other.body().equals(own.body()) && other.orbit() instanceof StationOrbit orbit) {
                double at = orbit.longitude(Satellites.client().tick());
                dot(draw, at, 1, OTHER);
                if (Math.hypot(mouseX - x(at), mouseY - y(at)) < 4) {
                    draw.renderTooltip(Minecraft.getInstance().font, Component.literal(other.name()), mouseX, mouseY);
                }
            }
        }
        dot(draw, held.longitude(), 1, OWN);
        Font font = Minecraft.getInstance().font;
        if (atSun()) {
            write(draw, font, 86, "wfntm.station.at_sun", OWN);
            return;
        }
        write(draw, font, 86, "wfntm.station.over", OWN, place(body, held.longitude()));
        if (Double.isNaN(goal)) {
            write(draw, font, 97, "wfntm.station.pick", GOAL);
            return;
        }
        dot(draw, goal, 1, GOAL);
        double turn = StationOrbit.turn(held.longitude(), goal);
        write(draw, font, 97, "wfntm.station.to", GOAL, place(body, goal));
        write(draw, font, 108, "wfntm.station.burn", 0xFFFFFFFF, String.format(Locale.ROOT, "%.1f", StationOrbit.ticks(turn) / 1200.0),
                Math.round(held.deltaV(turn, body.radius())));
    }

    private void write(GuiGraphics draw, Font font, int y, String key, int colour, Object... with) {
        draw.drawCenteredString(font, Component.translatable(key, with), middleX(), getY() + y, colour);
    }

    /** The ground under a place of the ring. */
    private static Object[] place(Universe.Entry body, double longitude) {
        double[] at = SatelliteFix.chart(body.geometry()).toWorld(new Vec3(0, Math.cos(longitude), Math.sin(longitude)).scale(body.radius()));
        return new Object[]{Mth.floor(at[0]), Mth.floor(at[2])};
    }

    // the prime meridian points down, 90 degrees east to the right
    private double x(double longitude) {
        return middleX() + RING * Math.sin(longitude);
    }

    private double y(double longitude) {
        return middleY() + RING * Math.cos(longitude);
    }

    private void dot(GuiGraphics draw, double longitude, int size, int colour) {
        int x = (int) Math.round(x(longitude)), y = (int) Math.round(y(longitude));
        draw.fill(x - size, y - size, x + size + 1, y + size + 1, colour);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        out.add(NarratedElementType.TITLE, getMessage());
    }
}
