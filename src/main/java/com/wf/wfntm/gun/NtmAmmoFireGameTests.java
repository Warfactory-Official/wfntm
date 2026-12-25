package com.wf.wfntm.gun;

import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.common.NeoForge;
import java.util.function.Consumer;
import com.hbm.entity.logic.EntityC130;
import com.hbm.capability.HbmLivingProps;
import com.mojang.authlib.GameProfile;
import com.wf.ahf.stance.AhfStance;
import com.wf.wflib.round.api.KineticPreset;
import com.wf.wflib.round.api.KineticPresets;
import com.wf.wflib.round.api.Rounds;
import net.minecraft.gametest.framework.GameTest;
import com.wf.ahf.stance.StanceRequest;
import com.wf.ahf.stance.Posture;
import com.wf.ahf.stance.Rest;
import com.wf.mineassault.fire.ServerFire;
import com.wf.mineassault.gun.Bolt;
import com.wf.mineassault.gun.CellRef;
import com.wf.mineassault.gun.Cells;
import com.wf.mineassault.gun.GunActions;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.GunLogic;
import com.wf.mineassault.gun.GunState;
import com.wf.mineassault.gun.Guns;
import com.wf.mineassault.gun.MagRef;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.wflib.ammo.api.Ammo;
import com.wf.wflib.ammo.api.AmmoVariant;
import com.wf.wflib.magazine.api.MagContents;
import com.wf.wflib.magazine.api.MagFill;
import com.wf.wflib.magazine.api.Run;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.ammo.NtmAmmo;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** One test per wfntm ammunition: every gun that takes it fires it, and the round does what it is for when it lands. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NtmAmmoFireGameTests {
    private static final Logger LOG = LoggerFactory.getLogger(NtmAmmoFireGameTests.class);
    /** Turret and artillery rounds: no hand gun takes them (the turret tests fire them). */
    private static final Set<String> TURRET = Set.of("240mm", "406mm", "227mm");
    private static final float HEALTH = 1000;
    /** Ammunitions no shipped gun takes: .45 needs NTM's caliber conversion mod (not ported), these energy charges were replaced by capacitors. */
    private static final Set<String> NO_GUN = Set.of("11.43x23/sp", "11.43x23/fmj", "11.43x23/jhp", "11.43x23/ap", "11.43x23/du",
            "ntm_energy/laser", "ntm_energy/laser_overcharge", "ntm_energy/laser_ir", "ntm_energy/lacunae", "ntm_energy/tesla",
            "ntm_energy/aberrator", "imfe/canister"); // the ZOMG takes canisters as its cell

    private NtmAmmoFireGameTests() {
    }

    @GameTestGenerator
    public static List<TestFunction> everyAmmunition() {
        List<ResourceLocation> ids = Ammo.variants().stream().map(AmmoVariant::id)
                .filter(id -> id.getNamespace().equals(WfNtm.MOD_ID) && !id.getPath().endsWith("/base"))
                .sorted().toList();
        return ids.stream().map(id -> {
            String name = "ammo_" + id.getPath().replaceAll("[^a-z0-9]", "_");
            return new TestFunction(name, name, WfNtm.MOD_ID + ":empty_80", Rotation.NONE, 140, 0, true,
                    h -> fire(h, id));
        }).toList();
    }

    private static void fire(GameTestHelper h, ResourceLocation id) {
        AmmoVariant round = Ammo.variant(id);
        List<String> effects = round.effects().stream().map(e -> e.id().getPath()).distinct().toList();
        boolean flight = effects.stream().anyMatch(e -> e.startsWith("c130_"));
        List<Vec3> ropes = new ArrayList<>();
        ServerPlayer player = player(h, ropes);
        if (flight) {
            player.setXRot(-90);
        }

        List<String> guns = new ArrayList<>();
        List<String> refused = new ArrayList<>();
        Map<Item, GunState> takers = new LinkedHashMap<>();
        for (Item item : BuiltInRegistries.ITEM.stream()
                .filter(i -> i instanceof GunItem && BuiltInRegistries.ITEM.getKey(i).getNamespace().equals(WfNtm.MOD_ID))
                .sorted(Comparator.comparing(i -> BuiltInRegistries.ITEM.getKey(i).getPath())).toList()) {
            GunState state = load(((GunItem) item).def(), Guns.state(new ItemStack(item)), round);
            if (state != null) {
                takers.put(item, state);
            }
        }
        if (takers.isEmpty()) {
            h.assertTrue(NO_GUN.contains(id.getPath()) || TURRET.stream().anyMatch(id.getPath()::startsWith),
                    id + ": no gun takes it");
            LOG.info("ammo {}: {}", id, NO_GUN.contains(id.getPath()) ? "no gun (expected)" : "turret only");
            player.discard();
            h.succeed();
            return;
        }

        Mob target = golem(h, new BlockPos(10, 2, 16));
        Mob bystander = golem(h, new BlockPos(13, 2, 16));
        AABB around = new AABB(h.absolutePos(new BlockPos(10, 2, 16))).inflate(120);
        List<EntityType<?>> before = h.getLevel().getEntities((Entity) null, around, e -> true).stream()
                .<EntityType<?>>map(Entity::getType).toList();

        for (var taker : takers.entrySet()) {
            ItemStack stack = new ItemStack(taker.getKey());
            Guns.set(stack, taker.getValue());
            power(player, ((GunItem) taker.getKey()).def());
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            GunActions.topUpInventoryCell(player); // inventory-fed guns seat their cell on the player tick
            ServerFire.forget(player);
            var verdict = ServerFire.scriptedFire(player);
            String gun = BuiltInRegistries.ITEM.getKey(taker.getKey()).getPath();
            (verdict.toString().equals("FIRED") ? guns : refused).add(verdict.toString().equals("FIRED") ? gun : gun + " " + verdict);
        }
        // the rope lives only while the thrower that cast it is held
        List<String> drops = new ArrayList<>();
        boolean[] rope = new boolean[1];
        float[] hurt = new float[2];
        boolean[] seen = new boolean[3];
        // the C-130 spawns 200 b out, where an entity query does not see it until that chunk has loaded
        Consumer<EntityJoinLevelEvent> plane = e -> {
            if (e.getLevel() == h.getLevel() && e.getEntity() instanceof EntityC130 && !drops.contains("hbm:c130")) {
                drops.add("hbm:c130");
            }
        };
        if (flight) {
            NeoForge.EVENT_BUS.addListener(plane);
        }
        h.onEachTick(() -> {
            hurt[0] = Math.max(hurt[0], target.isRemoved() ? HEALTH : HEALTH - target.getHealth());
            hurt[1] = Math.max(hurt[1], bystander.isRemoved() ? HEALTH : HEALTH - bystander.getHealth());
            seen[0] |= target.getRemainingFireTicks() > 0;
            seen[1] |= target.hasEffect(MobEffects.POISON);
            seen[2] |= HbmLivingProps.getPhosphorus(target) > 0;
            rope[0] |= !ropes.isEmpty();
            h.getLevel().getEntities((Entity) null, around, e -> !before.contains(e.getType())).forEach(e -> {
                String type = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
                if (!drops.contains(type)) {
                    drops.add(type);
                }
            });
        });
        h.runAtTickTime(100, () -> {
            NeoForge.EVENT_BUS.unregister(plane);
            List<String> bad = new ArrayList<>();
            if (!refused.isEmpty()) {
                bad.add("did not fire: " + refused);
            }
            boolean harmless = round.damagePerKJ() <= 0;
            if (!flight && !harmless && hurt[0] <= 0) {
                bad.add("target unhurt");
            }
            if (round.explosive() != null && !round.explosive().warhead().getPath().equals("shaped_charge")
                    && !round.explosive().warhead().getPath().equals("fire") && hurt[1] <= 0) {
                bad.add("blast missed the target 3 blocks aside");
            }
            if (effects.contains("ignite") && !flight && !seen[0]) {
                bad.add("target not on fire");
            }
            if (effects.contains("anthrax") && !seen[1]) {
                bad.add("no anthrax poison");
            }
            if (effects.contains("phosphorus") && !seen[2]) {
                bad.add("no phosphorus");
            }
            if (effects.contains("drop_from_sky") && drops.stream().noneMatch(d -> d.startsWith("hbm:"))) {
                bad.add("nothing fell from the sky: " + drops);
            }
            if (flight && drops.stream().noneMatch(d -> d.contains("c130"))) {
                bad.add("no C-130: " + drops);
            }
            if (effects.contains("grapple") && !rope[0]) {
                bad.add("no rope");
            }
            LOG.info("ammo {}: guns {} hurt {} aside {} fire {} effects {} spawned {}{}", id, guns, hurt[0], hurt[1],
                    seen[0], effects, drops, bad.isEmpty() ? "" : " PROBLEMS " + bad);
            target.discard();
            bystander.discard();
            player.discard();
            h.assertTrue(bad.isEmpty(), id + ": " + bad);
            h.succeed();
        });
    }

    /** Quad launcher: aiming, its rocket turns to the crosshair in the air; from the hip, or out of another launcher, it flies on. */
    @GameTest(template = "empty_80", timeoutTicks = 60)
    public static void quadroSteersWhileAiming(GameTestHelper h) {
        boolean aiming = steered(h, "gun_quadro", true), hip = steered(h, "gun_quadro", false),
                other = steered(h, "gun_panzerschreck", true);
        h.assertTrue(aiming && !hip && !other, "turned: aiming " + aiming + ", hip " + hip + ", panzerschreck aiming " + other);
        h.succeed();
    }

    /** A rocket flying along +Z while its shooter looks along +X: does it come round within six ticks? */
    private static boolean steered(GameTestHelper h, String gun, boolean ads) {
        ServerPlayer p = player(h, new ArrayList<>());
        p.setItemInHand(InteractionHand.MAIN_HAND, item(WfNtm.MOD_ID + ":" + gun));
        AhfStance.request(p, new StanceRequest(Posture.STAND, 0, 0, 0, Rest.NONE, ads, 0, 0));
        p.setYRot(-90);
        p.setYHeadRot(-90);
        KineticPreset rocket = KineticPresets.get(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_rocket/he"));
        long key = Rounds.launch(h.getLevel(), rocket, h.absoluteVec(new Vec3(20, 40, 12)), new Vec3(0, 0, 4), p, null);
        for (int i = 0; i < 6; i++) {
            Rounds.step(h.getLevel(), key);
        }
        Vec3 v = Rounds.velocity(h.getLevel(), key);
        Rounds.destroy(h.getLevel(), key);
        p.discard();
        return v.normalize().x > 0.7;
    }

    /** Three rounds of {@code round} loaded and one chambered, null = the gun does not take it. */
    static GunState load(GunDef def, GunState s, AmmoVariant round) {
        ResourceLocation id = round.id();
        if (def.feed() instanceof GunDef.Feed.Internal in) {
            return in.calibres().contains(round.calibre())
                    ? s.withInternal(new MagContents(List.of(new Run(id, 3)), 1)).withChamber(Optional.of(id), Bolt.READY)
                    : null;
        }
        if (def.feed() instanceof GunDef.Feed.Energy energy) {
            if (!id.equals(energy.round())) {
                return null;
            }
            // a gun that seats its battery gets one; inventory-fed ones draw from the player, see power()
            return energy.inventory() ? s : s.withCell(Optional.of(new CellRef(cell(energy))));
        }
        for (ResourceLocation magazine : def.magazines()) {
            ItemStack mag = new ItemStack(BuiltInRegistries.ITEM.get(magazine));
            if (MagFill.isMagazine(mag) && MagFill.fits(MagFill.magazine(mag), id)) {
                return s.withMag(Optional.of(new MagRef(mag.getItemHolder(),
                                new MagContents(List.of(new Run(id, 3)), MagFill.contents(mag).links()), 0)))
                        .withChamber(Optional.of(id), Bolt.READY);
            }
        }
        return null;
    }

    /** What {@code feed} takes: its first item, a stack of it; a creative battery for a gun that takes batteries. */
    static ItemStack cell(GunDef.Feed.Energy feed) {
        return feed.accepts().ids().isEmpty() ? item("hbm:battery_creative")
                : item(feed.accepts().ids().getFirst().toString()).copyWithCount(64);
    }

    /** The ZOMG: two canisters off a stack a reload, ten charged shots, a part-used one handed back and refused by stacks. */
    @GameTest(template = "empty_80", timeoutTicks = 420)
    public static void zomgLoadsTwoCanisters(GameTestHelper h) {
        ServerPlayer p = player(h, new ArrayList<>());
        ItemStack stack = item(WfNtm.MOD_ID + ":gun_zomg");
        GunDef def = ((GunItem) stack.getItem()).def();
        GunDef.Feed.Energy feed = (GunDef.Feed.Energy) def.feed();
        p.setItemInHand(InteractionHand.MAIN_HAND, stack);
        p.getInventory().setItem(9, NtmCells.canisters(5, 0));
        h.assertTrue(GunActions.start(p, GunActions.Kind.RELOAD, -1) == GunActions.Result.STARTED, "no reload");
        h.startSequence().thenIdle(160).thenExecute(() -> {
            GunState s = Guns.state(p.getMainHandItem());
            h.assertTrue(p.getInventory().getItem(9).getCount() == 3, "canisters left: " + p.getInventory().getItem(9));
            h.assertTrue(GunLogic.roundsLeft(def, s) == 10, "shots: " + GunLogic.roundsLeft(def, s));
            for (int i = 0; i < 7; i++) {
                s = GunLogic.consume(def, s).after();
            }
            h.assertTrue(GunLogic.roundsLeft(def, s) == 3 && s.cell().orElseThrow().stack().getCount() == 1, "after seven: " + s.cell());
            Guns.set(p.getMainHandItem(), s);
            h.assertTrue(GunActions.start(p, GunActions.Kind.RELOAD, -1) == GunActions.Result.STARTED, "no second reload");
        }).thenIdle(160).thenExecute(() -> {
            List<ItemStack> loose = p.getInventory().items.stream().filter(NtmCells::canister).toList();
            h.assertTrue(loose.size() == 2 && loose.stream().mapToInt(i -> i.getCount() * NtmCells.canisterShots(i)).sum() == 8,
                    "a full one and one with three shots: " + loose);
            h.assertTrue(loose.stream().anyMatch(i -> i.getMaxStackSize() == 1), "part-used ones stack: " + loose);
            GunState s = Guns.state(p.getMainHandItem());
            for (int i = 0; i < 10; i++) {
                s = GunLogic.consume(def, s).after();
            }
            h.assertTrue(GunLogic.roundsLeft(def, s) == 0 && GunLogic.consume(def, s) == null, "an eleventh shot");
            h.assertTrue(Cells.ENERGY.get(NtmAmmo.rl("imfe_canister")).returned(s.cell().orElseThrow().stack()).isEmpty(), "empties kept");
            p.discard();
        }).thenSucceed();
    }

    static void power(ServerPlayer player, GunDef def) {
        player.getInventory().clearContent();
        if (def.feed() instanceof GunDef.Feed.Energy energy && energy.inventory() && !energy.accepts().ids().isEmpty()) {
            player.getInventory().setItem(9, item(energy.accepts().ids().getFirst().toString()).copyWithCount(64));
        }
    }

    static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)));
    }

    static Mob golem(GameTestHelper h, BlockPos at) {
        Mob golem = h.spawnWithNoFreeWill(EntityType.IRON_GOLEM, at);
        golem.setNoGravity(true);
        golem.getAttribute(Attributes.MAX_HEALTH).setBaseValue(HEALTH);
        golem.setHealth(HEALTH);
        return golem;
    }

    /** A player at z=8 looking down +Z; {@code ropes} collects the anchors of grapple ropes sent to it. */
    public static ServerPlayer player(GameTestHelper h, List<Vec3> ropes) {
        var profile = new GameProfile(UUID.randomUUID(), "wfntm_ammo");
        var player = new ServerPlayer(h.getLevel().getServer(), h.getLevel(), profile, ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(h.getLevel().getServer(), new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(profile, false)) {
            @Override
            public void send(Packet<?> packet, PacketSendListener listener) {
                if (packet instanceof ClientboundCustomPayloadPacket p && p.payload() instanceof NtmGrapple.Sync s) {
                    if (s.on()) {
                        ropes.add(s.anchor());
                    } else {
                        ropes.clear();
                    }
                }
            }

            @Override
            public boolean hasChannel(ResourceLocation id) {
                return true;
            }
        };
        BlockPos pos = h.absolutePos(new BlockPos(10, 2, 8));
        player.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
        player.setYRot(0);
        player.setXRot(0);
        h.getLevel().addFreshEntity(player);
        return player;
    }
}
