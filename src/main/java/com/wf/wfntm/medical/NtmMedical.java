package com.wf.wfntm.medical;

import com.wf.wfmedical.body.MedicalEngine;
import com.wf.wfmedical.body.MedicalProfile;
import com.wf.wfmedical.body.api.MedicalHealing;
import com.wf.wfmedical.body.attachment.IMedicalData;
import com.wf.wfmedical.body.attachment.MedicalAttachments;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.neoforged.fml.ModList;

/**
 * NTM's medicine under WFMedical, which derives a player's health from wounds and blood, so a plain heal or
 * {@code setHealth} changes nothing while wounded. Without WFMedical, or for mobs, these are NTM's own calls.
 */
public final class NtmMedical {

    /** One NTM blood bag is 5 health points; a real one is about 500 ml. */
    private static final float ML_PER_HP = 100;
    private static final float BAG_ML = 5 * ML_PER_HP;
    private static final int CLOT_TICKS = 600;

    private NtmMedical() {
    }

    private static boolean managed(LivingEntity target) {
        return target instanceof ServerPlayer && ModList.get().isLoaded("wfmedical");
    }

    /** Stimpaks, drinks and healing armour mods: closes minor and treated wounds. */
    public static void heal(LivingEntity target, float hp) {
        if (managed(target)) {
            Wf.heal((ServerPlayer) target, hp);
        } else {
            target.heal(hp);
        }
    }

    /** NTM's full restore (med bag): also stops bleeding, then heals as much as it can. */
    public static void restore(LivingEntity target, float max) {
        if (managed(target)) {
            Wf.restore((ServerPlayer) target, max);
        } else {
            target.setHealth(max);
        }
    }

    /** Using an NTM item: a full blood bag puts its blood back, on top of the item's own healing. */
    public static void used(Player player, Item item) {
        if (managed(player) && BuiltInRegistries.ITEM.getKey(item).toString().equals("hbm:iv_blood")) {
            Wf.blood((ServerPlayer) player, BAG_ML);
        }
    }

    /** Filling an empty IV takes blood; {@code left} is the health NTM would have set. */
    public static void draw(LivingEntity target, float left) {
        float hp = target.getHealth() - left;
        if (managed(target) && Wf.blood((ServerPlayer) target, -hp * ML_PER_HP)) return;
        target.setHealth(left);
    }

    /** Holds the WFMedical types, so the outer class verifies without the mod. */
    private static final class Wf {
        static void heal(ServerPlayer player, float hp) {
            MedicalHealing.heal(player, hp);
        }

        static void restore(ServerPlayer player, float max) {
            MedicalHealing.clot(player, 1, CLOT_TICKS);
            MedicalHealing.heal(player, max);
        }

        static boolean blood(ServerPlayer player, double ml) {
            IMedicalData data = MedicalAttachments.get(player);
            if (data == null) return false;
            MedicalProfile profile = data.getProfile();
            profile.setBloodMl(Math.max(0, Math.min(profile.getMaxBloodMl(), profile.getBloodMl() + ml)));
            MedicalEngine.resync(player);
            return true;
        }
    }
}
