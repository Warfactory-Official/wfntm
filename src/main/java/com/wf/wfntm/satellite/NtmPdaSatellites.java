package com.wf.wfntm.satellite;

import com.hbm.saveddata.SatelliteSavedData;
import com.hbm.saveddata.satellites.Satellite;
import com.hbm.saveddata.satellites.SatelliteDeathRay;
import com.hbm.saveddata.satellites.SatelliteHorizons;
import com.hbm.saveddata.satellites.SatellitePrecisionLaser;
import com.wf.wflib.orbital.SatStatusPacket;
import com.wf.wflib.orbital.api.PdaSatSource;
import com.wf.wflib.pda.api.Pda;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.empyrean.NtmCoverage;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

/**
 * NTM satellites in the PDA Satellites app. NTM keys them by chip frequency with no owner, so knowing the frequency is
 * the access: {@code link} stores it on the PDA. Commands go to NTM's own {@link Satellite#onCommand}.
 */
public final class NtmPdaSatellites implements PdaSatSource {
    static final int MAX_LINKS = 16;
    private static final int MAX_FREQ = 100_000;
    private static final int MAX_REPLY = 250;
    private static final String KEY = "wfntm_sats";

    NtmPdaSatellites() {
    }

    public static void init() {
        PdaSatSource.SOURCES.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm"), 0,
                new NtmPdaSatellites());
    }

    static long id(int freq) {
        return -(freq + 1L);
    }

    static int[] links(ItemStack pda) {
        return pda.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getIntArray(KEY);
    }

    @Override
    public List<SatStatusPacket.Sat> list(ServerPlayer player) {
        List<SatStatusPacket.Sat> out = new ArrayList<>();
        for (int freq : links(Pda.carriedStack(player))) {
            Satellite sat = satellite(player, freq);
            out.add(new SatStatusPacket.Sat(id(freq), "NTM-" + freq,
                    "ntm:" + (sat == null ? "none" : sat.getType().toLowerCase(Locale.ROOT)), sat != null,
                    -1, -1, sat == null ? 0 : sat.targetX, sat == null ? 0 : sat.targetZ,
                    SatStatusPacket.Sat.ALWAYS, -1, "", sat == null ? List.of(UNLINK) : verbs(sat)));
        }
        return out;
    }

    private static final SatStatusPacket.Verb UNLINK = verb("unlink", 0, false, "forget this frequency");

    @Override
    public List<SatStatusPacket.Verb> console() {
        return List.of(verb("link", 1, false, "link <freq>: add an NTM satellite"));
    }

    @Override
    public @Nullable String console(ServerPlayer player, String verb, List<String> args) {
        if (!verb.equals("link") || args.size() != 1) {
            return null;
        }
        Integer freq = number(args.getFirst());
        if (freq == null || freq < 0 || freq > MAX_FREQ) {
            return "err: frequency is 0.." + MAX_FREQ;
        }
        ItemStack pda = Pda.carriedStack(player);
        int[] held = links(pda);
        if (IntStream.of(held).anyMatch(f -> f == freq)) {
            return "err: already linked";
        }
        if (held.length >= MAX_LINKS) {
            return "err: " + MAX_LINKS + " links at most";
        }
        int[] next = Arrays.copyOf(held, held.length + 1);
        next[held.length] = freq;
        save(pda, next);
        Satellite sat = satellite(player, freq);
        return sat == null ? "linked " + freq + ": nothing there yet" : "linked " + freq + ": " + sat.getType();
    }

    @Override
    public @Nullable String command(ServerPlayer player, long satId, String verb, List<String> args) {
        ItemStack pda = Pda.carriedStack(player);
        int[] held = links(pda);
        int freq = IntStream.of(held).filter(f -> id(f) == satId).findFirst().orElse(-1);
        if (freq < 0) {
            return null;
        }
        if (verb.equals(UNLINK.name())) {
            save(pda, IntStream.of(held).filter(f -> f != freq).toArray());
            return "unlinked " + freq;
        }
        Satellite sat = satellite(player, freq);
        if (sat == null) {
            return "err: no satellite on " + freq;
        }
        if (verbs(sat).stream().noneMatch(v -> v.name().equals(verb) && v.arity() == args.size())) {
            return "err: " + sat.getType() + " does not take that";
        }
        boolean fires = verb.equals("fire") || verb.equals("designate");
        if (fires && !ready(player, sat)) {
            return "err: not ready";
        }
        if (fires) {
            boolean at = verb.equals("designate");
            Integer x = at ? number(args.get(0)) : Integer.valueOf(sat.targetX);
            Integer z = at ? number(args.get(1)) : Integer.valueOf(sat.targetZ);
            if (x != null && z != null && NtmCoverage.blocks(sat, "fire", x, z)) {
                return "err: below the horizon";
            }
        }
        String reply;
        if (verb.equals("designate")) {
            Integer x = number(args.get(0));
            Integer z = number(args.get(1));
            if (x == null || z == null) {
                return "err: designate x z";
            }
            sat.onCoordAction(player.serverLevel(), player, x, -1, z);
            reply = "designated " + x + " " + z;
        } else {
            // the reply register is shared with NTM's ground stations: put it back if this command wrote nothing
            String before = sat.tx;
            sat.tx = "";
            List<String> line = new ArrayList<>();
            line.add(verb);
            line.addAll(args);
            sat.onCommand(player.serverLevel(), line.toArray(String[]::new));
            boolean query = verbs(sat).stream().anyMatch(v -> v.name().equals(verb) && v.pure());
            reply = !sat.tx.isEmpty() ? sat.tx : query ? "no data" : "ok";
            if (sat.tx.isEmpty()) {
                sat.tx = before;
            }
        }
        SatelliteSavedData.get(player.serverLevel(), player.blockPosition(), freq).setDirty();
        return reply.length() > MAX_REPLY ? reply.substring(0, MAX_REPLY) : reply;
    }

    private static boolean ready(ServerPlayer player, Satellite sat) {
        if (sat instanceof SatelliteHorizons horizons) {
            return !horizons.used;
        }
        if (sat instanceof SatelliteDeathRay || sat instanceof SatellitePrecisionLaser) {
            String before = sat.tx;
            sat.onCommand(player.serverLevel(), "canfire");
            boolean ready = !sat.tx.equals("FALSE");
            sat.tx = before;
            return ready;
        }
        return true;
    }

    private static @Nullable Satellite satellite(ServerPlayer player, int freq) {
        return SatelliteSavedData.get(player.serverLevel(), player.blockPosition(), freq).getSatFromFreq(freq);
    }

    private static void save(ItemStack pda, int[] freqs) {
        CustomData.update(DataComponents.CUSTOM_DATA, pda, tag -> tag.putIntArray(KEY, freqs));
    }

    private static @Nullable Integer number(String text) {
        try {
            return Integer.valueOf(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static SatStatusPacket.Verb verb(String name, int arity, boolean pure, String describe) {
        return new SatStatusPacket.Verb(name, arity, pure, describe);
    }

    /** What this kind of satellite answers, after NTM's {@code onCommandImpl} / {@code onCoordAction}. */
    static List<SatStatusPacket.Verb> verbs(Satellite sat) {
        List<SatStatusPacket.Verb> out = new ArrayList<>(List.of(
                verb("settarget", 2, false, "settarget x z"),
                verb("gettarget", 0, true, "current target"),
                verb("getpositiondata", 0, true, "orbital id, for ASAT")));
        SatStatusPacket.Verb designate = verb("designate", 2, false, "act on x z at once");
        switch (sat.type().name().toLowerCase(Locale.ROOT).replaceAll(".*:", "")) {
            case "laser", "precision_laser" -> {
                out.add(verb("fire", 0, false, "fire at the target"));
                out.add(verb("canfire", 0, true, "charged?"));
                out.add(designate);
                if (sat instanceof SatellitePrecisionLaser) {
                    out.add(verb("setentitytarget", 1, false, "entity id for the next shot"));
                }
            }
            case "horizons" -> {
                out.add(verb("fire", 0, false, "drop it on the target (once)"));
                out.add(designate);
            }
            case "resonator" -> out.add(verb("designate", 2, false, "teleport yourself to x z"));
            case "mapper" -> {
                out.add(verb("targetloaded", 0, true, "target chunk loaded?"));
                out.add(verb("getsmog", 0, true, "soot at the target"));
                out.add(verb("spotplayers", 0, true, "players in the open near the target"));
                out.add(verb("findplayer", 1, true, "findplayer name"));
            }
            case "radar", "detector", "ray_scan" -> {
                out.add(verb("survey", 0, false, "take a survey"));
                out.add(verb("count", 0, true, "results"));
                out.add(verb("getposition", 1, true, "position of result n"));
                switch (sat.getClass().getSimpleName()) {
                    case "SatelliteRadar" -> {
                        out.add(verb("filter", 1, false, "filter by class name"));
                        out.add(verb("getname", 1, true, "name of result n"));
                        out.add(verb("gettargetid", 1, true, "id of result n"));
                    }
                    case "SatelliteDetector" -> out.add(verb("gettype", 1, true, "size of burst n"));
                    default -> out.add(verb("getinfo", 1, true, "what result n is"));
                }
            }
            case "asat" -> {
                out.add(verb("getmissilecount", 0, true, "missiles loaded"));
                out.add(verb("fire", 1, false, "fire <orbital id>"));
            }
            case "relay" -> out.add(verb("relay", 3, false, "relay dimension channel signal"));
            default -> {
            }
        }
        out.add(UNLINK);
        return out;
    }
}
