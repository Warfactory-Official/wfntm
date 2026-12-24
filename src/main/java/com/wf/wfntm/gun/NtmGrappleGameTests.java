package com.wf.wfntm.gun;

import com.wf.mineassault.fire.ServerFire;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.GunState;
import com.wf.mineassault.gun.Guns;
import com.wf.wflib.ammo.api.Ammo;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.ammo.NtmAmmo;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The charge thrower's rope as the server keeps it: where it fixes and what lets it go. Reeling and swinging are client code. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NtmGrappleGameTests {
    private NtmGrappleGameTests() {
    }

    /** Fires one hook down +Z; {@code then} runs once it has landed. */
    private static void cast(GameTestHelper h, java.util.function.BiConsumer<ServerPlayer, List<Vec3>> then) {
        List<Vec3> ropes = new ArrayList<>();
        ServerPlayer player = NtmAmmoFireGameTests.player(h, ropes);
        ItemStack gun = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "gun_charge_thrower")));
        GunState loaded = NtmAmmoFireGameTests.load(((GunItem) gun.getItem()).def(), Guns.state(gun),
                Ammo.variant(NtmAmmo.rl("ct/hook")));
        Guns.set(gun, loaded);
        player.setItemInHand(InteractionHand.MAIN_HAND, gun);
        h.assertTrue(ServerFire.scriptedFire(player).toString().equals("FIRED"), "did not fire");
        h.runAtTickTime(20, () -> {
            then.accept(player, ropes);
            player.discard();
            h.succeed();
        });
    }

    private static void wall(GameTestHelper h) {
        for (int x = 6; x <= 14; x++) {
            for (int y = 1; y <= 8; y++) {
                h.setBlock(new BlockPos(x, y, 20), Blocks.STONE);
            }
        }
    }

    private static void tick(ServerPlayer player) {
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(player));
    }

    /** The hook fixes on the wall where it was aimed, and stays while the thrower is held. */
    @GameTest(template = "empty_80", batch = "grapple_wall")
    public static void grappleFixesWhereAimed(GameTestHelper h) {
        wall(h);
        cast(h, (player, ropes) -> {
            h.assertTrue(ropes.size() == 1, "no rope: " + ropes);
            Vec3 off = ropes.getFirst().subtract(player.getEyePosition());
            h.assertTrue(Math.abs(off.x) < 0.5 && Math.abs(off.y) < 0.5 && Math.abs(off.z - 11.5) < 1,
                    "anchor off the aim: " + off);
            tick(player);
            h.assertTrue(ropes.size() == 1, "let go while still held");
        });
    }

    @GameTest(template = "empty_80", batch = "grapple_stow")
    public static void grappleLetsGoWhenPutAway(GameTestHelper h) {
        wall(h);
        cast(h, (player, ropes) -> {
            h.assertTrue(ropes.size() == 1, "no rope");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
            tick(player);
            h.assertTrue(ropes.isEmpty(), "still roped with the thrower put away");
        });
    }

    @GameTest(template = "empty_80", batch = "grapple_reload")
    public static void grappleLetsGoOnReload(GameTestHelper h) {
        wall(h);
        cast(h, (player, ropes) -> {
            h.assertTrue(ropes.size() == 1, "no rope");
            ItemStack gun = player.getMainHandItem();
            Guns.set(gun, NtmAmmoFireGameTests.load(((GunItem) gun.getItem()).def(), Guns.state(gun),
                    Ammo.variant(NtmAmmo.rl("ct/hook"))));
            tick(player);
            h.assertTrue(ropes.isEmpty(), "still roped after reloading");
        });
    }

    @GameTest(template = "empty_80", batch = "grapple_death")
    public static void grappleLetsGoOnDeath(GameTestHelper h) {
        wall(h);
        cast(h, (player, ropes) -> {
            h.assertTrue(ropes.size() == 1, "no rope");
            player.setHealth(0);
            tick(player);
            h.assertTrue(ropes.isEmpty(), "still roped when dead");
        });
    }

    /** Hooked into a mob the anchor is an offset from it, and its death frees the rope. */
    @GameTest(template = "empty_80", batch = "grapple_mob")
    public static void grappleHoldsAMobUntilItDies(GameTestHelper h) {
        Mob golem = h.spawnWithNoFreeWill(EntityType.IRON_GOLEM, new BlockPos(10, 2, 16));
        golem.setNoGravity(true);
        cast(h, (player, ropes) -> {
            h.assertTrue(ropes.size() == 1 && ropes.getFirst().length() < 3, "not fixed to the mob: " + ropes);
            tick(player);
            h.assertTrue(ropes.size() == 1, "let go of a living mob");
            golem.kill();
            tick(player);
            h.assertTrue(ropes.isEmpty(), "still roped to a dead mob");
        });
    }
}
