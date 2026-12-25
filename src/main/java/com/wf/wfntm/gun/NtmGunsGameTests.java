package com.wf.wfntm.gun;

import com.hbm.inventory.recipes.AmmoPressRecipes;
import com.hbm.inventory.recipes.PedestalRecipes;
import com.hbm.inventory.recipes.anvil.AnvilRecipes;
import com.hbm.items.ModGunItems;
import com.hbm.items.weapon.sedna.ItemGunBaseNT;
import com.hbm.items.weapon.sedna.Receiver;
import com.hbm.items.weapon.sedna.mags.MagazineSingleTypeBase;
import com.hbm.items.weapon.sedna.mods.XWeaponModManager;
import com.wf.mineassault.attach.AttachmentItem;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.GunState;
import com.wf.mineassault.gun.Guns;
import com.wf.mineassault.gun.MagRef;
import com.wf.mineassault.gun.PackMagazineItem;
import com.wf.mineassault.gun.PartWear;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.wflib.ammo.api.Ammo;
import com.wf.wflib.ammo.api.AmmoItems;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.ammo.NtmAmmo;
import com.wf.wfntm.armor.NtmArmour;
import com.wf.wfntm.convert.NtmConversions;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The survival route: NTM's guns, mods and recipes end in the pack's guns, attachments and magazines. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NtmGunsGameTests {
    private NtmGunsGameTests() {
    }

    private static List<ItemGunBaseNT> guns() {
        return NtmArmour.replacements().entrySet().stream().filter(e -> e.getValue() instanceof GunItem)
                .map(e -> (ItemGunBaseNT) e.getKey()).toList();
    }

    private static int rounds(GunState s) {
        return s.internal().total() + s.mag().map(MagRef::live).orElse(0) + (s.chamber().isPresent() ? 1 : 0);
    }

    private static void check(GameTestHelper h, List<String> bad) {
        h.assertTrue(bad.isEmpty(), bad.size() + ": " + bad);
        h.succeed();
    }

    /** Every gun with every mod NTM allows on it: the mod is fitted or handed back, exactly once. */
    @GameTest(template = "empty_80")
    public static void convertedGunsKeepTheirMods(GameTestHelper h) {
        List<String> bad = new ArrayList<>();
        int fitted = 0;
        for (ItemGunBaseNT gun : guns()) {
            GunState bare = Guns.state(NtmConversions.convert(new ItemStack(gun)));
            GunDef def = ((GunItem) NtmArmour.replacements().get(gun)).def();
            if (!def.magazines().isEmpty() && bare.mag().isEmpty()) {
                bad.add(gun + ": no magazine");
            }
            for (ItemStack mod : XWeaponModManager.recognizedMods(new ItemStack(gun))) {
                ItemStack ntm = new ItemStack(gun);
                XWeaponModManager.install(h.getLevel(), ntm, 0, mod.copy());
                List<ItemStack> rest = new ArrayList<>();
                GunState s = Guns.state(NtmConversions.convert(ntm, rest::add));
                boolean on = s.fitted().size() == bare.fitted().size() + 1
                        || !s.mag().map(MagRef::item).equals(bare.mag().map(MagRef::item));
                boolean back = rest.size() == 1 && ItemStack.isSameItem(rest.getFirst(), mod);
                if (on == back || !on && !s.fitted().equals(bare.fitted())) {
                    bad.add(gun + " + " + mod.getItem() + ": fitted " + on + ", returned " + rest);
                }
                fitted += on ? 1 : 0;
            }
        }
        // 36 special parts, 37 damage tiers (not the chemthrower), 35 durability tiers (nor the two flamers)
        if (fitted != 108) {
            bad.add(fitted + " gun and mod pairs fitted");
        }
        check(h, bad);
    }

    /** Every gun full of every round it takes: nothing lost, and a gun that can hold them is ready to fire. */
    @GameTest(template = "empty_80")
    public static void convertedGunsKeepTheirRounds(GameTestHelper h) {
        List<String> bad = new ArrayList<>();
        for (ItemGunBaseNT gun : guns()) {
            for (Receiver receiver : gun.getConfig(new ItemStack(gun), 0).getReceivers(new ItemStack(gun))) {
                if (!(receiver.getMagazine(new ItemStack(gun)) instanceof MagazineSingleTypeBase mag)) {
                    continue;
                }
                for (var type : mag.acceptedBullets) {
                    ItemStack ntm = new ItemStack(gun);
                    int full = mag.getCapacity(ntm);
                    mag.setType(ntm, type);
                    mag.setAmount(ntm, full);
                    List<ItemStack> rest = new ArrayList<>();
                    int held = rounds(Guns.state(NtmConversions.convert(ntm, rest::add)));
                    int back = rest.stream().filter(r -> r.is(type.ammoItem())).mapToInt(ItemStack::getCount).sum();
                    if (held > full || back != Math.ceilDiv(full - held, type.ammoReloadCount)) {
                        bad.add(gun + " " + type.id + ": " + full + " rounds became " + held + " + items " + rest);
                    }
                }
            }
        }
        check(h, bad);
    }

    @GameTest(template = "empty_80")
    public static void convertedUziIsTheSameUzi(GameTestHelper h) {
        ItemStack ntm = new ItemStack(ModGunItems.gun_uzi.get());
        List<ItemStack> mods = XWeaponModManager.recognizedMods(ntm).stream().filter(m -> {
            String id = BuiltInRegistries.ITEM.getKey(m.getItem()).getPath();
            return id.endsWith("_silencer") || id.endsWith("_stack_mag") || id.endsWith("_skin_saturnite") || id.endsWith("_desh_damage")
                    || id.endsWith("_desh_dura");
        }).toList();
        XWeaponModManager.install(h.getLevel(), ntm, 0, mods.toArray(ItemStack[]::new));
        var mag = (MagazineSingleTypeBase) ((ItemGunBaseNT) ntm.getItem()).getConfig(ntm, 0).getReceivers(ntm)[0].getMagazine(ntm);
        mag.setAmount(ntm, 40);
        ItemGunBaseNT.setWear(ntm, 0, ((ItemGunBaseNT) ntm.getItem()).getConfig(ntm, 0).getDurability(ntm) / 2);
        List<ItemStack> rest = new ArrayList<>();
        ItemStack out = NtmConversions.convert(ntm, rest::add);
        GunState s = Guns.state(out);
        h.assertTrue(s.fitted().stream().map(i -> BuiltInRegistries.ITEM.getKey(i.value()).getPath()).sorted().toList()
                .equals(List.of("desh_damage", "desh_durability", "uzi_saturnite", "uzi_suppressor")), "fitted " + s.fitted());
        h.assertTrue(BuiltInRegistries.ITEM.getKey(s.mag().orElseThrow().item().value()).getPath().equals("mag/uzi_45"),
                "magazine " + s.mag());
        h.assertTrue(rounds(s) == 40, "rounds " + rounds(s));
        h.assertTrue(rest.isEmpty(), "returned " + rest);
        var maintenance = ((GunItem) out.getItem()).def().maintenance();
        for (var role : maintenance.roles()) {
            float c = PartWear.condition(maintenance, s, role);
            h.assertTrue(Math.abs(c - .5F) < .01F, role + " condition " + c);
        }
        h.succeed();
    }

    /** The inventory scan hands the rest to the player. */
    @GameTest(template = "empty_80")
    public static void theScanReturnsWhatDoesNotFit(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        ItemStack ntm = new ItemStack(ModGunItems.gun_uzi.get());
        ItemStack mod = XWeaponModManager.recognizedMods(ntm).stream()
                .filter(m -> BuiltInRegistries.ITEM.getKey(m.getItem()).getPath().endsWith("_caliber_p45")).findFirst().orElseThrow();
        XWeaponModManager.install(h.getLevel(), ntm, 0, mod.copy());
        player.getInventory().setItem(3, ntm);
        player.tickCount = 20;
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(player));
        h.assertTrue(player.getInventory().getItem(3).getItem() instanceof GunItem, "not converted");
        h.assertTrue(player.getInventory().contains(mod), "mod lost");
        h.succeed();
    }

    /** Wherever a recipe uses up an NTM gun, ours is taken too. */
    @GameTest(template = "empty_80")
    public static void upgradeRecipesTakeOurGuns(GameTestHelper h) {
        List<String> bad = new ArrayList<>();
        int uses = 0;
        for (ItemGunBaseNT gun : guns()) {
            ItemStack theirs = new ItemStack(gun);
            ItemStack ours = new ItemStack(NtmArmour.replacements().get(gun));
            for (RecipeHolder<?> r : h.getLevel().getRecipeManager().getRecipes()) {
                for (Ingredient in : r.value().getIngredients()) {
                    if (in.test(theirs)) {
                        uses++;
                        if (!in.test(ours)) {
                            bad.add(r.id() + " refuses " + ours.getItem());
                        }
                    }
                }
            }
            for (var r : PedestalRecipes.recipes()) {
                for (var in : r.input) {
                    if (in != null && PedestalRecipes.matches(in, theirs)) {
                        uses++;
                        if (!PedestalRecipes.matches(in, ours)) {
                            bad.add("pedestal " + r.output + " refuses " + ours.getItem());
                        }
                    }
                }
            }
        }
        // 12 crafting recipes, four of them taking the gun twice, and 10 rituals
        if (uses != 26) {
            bad.add(uses + " uses of a gun");
        }
        check(h, bad);
    }

    @GameTest(template = "empty_80")
    public static void everyPartAndRoundCanBeMade(GameTestHelper h) {
        List<String> bad = new ArrayList<>();
        Set<Item> made = new HashSet<>();
        AnvilRecipes.getConstruction().forEach(r -> r.output.forEach(o -> made.add(o.stack.getItem())));
        Set<ResourceLocation> calibres = new HashSet<>();
        NtmAmmo.itemVariants().values().forEach(v -> calibres.add(Ammo.variant(v).calibre()));
        AmmoPressRecipes.getRecipes().forEach(r -> {
            var v = AmmoItems.variantOf(r.output);
            if (v != null) {
                calibres.add(v.calibre());
            }
        });
        for (Item item : BuiltInRegistries.ITEM) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            if (!id.getNamespace().equals(WfNtm.MOD_ID)) {
                continue;
            }
            if ((item instanceof AttachmentItem || item instanceof PackMagazineItem) && !made.contains(item)) {
                bad.add(id + ": no recipe");
            }
            if (item instanceof PackMagazineItem mag && !calibres.contains(mag.calibre())) {
                bad.add(id + ": no source of " + mag.calibre());
            }
            if (item instanceof GunItem gun && gun.def().feed() instanceof GunDef.Feed.Internal in
                    && in.calibres().stream().noneMatch(calibres::contains)) {
                bad.add(id + ": no source of " + in.calibres());
            }
        }
        check(h, bad);
    }

    /** NTM's ammo container finds ours; a skeleton keeps the NTM gun its AI can fire. */
    @GameTest(template = "empty_80")
    public static void containersAndSkeletonsStillWork(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        ItemStack box = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("hbm", "ammo_container")));
        player.setItemInHand(InteractionHand.MAIN_HAND, box);
        player.getInventory().setItem(5, NtmConversions.convert(new ItemStack(ModGunItems.gun_uzi.get())));
        box.use(h.getLevel(), player, InteractionHand.MAIN_HAND);
        h.assertTrue(player.getInventory().contains(new ItemStack(ModGunItems.gun_uzi.get().defaultAmmo.get())),
                "no rounds from the container");
        var skeleton = EntityType.SKELETON.create(h.getLevel());
        skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ModGunItems.gun_uzi.get()));
        BlockPos at = h.absolutePos(new BlockPos(3, 3, 3));
        skeleton.setPos(at.getX(), at.getY(), at.getZ());
        h.getLevel().addFreshEntity(skeleton);
        h.assertTrue(skeleton.getMainHandItem().getItem() instanceof ItemGunBaseNT, "skeleton was given ours");
        var drop = skeleton.spawnAtLocation(new ItemStack(ModGunItems.gun_uzi.get()));
        h.assertTrue(drop.getItem().getItem() instanceof GunItem, "drop was not converted");
        skeleton.discard();
        drop.discard();
        h.succeed();
    }

    /** A dropped gun drops what it cannot hold beside it, once; the display copy /give makes drops nothing. */
    @GameTest(template = "empty_80")
    public static void droppedGunsDropTheRestOnce(GameTestHelper h) {
        ItemStack ntm = new ItemStack(ModGunItems.gun_uzi.get());
        ItemStack mod = XWeaponModManager.recognizedMods(ntm).stream()
                .filter(m -> BuiltInRegistries.ITEM.getKey(m.getItem()).getPath().endsWith("_caliber_p45")).findFirst().orElseThrow();
        XWeaponModManager.install(h.getLevel(), ntm, 0, mod.copy());
        BlockPos real = h.absolutePos(new BlockPos(3, 3, 3));
        BlockPos fake = h.absolutePos(new BlockPos(12, 3, 3));
        h.getLevel().addFreshEntity(new ItemEntity(h.getLevel(), real.getX(), real.getY(), real.getZ(), ntm.copy()));
        var shown = new ItemEntity(h.getLevel(), fake.getX(), fake.getY(), fake.getZ(), ntm.copy());
        h.getLevel().addFreshEntity(shown);
        shown.makeFakeItem();
        h.runAfterDelay(5, () -> {
            h.assertTrue(mods(h, real, mod) == 1, mods(h, real, mod) + " mods beside the dropped gun");
            h.assertTrue(mods(h, fake, mod) == 0, "the display copy dropped a mod");
            h.succeed();
        });
    }

    private static int mods(GameTestHelper h, BlockPos at, ItemStack mod) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(at).inflate(3),
                e -> ItemStack.isSameItem(e.getItem(), mod)).size();
    }
}
