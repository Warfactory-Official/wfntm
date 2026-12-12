package com.wf.wfntm.gametest;

import com.mojang.logging.LogUtils;
import com.wf.combinedassault.labs.VehicleLab;
import com.wf.combinedassault.labs.VehicleShots;
import com.wf.combinedassault.pack.CommonAssetsManager;
import com.wf.combinedassault.vehicle.data.BaseVehicleData;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.round.api.KineticPreset;
import com.wf.wflib.round.api.KineticPresets;
import com.wf.wflib.round.api.RocketEntity;
import com.wf.wflib.round.api.Rounds;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** TEMP probe: hits to destroy each turret. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ToughnessProbeGameTests {

    private static final BlockPos AT = new BlockPos(40, 1, 40);
    private static final String[] LAB = {"wflib:5.56x45/ap", "wflib:5.56x45/ball", "wflib:12.7x99/ap", "wflib:12.7x99/ball"};
    private static final double[][] RPG_ASPECTS = {{90, 5}, {0, 5}, {180, 5}, {270, 20}, {45, 10}, {135, 10}, {225, 10}, {315, 10}};

    private ToughnessProbeGameTests() {
    }

    private record Hp(float hull, float part) {
    }

    private static Hp hp(AbstractVehicle v) {
        return new Hp(v.getMaxHealth(), v.getPartUnit("turret").orElseThrow().getMaxHealth());
    }

    private static String lab(ServerLevel level, BaseVehicleData data, AbstractVehicle v, String round) {
        KineticPreset preset = KineticPresets.get(ResourceLocation.parse(round));
        double hull = 0, part = 0, n = 0;
        Map<String, Integer> verdicts = new TreeMap<>();
        List<String> odd = new ArrayList<>();
        for (int az = 0; az < 360; az += 30) {
            for (int el = 0; el <= 30; el += 15) {
                VehicleLab.Shot shot = VehicleLab.aim(level, data.getVehicleId(), v, round, az, el, 25);
                Vec3 vel = shot.dir().normalize().scale(shot.speed());
                VehicleShots.Result s = VehicleShots.shoot(level, shot.rig(), shot.ray(), vel, Rounds.threat(preset, vel),
                        Rounds.impactDamage(preset, vel));
                verdicts.merge(s.verdict(), 1, Integer::sum);
                if (s.verdict().equals("MISS")) {
                    continue;
                }
                n++;
                hull += s.hullDamage();
                part += s.partDamage();
                if (!s.verdict().equals("OVERMATCH") && !s.verdict().equals("PENETRATION") && odd.size() < 3) {
                    odd.add(String.format("az%d el%d %s face=%s zone=%s plate=%s part=%s nom=%.1f los=%.1f pen=%.1f inc=%.0f",
                            az, el, s.verdict(), s.face(), s.zone(), s.plate(), s.struckPart(), s.nominal(), s.los(),
                            s.pen(), s.incidence()));
                }
            }
        }
        double mh = hull / Math.max(n, 1), mp = part / Math.max(n, 1);
        Hp hp = hp(v);
        return String.format("%s hull/hit=%.2f part/hit=%.2f => kill hull %.0f / part %.0f hits %s %s", round, mh, mp,
                0.85 * hp.hull / mh, 0.85 * hp.part / mp, verdicts, odd);
    }

    /** Parallel-ray grid through the hull aim, 36 aspects: mean part damage per hit on each struck part. */
    private static String weak(ServerLevel level, BaseVehicleData data, AbstractVehicle v, String round) {
        KineticPreset preset = KineticPresets.get(ResourceLocation.parse(round));
        Map<String, double[]> parts = new TreeMap<>();
        for (int az = 0; az < 360; az += 30) {
            for (int el = 0; el <= 40; el += 20) {
                VehicleLab.Shot shot = VehicleLab.aim(level, data.getVehicleId(), v, round, az, el, 25);
                Vec3 dir = shot.dir().normalize();
                Vec3 u = Math.abs(dir.y) > 0.9 ? new Vec3(1, 0, 0) : dir.cross(new Vec3(0, 1, 0)).normalize();
                Vec3 w = dir.cross(u).normalize();
                Vec3 centre = shot.ray().start().add(dir.scale(shot.ray().end().subtract(shot.ray().start()).length() / 2));
                Vec3 vel = dir.scale(shot.speed());
                for (double a = -2.5; a <= 2.5; a += 0.12) {
                    for (double b = -1.5; b <= 3.5; b += 0.12) {
                        Vec3 aim = centre.add(u.scale(a)).add(w.scale(b));
                        VehicleShots.Ray ray = VehicleShots.ray(shot.rig(), aim, az, el);
                        if (ray.hit() == null) {
                            continue;
                        }
                        VehicleShots.Result s = VehicleShots.shoot(level, shot.rig(), ray, vel, Rounds.threat(preset, vel),
                                Rounds.impactDamage(preset, vel));
                        double[] t = parts.computeIfAbsent(s.struckPart().isEmpty() ? "-" : s.struckPart(), k -> new double[3]);
                        t[0]++;
                        t[1] += s.partDamage();
                        t[2] += s.hullDamage();
                    }
                }
            }
        }
        StringBuilder out = new StringBuilder(round);
        parts.forEach((part, t) -> {
            var unit = v.getPartUnit(part);
            double mean = t[1] / t[0];
            out.append(String.format(" | %s n=%.0f part/hit=%.2f hull/hit=%.2f", part, t[0], mean, t[2] / t[0]));
            if (unit.isPresent() && mean > 0) {
                out.append(String.format(" break=%.1f", 0.85 * unit.get().getMaxHealth() / mean));
            }
        });
        return out.toString();
    }

    private static void probe(GameTestHelper helper, String id) {
        ServerLevel level = helper.getLevel();
        BaseVehicleData data = CommonAssetsManager.vehicleDataManager()
                .getVehicleData(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, id)).orElseThrow();
        BlockPos abs = helper.absolutePos(AT);
        Vec3 base = new Vec3(abs.getX() + 0.5, abs.getY(), abs.getZ() + 0.5);
        List<String> out = new ArrayList<>();
        AbstractVehicle[] v = new AbstractVehicle[1];
        int[] aspect = {0};
        int[] fired = {0, 0};
        Runnable[] shoot = new Runnable[1];
        Runnable[] next = new Runnable[1];
        shoot[0] = () -> {
            if (v[0].isDestroyed() || fired[0] >= 8) {
                double[] a = RPG_ASPECTS[aspect[0] - 1];
                out.add(String.format("rpg7/heat az%.0f el%.0f fired=%d landed=%d destroyed=%s", a[0], a[1], fired[0],
                        fired[1], v[0].isDestroyed()));
                v[0].discard();
                next[0].run();
                return;
            }
            double[] a = RPG_ASPECTS[aspect[0] - 1];
            float before = v[0].getPartUnit("turret").orElseThrow().getHealth() + v[0].getHealth();
            VehicleLab.Shot shot = VehicleLab.aim(level, data.getVehicleId(), v[0], "wflib:rpg7/heat", a[0], a[1], 25);
            if (shot.ray().hit() == null) {
                fired[0] = 99;
                helper.runAfterDelay(1, shoot[0]);
                return;
            }
            Vec3 dir = shot.dir().normalize();
            Vec3 start = shot.ray().hit().point().subtract(dir.scale(25));
            ArmorStand shooter = new ArmorStand(level, start.x, start.y, start.z);
            shooter.setInvisible(true);
            shooter.setNoGravity(true);
            level.addFreshEntity(shooter);
            RocketEntity.fire(level, KineticPresets.get(ResourceLocation.parse("wflib:rpg7/heat")), start, dir, 0,
                    Vec3.ZERO, shooter, null, null);
            fired[0]++;
            helper.runAfterDelay(30, () -> {
                shooter.discard();
                if (v[0].isDestroyed() || v[0].getPartUnit("turret").orElseThrow().getHealth() + v[0].getHealth() < before - 50) {
                    fired[1]++;
                }
                shoot[0].run();
            });
        };
        next[0] = () -> {
            if (aspect[0] == RPG_ASPECTS.length) {
                Hp hp = hp(v[0]);
                LogUtils.getLogger().info("TURRET {} hull {} part {}\n  {}", id, hp.hull, hp.part, String.join("\n  ", out));
                helper.succeed();
                return;
            }
            aspect[0]++;
            fired[0] = 0;
            fired[1] = 0;
            v[0] = data.construct(level, base, 0, 0);
            v[0].setDisplayId(data.getVehicleId());
            level.addFreshEntity(v[0]);
            helper.runAfterDelay(20, () -> {
                if (aspect[0] == 1) {
                    for (String round : LAB) {
                        out.add(lab(level, data, v[0], round));
                    }
                    for (String round : new String[]{"wflib:5.56x45/ap", "wflib:12.7x99/ap"}) {
                        out.add(weak(level, data, v[0], round));
                    }
                }
                shoot[0].run();
            });
        };
        next[0].run();
    }

    @GameTest(template = "empty_80", timeoutTicks = 4000, batch = "tough_a")
    public static void toughSentry(GameTestHelper h) { probe(h, "sentry"); }

    @GameTest(template = "empty_80", timeoutTicks = 4000, batch = "tough_a")
    public static void toughChekhov(GameTestHelper h) { probe(h, "chekhov"); }

    @GameTest(template = "empty_80", timeoutTicks = 4000, batch = "tough_a")
    public static void toughFriendly(GameTestHelper h) { probe(h, "friendly"); }

    @GameTest(template = "empty_80", timeoutTicks = 4000, batch = "tough_a")
    public static void toughFritz(GameTestHelper h) { probe(h, "fritz"); }

    @GameTest(template = "empty_80", timeoutTicks = 4000, batch = "tough_a")
    public static void toughMaxwell(GameTestHelper h) { probe(h, "maxwell"); }

    @GameTest(template = "empty_80", timeoutTicks = 4000, batch = "tough_a")
    public static void toughTauon(GameTestHelper h) { probe(h, "tauon"); }

    @GameTest(template = "empty_80", timeoutTicks = 4000, batch = "tough_a")
    public static void toughHoward(GameTestHelper h) { probe(h, "howard"); }

    @GameTest(template = "empty_80", timeoutTicks = 4000, batch = "tough_a")
    public static void toughJeremy(GameTestHelper h) { probe(h, "jeremy"); }

    @GameTest(template = "empty_80", timeoutTicks = 4000, batch = "tough_a")
    public static void toughRichard(GameTestHelper h) { probe(h, "richard"); }

    @GameTest(template = "empty_80", timeoutTicks = 4000, batch = "tough_a")
    public static void toughArty(GameTestHelper h) { probe(h, "arty"); }

    @GameTest(template = "empty_80", timeoutTicks = 4000, batch = "tough_a")
    public static void toughHimars(GameTestHelper h) { probe(h, "himars"); }

    @GameTest(template = "empty_80", timeoutTicks = 4000, batch = "tough_a")
    public static void toughSentryDamaged(GameTestHelper h) { probe(h, "sentry_damaged"); }

    @GameTest(template = "empty_80", timeoutTicks = 4000, batch = "tough_a")
    public static void toughHowardDamaged(GameTestHelper h) { probe(h, "howard_damaged"); }
}
