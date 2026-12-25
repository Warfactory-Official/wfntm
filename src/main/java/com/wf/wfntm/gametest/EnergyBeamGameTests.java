package com.wf.wfntm.gametest;

import com.hbm.items.weapon.sedna.impl.ItemGunEgon;
import com.mojang.authlib.GameProfile;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.gun.NtmImfe;
import com.wf.wfntm.gun.NtmTau;
import com.wf.wfntm.gun.NtmTesla;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Energy beams (gluon, tau) against a mob from every side: 8 yaws x 5 pitches x 4 ranges (1: muzzle inside the mob) x 5 aim points on the body
 * (centre, head, legs, left / right edge). The shooter looks exactly at the aim point; every case must hurt the mob.
 */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EnergyBeamGameTests {
    private static final float[] YAWS = {0, 45, 90, 135, 180, 225, 270, 315};
    private static final float[] PITCHES = {-60, -30, 0, 30, 60};
    private static final double[] RANGES = {1, 2, 5, 12};
    /** Aim point off the body centre: x = sideways (shooter's right), y = up, metres. */
    private static final double[][] AIMS = {{0, 0}, {0, 0.7}, {0, -0.7}, {-0.25, 0}, {0.25, 0}};
    /** Drawn tau muzzle in the shooter's view frame (MC: +x left, +y up, +z forward). */
    private static final Vec3 TAU_MUZZLE = new Vec3(-0.25, -0.2, 0.6);

    private EnergyBeamGameTests() {
    }

    @GameTest(template = "empty_80", batch = "energy_beams")
    public static void tauChargeSteps(GameTestHelper helper) {
        helper.assertTrue(NtmTau.chargeUnits(0) == 1, "initial charge");
        helper.assertTrue(NtmTau.chargeUnits(9F / 130) == 1, "premature second unit");
        helper.assertTrue(NtmTau.chargeUnits(10F / 130) == 2, "second unit");
        helper.assertTrue(NtmTau.chargeUnits(120F / 130) == 13, "maximum charge");
        helper.assertTrue(NtmTau.chargeUnits(1) == 13, "charge cap");
        Vec3 east = new Vec3(1, 0, 0);
        double shot = NtmTau.push(east, 0, false).x, full = NtmTau.push(east, 1, true).x;
        helper.assertTrue(shot < 0 && full < 4 * shot && full > -0.6, "push: against the shot, a full charge far harder");
        helper.succeed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "energy_beams")
    public static void gluonHurtsAMobFromEveryAngle(GameTestHelper helper) {
        sweep(helper, "gluon", (p, husk) -> ItemGunEgon.beamTick(helper.getLevel(), p));
    }

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "energy_beams")
    public static void tauHurtsAMobFromEveryAngle(GameTestHelper helper) {
        sweep(helper, "tau", (p, husk) -> NtmTau.fire(p, p.getEyePosition().add(view(TAU_MUZZLE, p)), p.getLookAngle(), 1, false));
    }

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "energy_beams")
    public static void chargedTauHurtsAMobFromEveryAngle(GameTestHelper helper) {
        sweep(helper, "charged tau", (p, husk) -> NtmTau.fire(p, p.getEyePosition().add(view(TAU_MUZZLE, p)), p.getLookAngle(), 1, true));
    }

    @GameTest(template = "empty_80", timeoutTicks = 200, batch = "energy_beams")
    public static void teslaHurtsAMobFromEveryAngle(GameTestHelper helper) {
        sweep(helper, "tesla", (p, husk) -> NtmTesla.fire(p, p.getEyePosition().add(view(TAU_MUZZLE, p)), p.getLookAngle(),
                "capacitor/standard"));
    }

    /** The low wavelength capacitor's bolt jumps from the mob it hit to one the shooter never aimed at. */
    @GameTest(template = "empty_80", batch = "energy_beams")
    public static void teslaLowWavelengthJumps(GameTestHelper helper) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "wfntm_beam"));
        Vec3 eye = helper.absoluteVec(new Vec3(40, 16, 40));
        Husk hit = target(helper, eye.add(0, 0, 10)), beside = target(helper, eye.add(8, 0, 10));
        aimAt(p, eye, eye.add(0, 0, 10));
        NtmTesla.fire(p, p.getEyePosition().add(view(TAU_MUZZLE, p)), p.getLookAngle(), "capacitor/ir");
        boolean jumped = hit.getHealth() < 1000 && beside.getHealth() < 1000;
        hit.discard();
        beside.discard();
        p.discard();
        helper.assertTrue(jumped, "aimed-at mob " + hit.getHealth() + ", mob 8 blocks aside " + beside.getHealth());
        helper.succeed();
    }

    /** The ZOMG's beam opens stone after its burn time and no sooner, and never bedrock. */
    @GameTest(template = "empty_80", batch = "energy_beams")
    public static void imfeBeamBurnsThrough(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos stone = helper.absolutePos(new BlockPos(40, 16, 40)), bedrock = stone.east(3);
        level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(bedrock, Blocks.BEDROCK.defaultBlockState());
        float needs = NtmImfe.burnTicks(level, stone, level.getBlockState(stone));
        int took = 0;
        while (level.getBlockState(stone).is(Blocks.STONE) && took < 200) {
            NtmImfe.burn(level, null, stone, Vec3.atCenterOf(stone), new Vec3(0, 0, 1));
            NtmImfe.burn(level, null, bedrock, Vec3.atCenterOf(bedrock), new Vec3(0, 0, 1));
            took++;
        }
        helper.assertTrue(Math.abs(took - needs) <= 1.5F, "stone took " + took + " ticks, not " + needs);
        helper.assertTrue(level.getBlockState(bedrock).is(Blocks.BEDROCK), "bedrock burnt");
        helper.succeed();
    }

    /** The charged shot's crater grows with the charge, drops nothing and stays small. */
    @GameTest(template = "empty_80", batch = "energy_beams")
    public static void imfeShotBlastsACrater(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int[] gone = new int[2];
        for (int k = 0; k < 2; k++) {
            BlockPos wall = helper.absolutePos(new BlockPos(20 + 40 * k, 20, 40));
            List<BlockPos> blocks = BlockPos.betweenClosedStream(wall.offset(-7, -7, 0), wall.offset(7, 7, 7)).map(BlockPos::immutable).toList();
            blocks.forEach(p -> level.setBlockAndUpdate(p, Blocks.STONE.defaultBlockState()));
            NtmImfe.burst(level, null, Vec3.atCenterOf(wall).add(0, 0, -0.5), new Vec3(0, 0, 1), k == 0 ? 0.25F : 1);
            gone[k] = (int) blocks.stream().filter(p -> level.getBlockState(p).isAir()).count();
            helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(wall).inflate(12)).isEmpty(), "the crater dropped items");
        }
        helper.assertTrue(gone[1] > gone[0] && gone[1] >= 4 && gone[1] < 80, "blocks gone at a quarter and a full charge: " + gone[0] + ", " + gone[1]);
        helper.succeed();
    }

    private static void sweep(GameTestHelper helper, String weapon, BiConsumer<ServerPlayer, Husk> fire) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "wfntm_beam"));
        Vec3 eye = helper.absoluteVec(new Vec3(40, 16, 40));
        List<String> missed = new ArrayList<>();
        int cases = 0;
        for (float yaw : YAWS) {
            for (float pitch : PITCHES) {
                for (double range : RANGES) {
                    for (double[] aim : AIMS) {
                        cases++;
                        Vec3 centre = eye.add(Vec3.directionFromRotation(pitch, yaw).scale(range));
                        Husk husk = target(helper, centre);
                        // aim point on the body: sideways relative to the shooter's facing
                        Vec3 right = Vec3.directionFromRotation(0, yaw + 90);
                        Vec3 at = centre.add(right.scale(aim[0])).add(0, aim[1], 0);
                        aimAt(p, eye, at);
                        float before = husk.getHealth();
                        fire.accept(p, husk);
                        if (husk.getHealth() >= before) {
                            missed.add(String.format("yaw %.0f pitch %.0f range %.0f aim %s", yaw, pitch, range,
                                    aim[0] != 0 ? (aim[0] > 0 ? "right" : "left") : aim[1] > 0 ? "head"
                                            : aim[1] < 0 ? "legs" : "centre"));
                        }
                        husk.discard();
                    }
                }
            }
        }
        p.discard();
        helper.assertTrue(missed.isEmpty(), weapon + " missed " + missed.size() + "/" + cases + ": "
                + String.join("; ", missed.subList(0, Math.min(12, missed.size()))));
        helper.succeed();
    }

    /** A still, sun-proof mob with plenty of health, its body centre at {@code centre}. */
    private static Husk target(GameTestHelper helper, Vec3 centre) {
        Husk husk = EntityType.HUSK.create(helper.getLevel());
        husk.setNoAi(true);
        husk.setNoGravity(true);
        husk.setSilent(true);
        husk.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        husk.setHealth(1000);
        husk.moveTo(centre.x, centre.y - husk.getBbHeight() / 2, centre.z, 0, 0);
        helper.getLevel().addFreshEntity(husk);
        return husk;
    }

    private static void aimAt(ServerPlayer p, Vec3 eye, Vec3 at) {
        Vec3 d = at.subtract(eye);
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90;
        float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG);
        p.moveTo(eye.x, eye.y - p.getEyeHeight(), eye.z, yaw, pitch);
        p.setYHeadRot(yaw);
    }

    /** View-frame offset -> world offset for {@code p}'s look. */
    private static Vec3 view(Vec3 local, ServerPlayer p) {
        return local.xRot(-p.getXRot() * Mth.DEG_TO_RAD).yRot(-p.getYRot() * Mth.DEG_TO_RAD);
    }
}
