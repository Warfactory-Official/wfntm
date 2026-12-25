package com.wf.wfntm.gun;

import com.hbm.inventory.recipes.anvil.AnvilRecipes;
import com.hbm.items.ModDataComponents;
import com.hbm.items.weapon.sedna.BulletConfig;
import com.hbm.items.weapon.sedna.GunConfig;
import com.hbm.items.weapon.sedna.ItemGunBaseNT;
import com.hbm.items.weapon.sedna.Receiver;
import com.hbm.items.weapon.sedna.mags.MagazineSingleTypeBase;
import com.hbm.items.weapon.sedna.mods.XWeaponModManager;
import com.wf.mineassault.attach.AttachmentItem;
import com.wf.mineassault.attach.Loadout;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.GunLogic;
import com.wf.mineassault.gun.GunState;
import com.wf.mineassault.gun.Guns;
import com.wf.mineassault.gun.MagRef;
import com.wf.mineassault.gun.Mount;
import com.wf.mineassault.gun.PackMagazineItem;
import com.wf.mineassault.gun.PartWear;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.mineassault.pack.def.MagazineDef;
import com.wf.mineassault.pack.def.Slot;
import com.wf.mineassault.wear.PartRole;
import com.wf.wflib.ammo.api.Ammo;
import com.wf.wflib.barrel.api.BarrelState;
import com.wf.wflib.magazine.api.MagContents;
import com.wf.wflib.magazine.api.MagFill;
import com.wf.wflib.magazine.api.Run;
import com.wf.wfntm.ammo.NtmAmmo;
import com.wf.wfntm.armor.NtmArmour;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * NTM gun -> the pack gun of the same name, with its mods, loaded rounds and wear. What the pack gun has no place for goes
 * to {@code rest}. A magazine-fed gun comes with its magazine: NTM's guns have none to craft.
 * Which mod is which attachment: the anvil recipes ({@code tools/ntm_recipes.py}).
 * shortcut: the chemthrower's tank contents are dropped, seat a filled canister when someone misses it.
 */
public final class NtmGuns {
    private NtmGuns() {
    }

    /** NTM's gun for one of ours, itself otherwise. */
    public static Item original(Item item) {
        return item instanceof GunItem ? NtmArmour.replacements().entrySet().stream()
                .filter(e -> e.getValue() == item).map(Map.Entry::getKey).findFirst().orElse(item) : item;
    }

    @Nullable
    public static ItemStack convert(ItemStack ntm, Consumer<ItemStack> rest) {
        if (!(ntm.getItem() instanceof ItemGunBaseNT gun)
                || !(NtmArmour.replacements().get(gun) instanceof GunItem ours)) {
            return null;
        }
        ItemStack out = ntm.transmuteCopy(ours, 1);
        ModDataComponents.GUN_DATA.remove(out);
        ModDataComponents.GUN_STATE.remove(out);
        GunDef def = ours.def();
        GunState state = Guns.state(out);
        Item magazine = def.magazines().isEmpty() ? null : BuiltInRegistries.ITEM.get(def.magazines().getFirst());
        for (int i = 0; i < gun.getConfigCount(); i++) {
            for (ItemStack mod : XWeaponModManager.getUpgradeItems(ntm, i)) {
                Item part = part(def, mod);
                if (part instanceof PackMagazineItem) {
                    magazine = part;
                    continue;
                }
                GunState on = part == null ? null : attach(def, state, part);
                if (on == null) {
                    rest.accept(mod);
                } else {
                    state = on;
                }
            }
        }
        if (magazine != null) {
            state = state.withMag(Optional.of(Guns.magRef(new ItemStack(magazine))));
        }
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < gun.getConfigCount(); i++) {
            GunConfig config = gun.getConfig(ntm, i);
            for (Receiver receiver : config.getReceivers(ntm)) {
                if (receiver.getMagazine(ntm) instanceof MagazineSingleTypeBase mag && seen.add(mag.index)) {
                    state = load(def, state, mag.getType(ntm, null), mag.getAmount(ntm, null), rest);
                }
            }
        }
        float worn = ItemGunBaseNT.getWear(ntm, 0) / gun.getConfig(ntm, 0).getDurability(ntm);
        Guns.set(out, worn > 0 ? wear(def, state, Math.min(worn, 1)) : state);
        return out;
    }

    /** The attachment or magazine NTM's anvil makes from {@code mod} for this gun. */
    @Nullable
    private static Item part(GunDef def, ItemStack mod) {
        for (AnvilRecipes.AnvilConstructionRecipe r : AnvilRecipes.getConstruction()) {
            if (r.input.size() == 1 && r.input.getFirst().matchesRecipe(mod, true)) {
                Item item = r.output.getFirst().stack.getItem();
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
                if (item instanceof AttachmentItem a && slot(def, a) != null
                        || item instanceof PackMagazineItem && def.magazines().contains(id)) {
                    return item;
                }
            }
        }
        return null;
    }

    @Nullable
    private static Slot slot(GunDef def, AttachmentItem a) {
        return def.slots().entrySet().stream().filter(e -> e.getValue().accepts().contains(a.def().id()))
                .map(Map.Entry::getKey).findFirst().orElse(null);
    }

    @Nullable
    private static GunState attach(GunDef def, GunState state, Item part) {
        return Loadout.attach(def, state, List.of(slot(def, (AttachmentItem) part)),
                Mount.of(BuiltInRegistries.ITEM.wrapAsHolder(part), 0)).state();
    }

    private static GunState load(GunDef def, GunState state, @Nullable BulletConfig type, int amount,
                                 Consumer<ItemStack> rest) {
        if (type == null || amount <= 0) {
            return state;
        }
        ResourceLocation round = NtmAmmo.itemVariants().get(type.ammoItem());
        int loaded = 0;
        if (round != null && def.feed() instanceof GunDef.Feed.Internal in
                && in.calibres().contains(Ammo.variant(round).calibre())) {
            state = GunLogic.loadInternal(def, state, round, Math.min(amount, in.capacity()));
            loaded = state.internal().total();
        } else if (round != null && state.mag().isPresent()) {
            MagRef mag = state.mag().get();
            MagazineDef magazine = ((PackMagazineItem) mag.item().value()).def();
            if (MagFill.fits((PackMagazineItem) mag.item().value(), round)) {
                loaded = Math.min(amount, magazine.capacity());
                state = state.withMag(Optional.of(new MagRef(mag.item(),
                        new MagContents(List.of(new Run(round, loaded)), mag.contents().links()))));
            }
        }
        int items = Math.ceilDiv(amount - loaded, type.ammoReloadCount);
        while (items > 0) {
            ItemStack left = new ItemStack(type.ammoItem());
            left.setCount(Math.min(items, left.getMaxStackSize()));
            items -= left.getCount();
            rest.accept(left);
        }
        return GunLogic.chamberIfEmpty(def, state);
    }

    /** NTM wears the gun as a whole: every part to the same condition. */
    private static GunState wear(GunDef def, GunState state, float worn) {
        PartWear wear = state.wear();
        for (PartRole role : def.maintenance().roles()) {
            if (role == PartRole.BARREL) {
                state = state.withBarrel(new BarrelState(state.barrel().temp(), state.barrel().at(), worn));
            } else {
                wear = wear.withUsed(role, def.maintenance().parts().get(role).dp() * worn);
            }
        }
        return state.withWear(wear);
    }
}
