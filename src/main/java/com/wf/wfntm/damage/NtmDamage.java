package com.wf.wfntm.damage;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hbm.api.data.ArmorDataMaps;
import com.hbm.api.data.ArmorDataMaps.ArmorSet;
import com.hbm.api.entity.IResistanceProvider;
import com.hbm.util.DamageResistanceHandler;
import com.hbm.util.DamageResistanceHandler.ResistanceStats;
import com.mojang.serialization.JsonOps;
import com.wf.wflib.armor.ArmorProjection;
import com.wf.wflib.armor.api.ArmorProfiles;
import com.wf.wflib.armor.api.ArmorResolution;
import com.wf.wflib.armor.api.ArmorSpec;
import com.wf.wflib.armor.api.ProtectionRow;
import com.wf.wflib.armor.api.ProtectionType;
import com.wf.wfntm.WfNtm;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.jetbrains.annotations.Nullable;

/**
 * WFLib alone reduces damage: NTM DT/DR off wherever WFLib classifies the hit; NTM side effects (shields, armour
 * mods, FSB, battery drain) still run. NTM armour DT/DR -> WFLib profiles; NTM piercing -> WFLib pierce.
 */
public final class NtmDamage {

    /** WFLib {@code ArmorUnits} DR cap. */
    private static final double MAX_DR = 0.95D;
    private static final int UNDAMAGEABLE_CONDITION = 1000;
    /** NTM category -> WFLib types; {@code other} fills the rest of {@link #BLOCKABLE}. EN = energy: shock + beam. */
    private static final Map<String, List<ProtectionType>> CATEGORY = Map.of(
            "PHYS", List.of(ProtectionType.KINETIC, ProtectionType.SHARP, ProtectionType.IMPACT),
            "FIRE", List.of(ProtectionType.THERMAL),
            "EXPL", List.of(ProtectionType.BLAST),
            "EN", List.of(ProtectionType.ELECTRIC, ProtectionType.THERMAL));
    /** NTM exact key (damage message id) -> wfntm type ({@code wflib_protection_types.json}). */
    private static final Map<String, String> EXACT = Map.of("laser", "wfntm:laser", "onfire", "wfntm:burning",
            "fall", "wfntm:fall", "drown", "wfntm:drown");
    private static final List<ProtectionType> BLOCKABLE = List.of(ProtectionType.KINETIC, ProtectionType.SHARP,
            ProtectionType.IMPACT, ProtectionType.BLAST, ProtectionType.ELECTRIC, ProtectionType.THERMAL,
            ProtectionType.CHEMICAL);

    private NtmDamage() {
    }

    public static void init() {
        DamageResistanceHandler.RESISTANCE_OWNER.register((entity, source) ->
                !(entity instanceof IResistanceProvider) && ArmorProjection.typeFor(source) != null);
        ArmorResolution.PIERCE_SOURCES.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm"), 0,
                new ArmorResolution.PierceSource() {
                    @Override
                    public float dt(@Nullable DamageSource source) {
                        return DamageResistanceHandler.activePiercing().threshold();
                    }

                    @Override
                    public float dr(@Nullable DamageSource source) {
                        return Math.min(1F, Math.max(0F, DamageResistanceHandler.activePiercing().resistance()));
                    }
                });
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> authorArmour());
        NeoForge.EVENT_BUS.addListener((OnDatapackSyncEvent e) -> {
            if (e.getPlayer() == null) {
                authorArmour();
            }
        });
    }

    /** NTM set + per-item stats, summed per piece, as WFLib profiles. Full set = NTM's numbers; partial = by coverage. */
    public static void authorArmour() {
        Map<Item, Map<ProtectionType, double[]>> pieces = new HashMap<>();
        ArmorDataMaps.ARMOR_SETS.byId().forEach((chest, set) -> set.resistance()
                .ifPresent(stats -> pieceIds(chest, set).forEach(id -> add(pieces, item(id), stats))));
        DamageResistanceHandler.codeSetStats().forEach((set, stats) -> set.forEach(item -> add(pieces, item, stats)));
        ArmorDataMaps.DAMAGE_RESISTANCE.byId().forEach((id, stats) -> add(pieces, item(id), stats));
        DamageResistanceHandler.codeItemStats().forEach((item, stats) -> add(pieces, item, stats));

        pieces.forEach((item, rows) -> {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            int condition = item.getDefaultInstance().getMaxDamage();
            ArmorSpec.Builder spec = ArmorSpec.builder(id.toString(),
                    condition > 0 ? condition : UNDAMAGEABLE_CONDITION);
            double cap = MAX_DR;
            for (Map.Entry<ProtectionType, double[]> e : rows.entrySet()) {
                double dr = Math.min(e.getKey().takesExposure() ? 1D : MAX_DR, e.getValue()[1]);
                if (e.getKey().takesExposure()) {
                    cap = Math.max(cap, dr);
                }
                spec.row(e.getKey(), ProtectionRow.of(e.getValue()[0], dr));
            }
            spec.exposureCap(cap);
            ArmorProfiles.author(id, spec.build());
        });
    }

    private static List<String> pieceIds(String chest, ArmorSet set) {
        return java.util.stream.Stream.of(set.helmet(), Optional.of(chest), set.legs(), set.boots())
                .flatMap(Optional::stream).toList();
    }

    @Nullable
    private static Item item(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? null : BuiltInRegistries.ITEM.getOptional(rl).orElse(null);
    }

    private static void add(Map<Item, Map<ProtectionType, double[]>> pieces, @Nullable Item item,
                            ResistanceStats stats) {
        if (item == null) {
            return;
        }
        JsonObject json = ResistanceStats.CODEC.encodeStart(JsonOps.INSTANCE, stats).getOrThrow().getAsJsonObject();
        Map<ProtectionType, double[]> rows = new HashMap<>();
        if (json.has("category")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("category").entrySet()) {
                for (ProtectionType type : CATEGORY.getOrDefault(e.getKey(), List.of())) {
                    max(rows, type, e.getValue().getAsJsonObject());
                }
            }
        }
        if (json.has("other")) {
            for (ProtectionType type : BLOCKABLE) {
                if (!rows.containsKey(type)) {
                    max(rows, type, json.getAsJsonObject("other"));
                }
            }
        }
        if (json.has("exact")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("exact").entrySet()) {
                ProtectionType type = EXACT.containsKey(e.getKey()) ? ProtectionType.byName(EXACT.get(e.getKey())) : null;
                if (type != null) {
                    max(rows, type, e.getValue().getAsJsonObject());
                }
            }
        }
        Map<ProtectionType, double[]> piece = pieces.computeIfAbsent(item, k -> new HashMap<>());
        rows.forEach((type, r) -> {
            double[] sum = piece.computeIfAbsent(type, k -> new double[2]);
            sum[0] += r[0];
            sum[1] += r[1];
        });
    }

    private static void max(Map<ProtectionType, double[]> rows, ProtectionType type, JsonObject r) {
        double dt = r.has("threshold") ? r.get("threshold").getAsDouble() : 0D;
        double dr = r.has("resistance") ? r.get("resistance").getAsDouble() : 0D;
        double[] row = rows.computeIfAbsent(type, k -> new double[2]);
        row[0] = Math.max(row[0], dt);
        row[1] = Math.max(row[1], dr);
    }
}
