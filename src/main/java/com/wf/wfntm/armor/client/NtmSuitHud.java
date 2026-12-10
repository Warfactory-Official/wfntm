package com.wf.wfntm.armor.client;

import com.hbm.capability.HbmLivingProps;
import com.mojang.blaze3d.platform.InputConstants;
import com.wf.mineassault.pack.PackArmorItem;
import com.wf.mineassault.pack.api.feature.FeatureConfig;
import com.wf.mineassault.pack.def.ArmorBonus;
import com.wf.wflib.armor.api.ArmorStacks;
import com.wf.wflib.armor.api.exo.ExoProfiles;
import com.wf.wflib.armor.api.exo.ExoSpec;
import com.wf.wflib.armor.api.exo.ExoStacks;
import com.wf.wflib.ui.api.Signals;
import com.wf.wflib.ui.api.Subject;
import com.wf.wflib.ui.api.UiHud;
import com.wf.wflib.ui.api.UiInstance;
import com.wf.wflib.ui.api.UiLayouts;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.armor.NtmArmour;
import java.util.Locale;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/**
 * Suit HUD: worn pack set's {@code wfntm:hud} feature names a {@code wf_ui} layout ({@code wfntm:suit},
 * {@code wfntm:hev}), fed by subject {@code suit}. {@link #HEV} replaces vanilla hearts + armour (1.7 ArmorHEV).
 * Toggle: {@link #KEY} (unbound).
 */
public final class NtmSuitHud {
    public static final ResourceLocation HEV = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "hev");
    public static final KeyMapping KEY = new KeyMapping("key.wfntm.suit_hud", KeyConflictContext.IN_GAME,
            InputConstants.UNKNOWN, "key.categories.wfntm");

    /** One frame's readings; one instance, refreshed in place. */
    public static final class Suit {
        double charge;
        double chargeSum;
        boolean powered;
        double health;
        double rads;
        double radRate;
        double condition;
        String set = "";
    }

    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET};
    private static final Suit STATE = new Suit();
    @Nullable
    private static ResourceLocation setId;
    private static final Subject<Suit> SUBJECT = Subject.register("suit", Suit.class);
    private static boolean shown = true;
    @Nullable
    private static ResourceLocation layout;
    @Nullable
    private static UiInstance instance;
    private static long lastSurvey;
    private static double lastRads;

    private NtmSuitHud() {
    }

    public static void init(IEventBus modBus) {
        modBus.addListener((RegisterKeyMappingsEvent e) -> e.register(KEY));
        modBus.addListener((FMLClientSetupEvent e) -> e.enqueueWork(NtmSuitHud::setup));
        NeoForge.EVENT_BUS.addListener(NtmSuitHud::vanillaBars);
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            while (KEY.consumeClick()) {
                shown = !shown;
            }
        });
    }

    private static void setup() {
        Signals.num(SUBJECT, "charge", s -> s.charge);
        Signals.num(SUBJECT, "charge_sum", s -> s.chargeSum);
        Signals.bool(SUBJECT, "powered", s -> s.powered);
        Signals.num(SUBJECT, "health", s -> s.health);
        Signals.num(SUBJECT, "rads", s -> s.rads);
        Signals.num(SUBJECT, "rad_rate", s -> s.radRate);
        Signals.num(SUBJECT, "condition", s -> s.condition);
        Signals.text(SUBJECT, "set", 24, s -> s.set);
        UiHud.addSource(UiHud.Layer.MAIN, ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "suit"), 0, out -> {
            ResourceLocation id = current();
            if (id == null) {
                return;
            }
            if (instance == null || !instance.current() || !id.equals(layout)) {
                layout = id;
                instance = UiLayouts.get(id).instantiate().context(s -> s == SUBJECT ? STATE : null);
            }
            refresh(Minecraft.getInstance().player);
            out.add(instance);
        });
    }

    /** Layout the worn set asks for; null => none, hidden or no player. */
    @Nullable
    private static ResourceLocation current() {
        Player p = Minecraft.getInstance().player;
        ArmorBonus.Set set = !shown || p == null ? null : NtmArmour.wornSet(p, false);
        FeatureConfig hud = set == null ? null : set.features().get(NtmArmour.HUD);
        return hud == null ? null : (ResourceLocation) hud.config();
    }

    private static void refresh(Player p) {
        Suit s = STATE;
        s.health = p.getHealth();
        s.charge = 0;
        s.chargeSum = 0;
        s.condition = 1;
        int cells = 0;
        for (EquipmentSlot slot : ARMOR) {
            ItemStack stack = p.getItemBySlot(slot);
            if (!(stack.getItem() instanceof PackArmorItem)) {
                continue;
            }
            s.condition = Math.min(s.condition, ArmorStacks.conditionFraction(stack));
            ExoSpec exo = ExoProfiles.of(stack);
            if (exo != null && exo.cell() != null) {
                double f = (double) ExoStacks.charge(stack, exo.cell()) / exo.cell().capacity();
                s.chargeSum += f;
                cells++;
            }
        }
        s.powered = cells > 0;
        s.charge = cells > 0 ? s.chargeSum / cells : 0;
        s.rads = HbmLivingProps.getRadiation(p);
        long now = System.currentTimeMillis();
        if (now >= lastSurvey + 1000) {
            s.radRate = lastSurvey == 0 ? 0 : (s.rads - lastRads) * 1000.0 / (now - lastSurvey);
            lastSurvey = now;
            lastRads = s.rads;
        }
        ArmorBonus.Set set = NtmArmour.wornSet(p, false);
        ResourceLocation id = set == null ? null : set.id();
        if (id != setId) {
            setId = id;
            s.set = id == null ? "" : id.getPath().replace('_', ' ').toUpperCase(Locale.ROOT);
        }
    }

    private static void vanillaBars(RenderGuiLayerEvent.Pre e) {
        if ((e.getName().equals(VanillaGuiLayers.PLAYER_HEALTH) || e.getName().equals(VanillaGuiLayers.ARMOR_LEVEL))
                && HEV.equals(current())) {
            e.setCanceled(true);
        }
    }
}
