package com.wf.wfntm.gametest;

import com.wf.wflib.round.api.KineticPresets;
import com.wf.wflib.round.api.Rounds;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.gun.NtmAmmoFireGameTests;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.ToDoubleFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** A player's WFLib rounds against NTM's living entities, one at a time. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MobHitGameTests {

    /** NTM's own rules: these take no gunfire. The chopper has its own test. */
    private static final Set<String> IMMUNE = Set.of("entity_ghost", "entity_elder_one", "entity_plastic_bag",
            "entity_mass", "entity_mob_hunter_chopper");
    private static final String CHOPPER = "hbm:entity_mob_hunter_chopper";
    private static final int EACH = 30;

    private MobHitGameTests() {
    }

    @GameTest(template = "empty_80", timeoutTicks = 2400, batch = "ntm_mob_hits")
    public static void roundsHurtEveryNtmMob(GameTestHelper h) {
        List<String> ids = new ArrayList<>();
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            if (id.getNamespace().equals("hbm") && !IMMUNE.contains(id.getPath())
                    && type.create(h.getLevel()) instanceof LivingEntity mob
                    && mob.getClass().getPackageName().matches("com\\.hbm\\.entity\\.(mob|siege).*")) {
                ids.add(id.toString());
            }
        }
        h.assertTrue(ids.size() > 20, "only " + ids.size() + " NTM mobs found");
        List<String> untouched = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            shoot(h, i * EACH + 1, id, "wflib:12.7x99/ball", damage -> {
                if (damage <= 0) {
                    untouched.add(id);
                }
                return damage;
            });
        }
        h.runAfterDelay((long) ids.size() * EACH + 5, () -> {
            h.assertTrue(untouched.isEmpty(), "no damage from a player's round: " + untouched);
            h.succeed();
        });
    }

    @GameTest(template = "empty_80", timeoutTicks = 300, batch = "ntm_chopper")
    public static void onlyExplosivesHurtTheChopper(GameTestHelper h) {
        List<String> wrong = new ArrayList<>();
        shoot(h, 1, CHOPPER, "wflib:12.7x99/ball", damage -> {
            if (damage > 0) {
                wrong.add("bullet did " + damage);
            }
            return damage;
        });
        int i = 1;
        for (String round : new String[] {"wflib:rpg7/heat", "wflib:40x46/he", "wfntm:40x46/he"}) {
            shoot(h, i++ * EACH + 1, CHOPPER, round, damage -> {
                if (damage <= 0) {
                    wrong.add(round + " did nothing");
                }
                return damage;
            });
        }
        h.runAfterDelay((long) i * EACH + 5, () -> {
            h.assertTrue(wrong.isEmpty(), String.join("; ", wrong));
            h.succeed();
        });
    }

    /** At {@code delay}: spawn the mob, fire one round into its middle, then report the health it lost. */
    private static void shoot(GameTestHelper h, long delay, String id, String round, ToDoubleFunction<Float> lost) {
        h.runAfterDelay(delay, () -> {
            var mob = (LivingEntity) BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(id)).create(h.getLevel());
            Vec3 at = Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(40, 8, 60)));
            mob.setPos(at);
            mob.setNoGravity(true);
            if (mob instanceof Mob ai) {
                ai.setNoAi(true);
                ai.setPersistenceRequired();
            }
            h.getLevel().addFreshEntity(mob);
            float max = mob.getHealth();
            var shooter = NtmAmmoFireGameTests.player(h, new ArrayList<>());
            Vec3 aim = at.add(0, mob.getBbHeight() * 0.45, 0);
            Vec3 from = aim.add(0, 0, -mob.getBbWidth() / 2 - 8);
            shooter.setPos(from.x, from.y - 1.6, from.z - 3);
            Rounds.fire(h.getLevel(), KineticPresets.get(ResourceLocation.parse(round)), from, aim.subtract(from), 0,
                    Vec3.ZERO, shooter, null);
            h.runAfterDelay(EACH - 5, () -> {
                lost.applyAsDouble(max - mob.getHealth());
                mob.discard();
                shooter.discard();
            });
        });
    }
}
