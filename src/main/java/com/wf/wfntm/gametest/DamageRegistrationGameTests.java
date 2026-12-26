package com.wf.wfntm.gametest;

import com.hbm.items.weapon.sedna.impl.ItemGunEgon;
import com.mojang.authlib.GameProfile;
import com.wf.ahf.lagcomp.EntityHistory;
import com.wf.ahf.lagcomp.Snapshot;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.gun.NtmLagComp;
import com.wf.wfntm.gun.NtmTau;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * Hit registration under play conditions the angle sweep ({@link EnergyBeamGameTests}) leaves out. A real
 * {@link ServerPlayer} in the level (AHF only records history while one is), so lag compensation runs as in play.
 * <ul>
 * <li>Moving mob, shooter aiming where its client draws it: {@code lag} ticks behind the server (3 = AHF's client
 * interpolation, singleplayer; 5 = the most AHF rewinds without a ping sample). Run raw (no compensation) for the
 * log, then compensated, which must hit every shot.</li>
 * <li>Mob shapes: wide / short / tall / tiny hitboxes, every side.</li>
 * <li>Sustained fire on one mob: every tau shot and every gluon tick must land (no immunity window swallowing hits).</li>
 * </ul>
 * Every miss is told apart by the damage audit: no hit at all, a hit some listener cancelled, or one zeroed.
 */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DamageRegistrationGameTests {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static final int[] LAGS = {0, 3, 5};
    /** Blocks per tick: a walking mob (zombie ~0.23) and a sprinting player (~0.28). */
    private static final double SPEED = 0.26;
    private static final Vec3 TAU_MUZZLE = new Vec3(-0.25, -0.2, 0.6);

    private DamageRegistrationGameTests() {
    }

    // ---- damage audit ----------------------------------------------------------------------------------------------

    /** What the damage events saw of the watched entity since {@link #watch}. */
    static final class Audit {
        int incoming;
        int cancelled;
        int zeroed;
        int applied;
        String cancelledBy = "";

        String verdict(boolean hurt) {
            if (hurt) return "hurt";
            if (incoming == 0) return "no damage event (the trace missed)";
            if (cancelled > 0) return "damage event cancelled" + cancelledBy;
            if (zeroed > 0) return "damage zeroed by a listener";
            return applied > 0 ? "applied but health unchanged" : "event seen, never applied";
        }
    }

    private static int watched = -1;
    private static Audit audit = new Audit();
    private static boolean listening;

    static Audit watch(LivingEntity e) {
        if (!listening) {
            listening = true;
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, true, LivingIncomingDamageEvent.class, ev -> {
                if (ev.getEntity().getId() == watched) audit.incoming++;
            });
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, LivingIncomingDamageEvent.class, ev -> {
                if (ev.getEntity().getId() != watched) return;
                if (ev.isCanceled()) {
                    audit.cancelled++;
                    audit.cancelledBy = " (" + ev.getSource().getMsgId() + ")";
                } else if (ev.getAmount() <= 0) {
                    audit.zeroed++;
                }
            });
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, LivingDamageEvent.Post.class, ev -> {
                if (ev.getEntity().getId() == watched && ev.getNewDamage() > 0) audit.applied++;
            });
        }
        watched = e.getId();
        audit = new Audit();
        return audit;
    }

    // ---- moving mob, shooter aiming where its client draws it ------------------------------------------------------

    @GameTest(template = "empty_80", timeoutTicks = 400, batch = "damage_registration")
    public static void tauHitsAMovingMobWhereTheShooterSeesIt(GameTestHelper helper) {
        moving(helper, "tau", (p, at, viewTick) -> {
            Vec3 origin = p.getEyePosition().add(view(TAU_MUZZLE, p));
            NtmLagComp.during(p, viewTick, () -> NtmTau.fire(p, origin, at.subtract(origin), 1, false));
        });
    }

    @GameTest(template = "empty_80", timeoutTicks = 400, batch = "damage_registration")
    public static void gluonHitsAMovingMobWhereTheShooterSeesIt(GameTestHelper helper) {
        moving(helper, "gluon", (p, at, viewTick) ->
                NtmLagComp.during(p, viewTick, () -> ItemGunEgon.beamTick(p.serverLevel(), p)));
    }

    interface Shot {
        void fire(ServerPlayer p, Vec3 aimedAt, long viewTick);
    }

    /**
     * Per lag, two passes of a mob crossing 8 blocks in front of the shooter (raw: no rewind; comp: rewound to the
     * view tick). One shot per tick at the body centre as drawn {@code lag} ticks ago.
     */
    private static void moving(GameTestHelper helper, String weapon, Shot shot) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = realPlayer(helper, helper.absoluteVec(new Vec3(40, 3, 30)));
        Vec3 start = helper.absoluteVec(new Vec3(36, 3, 38));
        List<String> report = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        // per pass: tick 0 spawn, 1..32 move + shoot, 33 tally
        int[] pass = {0};
        int[] tick = {-2};
        Mob[] mob = new Mob[1];
        List<Vec3> seen = new ArrayList<>();
        int[] shots = {0};
        int[] misses = {0};
        List<String> why = new ArrayList<>();
        helper.onEachTick(() -> {
            if (pass[0] >= LAGS.length * 2) {
                return;
            }
            int lag = LAGS[pass[0] / 2];
            boolean comp = pass[0] % 2 == 1;
            tick[0]++;
            if (tick[0] < 0) {
                return;
            }
            if (tick[0] == 0) {
                mob[0] = still(EntityType.HUSK.create(level), start);
                seen.clear();
                shots[0] = 0;
                misses[0] = 0;
                why.clear();
                return;
            }
            if (tick[0] <= 33) {
                seen.add(mob[0].getBoundingBox().getCenter());
                if (seen.size() > lag) {
                    Vec3 aim = seen.get(seen.size() - 1 - lag);
                    face(p, aim);
                    long now = EntityHistory.broadcastTick(level);
                    Audit a = watch(mob[0]);
                    float before = mob[0].getHealth();
                    if (comp) {
                        Snapshot s = EntityHistory.snapshot(mob[0], now - lag);
                        helper.assertTrue(s != null && s.box().getCenter().distanceTo(aim) < 1e-6, "lag " + lag
                                + " shot " + (shots[0] + 1) + ": history " + (s == null ? "none" : s.box().getCenter())
                                + ", drawn " + aim);
                    }
                    shot.fire(p, aim, comp ? now - lag : now);
                    shots[0]++;
                    if (mob[0].getHealth() >= before) {
                        misses[0]++;
                        if (why.size() < 3) why.add("shot " + shots[0] + ": " + a.verdict(false));
                    }
                    mob[0].setHealth(mob[0].getMaxHealth());
                }
                if (tick[0] <= 32) {
                    mob[0].setPos(mob[0].position().add(SPEED, 0, 0));
                }
                return;
            }
            mob[0].discard();
            String line = String.format("lag %d %s %d/%d missed%s", lag, comp ? "comp" : "raw", misses[0], shots[0],
                    why.isEmpty() ? "" : " " + why);
            report.add(line);
            if (comp && misses[0] > 0) failures.add(line);
            pass[0]++;
            tick[0] = -3;
            if (pass[0] >= LAGS.length * 2) {
                p.discard();
                LOGGER.info("[damage-registration] {} moving mob: {}", weapon, String.join("; ", report));
                helper.assertTrue(failures.isEmpty(), weapon + " (compensated) missed a mob it was aimed at: "
                        + String.join("; ", failures) + " | all passes: " + String.join("; ", report));
                helper.succeed();
            }
        });
    }

    // ---- mob shapes ------------------------------------------------------------------------------------------------

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "damage_registration")
    public static void beamsHurtEveryMobShapeFromEverySide(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = realPlayer(helper, helper.absoluteVec(new Vec3(40, 16, 40)));
        Vec3 eye = p.getEyePosition();
        List<String> missed = new ArrayList<>();
        int cases = 0;
        List<EntityType<? extends Mob>> types = List.of(EntityType.ZOMBIE, EntityType.SPIDER, EntityType.CAVE_SPIDER,
                EntityType.SKELETON, EntityType.CREEPER, EntityType.ENDERMAN, EntityType.IRON_GOLEM, EntityType.SLIME,
                EntityType.CHICKEN, EntityType.PIG, EntityType.WOLF, EntityType.RABBIT, EntityType.RAVAGER);
        for (EntityType<? extends Mob> type : types) {
            for (int size : type == EntityType.SLIME ? new int[]{1, 4} : new int[]{0}) {
                for (boolean baby : type == EntityType.ZOMBIE ? new boolean[]{false, true} : new boolean[]{false}) {
                    for (float yaw = 0; yaw < 360; yaw += 45) {
                        for (float pitch : new float[]{-35, 0, 35}) {
                            for (double range : new double[]{2.5, 7}) {
                                for (String weapon : new String[]{"tau", "gluon"}) {
                                    Mob mob = type.create(level);
                                    if (mob instanceof Slime s) s.setSize(size, true);
                                    if (baby) mob.setBaby(true);
                                    Vec3 centre = eye.add(Vec3.directionFromRotation(pitch, yaw).scale(range));
                                    still(mob, centre.subtract(0, mob.getBbHeight() / 2, 0));
                                    Vec3 at = mob.getBoundingBox().getCenter();
                                    face(p, at);
                                    Audit a = watch(mob);
                                    float before = mob.getHealth();
                                    long now = EntityHistory.broadcastTick(level);
                                    if (weapon.equals("tau")) {
                                        Vec3 origin = p.getEyePosition().add(view(TAU_MUZZLE, p));
                                        NtmLagComp.during(p, now, () -> NtmTau.fire(p, origin, at.subtract(origin), 1, false));
                                    } else {
                                        ItemGunEgon.beamTick(level, p);
                                    }
                                    cases++;
                                    if (mob.getHealth() >= before) {
                                        missed.add(String.format("%s%s %s yaw %.0f pitch %.0f range %.1f: %s",
                                                baby ? "baby " : "", type.toShortString() + (size > 0 ? size : ""),
                                                weapon, yaw, pitch, range, a.verdict(false)));
                                    }
                                    mob.discard();
                                }
                            }
                        }
                    }
                }
            }
        }
        p.discard();
        missed.forEach(m -> LOGGER.info("[damage-registration] shape miss: {}", m));
        helper.assertTrue(missed.isEmpty(), "missed " + missed.size() + "/" + cases + ": "
                + String.join("; ", missed.subList(0, Math.min(10, missed.size()))));
        helper.succeed();
    }

    // ---- sustained fire on one mob ---------------------------------------------------------------------------------

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "damage_registration")
    public static void sustainedFireLandsEveryShot(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = realPlayer(helper, helper.absoluteVec(new Vec3(40, 3, 30)));
        Mob mob = still(EntityType.ZOMBIE.create(level), helper.absoluteVec(new Vec3(40, 3, 36)));
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        mob.setHealth(1000);
        List<String> missed = new ArrayList<>();
        int[] tick = {-2};
        helper.onEachTick(() -> {
            if (++tick[0] < 0 || tick[0] > 60) {
                return;
            }
            if (tick[0] == 60) {
                mob.discard();
                p.discard();
                helper.assertTrue(missed.isEmpty(), "sustained fire missed " + missed.size() + "/60: "
                        + String.join("; ", missed.subList(0, Math.min(10, missed.size()))));
                helper.succeed();
                return;
            }
            Vec3 at = mob.getBoundingBox().getCenter();
            face(p, at);
            Audit a = watch(mob);
            float before = mob.getHealth();
            boolean tau = tick[0] % 4 == 0;  // NTM's tau cadence: a shot every 4 ticks; the gluon between
            if (tau) {
                Vec3 origin = p.getEyePosition().add(view(TAU_MUZZLE, p));
                NtmTau.fire(p, origin, at.subtract(origin), 1, false);
            } else {
                ItemGunEgon.beamTick(level, p);
            }
            if (mob.getHealth() >= before) {
                String probe = "";
                if (!tau) {
                    float[] off = ItemGunEgon.getBeamDirectionOffset(dev.golem.core.world.TimeOfDay.get(level) + 1);
                    ItemGunEgon.Hit h = ItemGunEgon.trace(level, p, ItemGunEgon.changeByAngle(p.getViewVector(1F),
                            off[0], off[1]), 1F);
                    probe = String.format(" [off %.2f,%.2f hit=%s at=%s mobBox=%s eye=%s look=%s]", off[0], off[1],
                            h == null ? "none" : h.entity() == null ? "block" : h.entity().getType().toShortString(),
                            h == null ? "-" : h.location(), mob.getBoundingBox(), p.getEyePosition(), p.getViewVector(1F));
                }
                missed.add("tick " + tick[0] + " " + (tau ? "tau" : "gluon") + ": " + a.verdict(false) + probe);
            }
        });
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------

    /** A real player in the level (AHF records history and lag-compensates only while one is), feet at {@code at}. */
    static ServerPlayer realPlayer(GameTestHelper helper, Vec3 at) {
        ServerLevel level = helper.getLevel();
        GameProfile profile = new GameProfile(UUID.randomUUID(), "wfntm_shooter");
        ServerPlayer p = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), p, CommonListenerCookie.createInitial(profile, false)) {
            @Override
            public void send(Packet<?> packet, @Nullable PacketSendListener listener) {
            }

            @Override
            public boolean hasChannel(ResourceLocation id) {
                return true;
            }
        };
        p.moveTo(at.x, at.y, at.z, 0, 0);
        level.addFreshEntity(p);
        return p;
    }

    /** No AI, no gravity, plenty of health, feet at {@code feet}. */
    private static Mob still(Mob mob, Vec3 feet) {
        mob.setNoAi(true);
        mob.setNoGravity(true);
        mob.setSilent(true);
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        mob.setHealth(1000);
        mob.moveTo(feet.x, feet.y, feet.z, 0, 0);
        mob.level().addFreshEntity(mob);
        return mob;
    }

    private static void face(ServerPlayer p, Vec3 point) {
        Vec3 d = point.subtract(p.getEyePosition());
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90;
        float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG);
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.setYHeadRot(yaw);
        p.yRotO = yaw;
        p.xRotO = pitch;
    }

    private static Vec3 view(Vec3 local, ServerPlayer p) {
        return local.xRot(-p.getXRot() * Mth.DEG_TO_RAD).yRot(-p.getYRot() * Mth.DEG_TO_RAD);
    }
}
