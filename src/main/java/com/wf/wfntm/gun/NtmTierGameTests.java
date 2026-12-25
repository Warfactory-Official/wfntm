package com.wf.wfntm.gun;

import com.wf.mineassault.attach.AttachmentItem;
import com.wf.mineassault.attach.Loadout;
import com.wf.mineassault.fire.ServerFire;
import com.wf.mineassault.fire.ShotRules;
import com.wf.mineassault.fire.TriggerInput;
import com.wf.mineassault.gun.GunActions;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.GunLogic;
import com.wf.mineassault.gun.GunState;
import com.wf.mineassault.gun.Guns;
import com.wf.mineassault.pack.Round;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.mineassault.pack.def.Slot;
import com.wf.wflib.ammo.api.Ammo;
import com.wf.wflib.round.api.KineticPreset;
import com.wf.wflib.round.api.KineticPresets;
import com.wf.wflib.round.api.RocketEntity;
import com.wf.wflib.round.api.Rounds;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.ammo.NtmAmmo;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** NTM's material parts: +15% damage however the gun hurts, half the wear. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NtmTierGameTests {
    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();
    private static final float DAMAGE = 1.15F;

    private NtmTierGameTests() {
    }

    private static List<GunItem> guns(String slot) {
        return BuiltInRegistries.ITEM.stream().filter(i -> i instanceof GunItem g && slot(g.def(), slot) != null)
                .map(i -> (GunItem) i).toList();
    }

    private static Slot slot(GunDef def, String key) {
        return def.slots().keySet().stream().filter(s -> s.key().equals(key)).findFirst().orElse(null);
    }

    private static GunState with(GunDef def, GunState s, String key) {
        Slot slot = slot(def, key);
        Item part = BuiltInRegistries.ITEM.get(def.slots().get(slot).accepts().iterator().next());
        return Loadout.attach(def, s, List.of(slot), NtmAttachmentGameTests.mount(part)).state();
    }

    private static boolean near(float got, float want) {
        return Math.abs(got / want - 1) < .002F;
    }

    /** Bullets by their own damage scale; every gun with rounds also hands the factor to their blasts. */
    @GameTest(template = "empty_80")
    public static void damagePartsReachEveryShot(GameTestHelper h) {
        List<String> bad = new ArrayList<>();
        ServerPlayer p = NtmAmmoFireGameTests.player(h, new ArrayList<>());
        p.setXRot(-80);
        List<GunItem> guns = guns("damage");
        for (GunItem gun : guns) {
            GunDef def = gun.def();
            GunState bare = NtmAttachmentGameTests.loaded(def, NtmAttachmentGameTests.strip(def, Guns.state(new ItemStack(gun))));
            GunState better = with(def, bare, "damage");
            if (def.feed() instanceof GunDef.Feed.Cell) {
                continue; // flamers and the tau cannon: damagePartsHeatFlamesAndBeams
            }
            Round round = Round.of(bare.chamber().orElseThrow());
            float a = ShotRules.launch(def, bare, round).damage();
            float b = ShotRules.launch(def, better, round).damage();
            if (a > 0 && !near(b / a, DAMAGE)) {
                bad.add(gun + " x" + b / a);
            }
            if (round.id().getPath().startsWith("capacitor/")) {
                continue; // no blast; the tesla cannon: damagePartsHeatFlamesAndBeams
            }
            ItemStack stack = new ItemStack(gun);
            Guns.set(stack, better);
            p.setItemInHand(InteractionHand.MAIN_HAND, stack);
            ServerFire.forget(p);
            int before = NtmBlastDamage.shots().size();
            String verdict = ServerFire.scriptedFire(p).toString();
            List<Float> shots = NtmBlastDamage.shots();
            if (!verdict.equals("FIRED") || shots.size() <= before || !near(shots.getLast(), DAMAGE)) {
                bad.add(gun + " " + verdict + ", remembered " + shots.subList(Math.min(before, shots.size()), shots.size()));
            }
        }
        p.discard();
        if (guns.size() != 37 || guns("durability").size() != 35) {
            bad.add(guns.size() + " guns take damage parts, " + guns("durability").size() + " durability parts");
        }
        h.assertTrue(bad.isEmpty(), bad.toString());
        h.succeed();
    }

    /** The same rocket, grenade and explosive bullet into the ground beside a golem, and into it, with and without the part. */
    @GameTest(template = "empty_80", timeoutTicks = 200)
    public static void damagePartsReachBlasts(GameTestHelper h) {
        List<String> bad = new ArrayList<>();
        List<Runnable> checks = new ArrayList<>();
        Map<Entity, Float> hurt = new HashMap<>();
        Consumer<LivingIncomingDamageEvent> listener = e -> hurt.merge(e.getEntity(), e.getOriginalAmount(), Math::max);
        NeoForge.EVENT_BUS.addListener(listener);
        int lane = 0;
        for (String id : List.of("ntm_rocket/he", "40x46/he", "12.7x99/he")) {
            for (double aside : new double[]{0, 2}) {
                Mob[] golem = new Mob[2];
                for (int i = 0; i < 2; i++) {
                    BlockPos at = new BlockPos(6 + lane % 4 * 20, 2, 10 + lane / 4 * 20);
                    lane++;
                    h.setBlock(at.below(), Blocks.OBSIDIAN);
                    golem[i] = NtmAmmoFireGameTests.golem(h, at);
                    Vec3 from = golem[i].position().add(aside, aside == 0 ? 4 : 1.5, 0);
                    h.setBlock(at.below().east(2), Blocks.OBSIDIAN);
                    KineticPreset preset = KineticPresets.get(NtmAmmo.rl(id));
                    Vec3 down = new Vec3(0, -1, 0);
                    boolean rocket = id.contains("rocket");
                    Object round = rocket ? RocketEntity.fire(h.getLevel(), preset, from, down, 0, Vec3.ZERO, null, null, null)
                            : (Object) Rounds.launch(h.getLevel(), preset, from, down.scale(preset.muzzleSpeed()), null, null);
                    if (i == 1) {
                        NtmBlastDamage.remember(round, DAMAGE);
                    }
                }
                checks.add(() -> {
                    float a = hurt.getOrDefault(golem[0], 0F), b = hurt.getOrDefault(golem[1], 0F);
                    LOG.info("tier blast {} aside {}: {} -> {}", id, aside, a, b);
                    // a bullet's direct hit is scaled at launch, not by its blast
                    boolean direct = aside == 0 && !id.contains("rocket");
                    if (a <= 0 || !direct && Math.abs(b / a / DAMAGE - 1) > .03F) {
                        bad.add(id + " aside " + aside + ": " + a + " -> " + b);
                    }
                    golem[0].discard();
                    golem[1].discard();
                });
            }
        }
        h.runAtTickTime(60, () -> {
            NeoForge.EVENT_BUS.unregister(listener);
            checks.forEach(Runnable::run);
            h.assertTrue(bad.isEmpty(), bad.toString());
            h.succeed();
        });
    }

    /** Damage the shooter's gun does by itself: flames, tau and lightning. */
    @GameTest(template = "empty_80", timeoutTicks = 400)
    public static void damagePartsHeatFlamesAndBeams(GameTestHelper h) {
        ServerPlayer p = NtmAmmoFireGameTests.player(h, new ArrayList<>());
        Mob golem = NtmAmmoFireGameTests.golem(h, new BlockPos(10, 2, 13));
        Vec3 stand = golem.position();
        Map<String, List<Float>> hurt = new HashMap<>();
        String[] now = {""};
        Consumer<LivingIncomingDamageEvent> listener = e -> {
            if (e.getEntity() == golem) {
                if (!now[0].isEmpty()) {
                    hurt.computeIfAbsent(now[0], k -> new ArrayList<>()).add(e.getAmount());
                }
                e.setCanceled(true); // measured only: eight guns and the fires they leave would kill it
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, listener);
        List<String> guns = List.of("gun_tau", "gun_tesla_cannon", "gun_flamer", "gun_flamer_topaz");
        for (int i = 0; i < guns.size() * 2; i++) {
            String id = guns.get(i / 2);
            boolean part = i % 2 == 1;
            h.runAtTickTime(5 + i * 40, () -> {
                now[0] = id + part;
                golem.setDeltaMovement(Vec3.ZERO); // the last gun's hits push it
                golem.setPos(stand);
                GunItem gun = (GunItem) BuiltInRegistries.ITEM.get(NtmAmmo.rl(id));
                GunDef def = gun.def();
                ItemStack stack = new ItemStack(gun);
                GunState s = NtmAttachmentGameTests.loaded(def, NtmAttachmentGameTests.strip(def, Guns.state(stack)));
                if (def.feed() instanceof GunDef.Feed.Fluid) {
                    s = s.withCell(java.util.Optional.of(new com.wf.mineassault.gun.CellRef(
                            new ItemStack(com.hbm.items.ModAmmoItems.flame_diesel.get()))));
                }
                Guns.set(stack, part ? with(def, s, "damage") : s);
                NtmAmmoFireGameTests.power(p, def);
                p.setItemInHand(InteractionHand.MAIN_HAND, stack);
                GunActions.topUpInventoryCell(p);
                ServerFire.forget(p);
                if (!(def.feed() instanceof GunDef.Feed.Fluid)) {
                    now[0] += ServerFire.scriptedFire(p).toString().equals("FIRED") ? "" : " refused";
                }
            });
            if (id.contains("flamer")) {
                for (int t = 5; t < 25; t++) {
                    int tick = t;
                    h.runAtTickTime(5 + i * 40 + t, () -> trigger(p, tick < 24));
                }
            }
        }
        h.runAtTickTime(5 + guns.size() * 80, () -> {
            NeoForge.EVENT_BUS.unregister(listener);
            List<String> bad = new ArrayList<>();
            for (String id : guns) {
                float a = hurt.getOrDefault(id + false, List.of(0F)).stream().max(Float::compare).orElseThrow();
                float b = hurt.getOrDefault(id + true, List.of(0F)).stream().max(Float::compare).orElseThrow();
                LOG.info("tier {}: {} -> {} of {}", id, a, b, hurt.keySet());
                if (a <= 0 || !near(b / a, DAMAGE)) {
                    bad.add(id + ": " + a + " -> " + b);
                }
            }
            golem.discard();
            p.discard();
            h.assertTrue(bad.isEmpty(), bad.toString());
            h.succeed();
        });
    }

    @GameTest(template = "empty_80")
    public static void durabilityPartsHalveWear(GameTestHelper h) {
        List<String> bad = new ArrayList<>();
        for (GunItem gun : guns("durability")) {
            GunDef def = gun.def();
            GunState bare = NtmAttachmentGameTests.loaded(def, NtmAttachmentGameTests.strip(def, Guns.state(new ItemStack(gun))));
            if (def.feed() instanceof GunDef.Feed.Energy) {
                bare = bare.withCell(java.util.Optional.of(new com.wf.mineassault.gun.CellRef(
                        NtmAmmoFireGameTests.item("hbm:ammo_standard_tau_uranium").copyWithCount(64))));
            }
            float[] worn = new float[2];
            for (int i = 0; i < 2; i++) {
                var shot = GunLogic.fire(def, i == 0 ? bare : with(def, bare, "durability"), 0, 1, true);
                // whole points already on a part, and the share of the next
                worn[i] = shot == null ? 0 : shot.after().wear().points() + shot.after().wear().acc();
            }
            if (!(worn[0] > 0) || Math.abs(worn[1] / worn[0] - .5F) > .02F) {
                bad.add(gun + " " + worn[0] + " -> " + worn[1]);
            }
        }
        h.assertTrue(bad.isEmpty(), bad.toString());
        h.succeed();
    }

    private static void trigger(ServerPlayer p, boolean down) {
        Vec3 muzzle = p.getLookAngle().scale(.5);
        ServerFire.trigger(p, new TriggerInput(false, down, p.level().getGameTime(), 0, 0, (float) muzzle.x, (float) muzzle.y,
                (float) muzzle.z, p.level().getGameTime()));
    }
}
