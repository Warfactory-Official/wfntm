package com.wf.wfntm.grenade;

import com.hbm.entity.grenade.EntityGrenadeBouncyGeneric;
import com.hbm.entity.grenade.EntityGrenadeUniversal;
import com.hbm.items.ModEntityItems;
import com.hbm.items.weapon.grenade.GrenadeData;
import com.hbm.items.weapon.grenade.ItemGrenadeExtra;
import com.hbm.items.weapon.grenade.ItemGrenadeFilling;
import com.hbm.items.weapon.grenade.ItemGrenadeFuze;
import com.hbm.items.weapon.grenade.ItemGrenadeShell;
import com.hbm.items.weapon.grenade.ItemGrenadeUniversal;
import com.mojang.authlib.GameProfile;
import com.wf.mineassault.grenade.GrenadeHandling;
import com.wf.mineassault.grenade.LiveGrenade;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.convert.NtmConversions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

/** NTM grenades as MineAssault hand grenades: conversion, the throw, cooking, and NTM's entity behind it. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NtmGrenadeGameTests {

    private NtmGrenadeGameTests() {
    }

    private static FakePlayer player(GameTestHelper helper, int n) {
        FakePlayer player = FakePlayerFactory.get(helper.getLevel(),
                new GameProfile(new UUID(0x6EAD_0000L, n), "grenadier_" + n));
        BlockPos at = helper.absolutePos(new BlockPos(40, 2, 10 + n * 8));
        player.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        player.getInventory().clearContent();
        player.getInventory().selected = 0;
        return player;
    }

    private static <T extends Entity> List<T> near(FakePlayer player, Class<T> type) {
        return player.level().getEntitiesOfClass(type, new AABB(player.blockPosition()).inflate(30));
    }

    private static ItemStack converted(ItemGrenadeShell.EnumGrenadeShell shell, ItemGrenadeFilling.EnumGrenadeFilling filling,
                                       ItemGrenadeFuze.EnumGrenadeFuze fuze, ItemGrenadeExtra.EnumGrenadeExtra extra) {
        return NtmConversions.convert(ItemGrenadeUniversal.make(shell, filling, fuze, extra));
    }

    /** Every NTM combination converts to an item that reads back the same four parts. */
    @GameTest(template = "empty_80", timeoutTicks = 40, batch = "grenades")
    public static void everyCombinationConvertsAndKeepsItsParts(GameTestHelper helper) {
        int count = 0;
        for (ItemStack ntm : ItemGrenadeUniversal.subItems()) {
            GrenadeData was = ItemGrenadeUniversal.getData(ntm);
            ItemStack out = NtmConversions.convert(ntm);
            helper.assertTrue(out != null && NtmGrenades.data(out).equals(was),
                    "lost: " + was + " -> " + (out == null ? null : NtmGrenades.data(out)));
            helper.assertTrue(out.getMaxStackSize() == was.shell().getStackLimit(), "stack limit of " + was);
            count++;
        }
        helper.assertTrue(count == 475, count + " combinations");
        for (ItemStack stick : List.of(new ItemStack(ModEntityItems.stick_dynamite.get(), 5),
                new ItemStack(BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation
                        .parse("hbm:stick_dynamite_fishing")), 5))) {
            ItemStack out = NtmConversions.convert(stick);
            helper.assertTrue(out != null && out.getCount() == 5, "dynamite " + stick);
        }
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "grenades")
    public static void thrownGrenadeIsNtmsOwnWithTheCookedFuze(GameTestHelper helper) {
        FakePlayer player = player(helper, 1);
        player.setItemInHand(InteractionHand.MAIN_HAND, converted(ItemGrenadeShell.EnumGrenadeShell.STICK,
                ItemGrenadeFilling.EnumGrenadeFilling.HE, ItemGrenadeFuze.EnumGrenadeFuze.S7,
                ItemGrenadeExtra.EnumGrenadeExtra.GLUE));
        GrenadeHandling.command(player, GrenadeHandling.Command.PULL_PIN);
        GrenadeHandling.command(player, GrenadeHandling.Command.RELEASE_SPOON);
        helper.startSequence()
                .thenIdle(20)
                .thenExecute(() -> {
                    GrenadeHandling.command(player, GrenadeHandling.Command.THROW);
                    List<EntityGrenadeUniversal> thrown = near(player, EntityGrenadeUniversal.class);
                    helper.assertTrue(thrown.size() == 1, thrown.size() + " grenades");
                    EntityGrenadeUniversal g = thrown.getFirst();
                    helper.assertTrue(g.getFilling() == ItemGrenadeFilling.EnumGrenadeFilling.HE
                            && g.getExtra() == ItemGrenadeExtra.EnumGrenadeExtra.GLUE, "wrong parts");
                    helper.assertTrue(g.getTimer() >= 19 && g.getTimer() <= 22, "cooked timer " + g.getTimer());
                    helper.assertTrue(g.getDeltaMovement().z > 1.2, "not thrown along the look: " + g.getDeltaMovement());
                    helper.assertTrue(player.getMainHandItem().isEmpty(), "grenade not used up");
                    g.discard();
                })
                .thenSucceed();
    }

    /** A 3 s fuze held too long goes off in the hand; impact and airburst never do. */
    @GameTest(template = "empty_80", timeoutTicks = 140, batch = "grenades")
    public static void onlyTimedFuzesCookOff(GameTestHelper helper) {
        FakePlayer timed = player(helper, 2);
        FakePlayer impact = player(helper, 3);
        timed.setItemInHand(InteractionHand.MAIN_HAND, converted(ItemGrenadeShell.EnumGrenadeShell.FRAG,
                ItemGrenadeFilling.EnumGrenadeFilling.POWDER, ItemGrenadeFuze.EnumGrenadeFuze.S3, null));
        impact.setItemInHand(InteractionHand.MAIN_HAND, converted(ItemGrenadeShell.EnumGrenadeShell.FRAG,
                ItemGrenadeFilling.EnumGrenadeFilling.POWDER, ItemGrenadeFuze.EnumGrenadeFuze.IMPACT, null));
        for (FakePlayer p : List.of(timed, impact)) {
            GrenadeHandling.command(p, GrenadeHandling.Command.PULL_PIN);
            GrenadeHandling.command(p, GrenadeHandling.Command.RELEASE_SPOON);
        }
        helper.startSequence()
                .thenExecuteFor(90, () -> {
                    // fake players do not tick
                    for (FakePlayer p : List.of(timed, impact)) {
                        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(
                                new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(p));
                    }
                })
                .thenExecute(() -> {
                    helper.assertTrue(GrenadeHandling.state(timed) == GrenadeHandling.State.IDLE
                            && timed.getMainHandItem().isEmpty(), "3 s fuze still in hand");
                    helper.assertTrue(GrenadeHandling.state(impact) == GrenadeHandling.State.COOKING,
                            "impact fuze went off in hand: " + GrenadeHandling.state(impact));
                    GrenadeHandling.command(impact, GrenadeHandling.Command.THROW);
                    near(impact, EntityGrenadeUniversal.class).forEach(Entity::discard);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 60, batch = "grenades")
    public static void dynamiteThrowsNtmsStick(GameTestHelper helper) {
        FakePlayer player = player(helper, 4);
        player.setItemInHand(InteractionHand.MAIN_HAND,
                NtmConversions.convert(new ItemStack(ModEntityItems.stick_dynamite.get(), 2)));
        GrenadeHandling.command(player, GrenadeHandling.Command.PULL_PIN);
        GrenadeHandling.command(player, GrenadeHandling.Command.THROW);
        List<EntityGrenadeBouncyGeneric> thrown = near(player, EntityGrenadeBouncyGeneric.class);
        helper.assertTrue(thrown.size() == 1 && thrown.getFirst().getGrenade() == ModEntityItems.stick_dynamite.get(),
                "thrown " + thrown);
        helper.assertTrue(player.getMainHandItem().getCount() == 1, "count " + player.getMainHandItem().getCount());
        thrown.getFirst().discard();
        helper.succeed();
    }

    /** Each filling's own NTM explosion runs from a thrown grenade: it is gone after its fuse. */
    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "grenade_fillings")
    public static void everyFillingDetonates(GameTestHelper helper) {
        FakePlayer player = player(helper, 5);
        // high over the arena: this batch runs alone, and the large fillings reach far
        Vec3 at = player.position().add(0, 40, 30);
        player.moveTo(at.x, at.y, at.z);
        List<EntityGrenadeUniversal> thrown = new java.util.ArrayList<>();
        for (ItemGrenadeFilling.EnumGrenadeFilling filling : ItemGrenadeFilling.EnumGrenadeFilling.values()) {
            ItemStack stack = converted(filling.compatibleShells.iterator().next(), filling,
                    ItemGrenadeFuze.EnumGrenadeFuze.S3, null);
            LiveGrenade live = LiveGrenade.of(((com.wf.mineassault.grenade.GrenadeItem) stack.getItem()).def());
            helper.assertTrue(live != null, "no NTM throw for " + filling);
            live.launch(player, stack, at, Vec3.ZERO, 60);
        }
        thrown.addAll(near(player, EntityGrenadeUniversal.class));
        helper.assertTrue(thrown.size() == ItemGrenadeFilling.EnumGrenadeFilling.values().length, thrown.size() + " thrown");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(thrown.stream().allMatch(Entity::isRemoved),
                        "still live: " + thrown.stream().filter(g -> !g.isRemoved()).map(g -> g.getFilling().name()).toList()))
                .thenSucceed();
    }
}
