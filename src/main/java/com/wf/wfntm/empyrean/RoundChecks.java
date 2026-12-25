package com.wf.wfntm.empyrean;

import com.hbm.items.weapon.ItemAmmoArty;
import com.mojang.logging.LogUtils;
import com.wf.combinedassault.indirect.BallisticSolver;
import com.wf.combinedassault.indirect.FireArc;
import com.wf.combinedassault.indirect.FireSolution;
import com.wf.combinedassault.indirect.RoundSpec;
import com.wf.combinedassault.weapon.ordnance.Munitions;
import com.wf.mineassault.fire.Zeroing;
import com.wf.wflib.ammo.api.AmmoItems;
import com.wf.wflib.round.api.KineticPreset;
import com.wf.wflib.round.api.KineticPresets;
import com.wf.wflib.round.api.Rounds;
import com.wf.wfntm.ammo.NtmShells;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Rounds under each planet's gravity and air, and the aim that allows for it. */
final class RoundChecks {
    private static final int TICKS = 40;

    private RoundChecks() {
    }

    static void flight(GameTestHelper helper, ServerLevel level, double gravity, double air) {
        String name = level.dimension().location().getPath();
        PlanetPull pull = PlanetPull.of(level);
        helper.assertTrue(Math.abs(pull.gravity() - gravity) < 1e-6 && Math.abs(pull.air() - air) < 1e-6, name + " pulls " + pull);

        KineticPreset round = KineticPresets.get(ResourceLocation.parse("wflib:12.7x99/ball"));
        Vec3 from = new Vec3(3000.5, 300, 3000.5);
        for (int x = 2990; x < 3120; x += 16) {
            level.getChunk(x >> 4, 3000 >> 4);
        }
        long key = Rounds.launch(level, round, from, new Vec3(2, 0, 0), null, null);
        double x = 0, y = 0, vx = 2, vy = 0;
        for (int i = 0; i < TICKS; i++) {
            helper.assertTrue(Rounds.step(level, key), name + ": the round is gone after " + i);
            x += vx;
            y += vy;
            double kept = Math.max(0, 1 - (1 - round.decay(Math.hypot(vx, vy))) * air);
            vx *= kept;
            vy = vy * kept - round.gravity() * gravity;
        }
        Vec3 flown = Rounds.position(level, key).subtract(from);
        helper.assertTrue(Math.abs(flown.x - x) < 0.01 && Math.abs(flown.y - y) < 0.01, name + ": flew " + flown + ", should be " + x + ", " + y);

        // a rifle zeroed at 60 blocks: from an eye 0.1 over the bore, back on the sight line there
        Zeroing.Flight slow = PlanetPull.aiming(level, () -> Zeroing.Flight.of(round, 5));
        Vec3 aim = new Vec3(1, 0, 0), bore = new Vec3(0, -0.1, 0);
        Vec3 dir = Zeroing.solve(aim, bore, 60, slow).dir();
        Vec3 crossed = shoot(helper, level, round, from.add(bore), dir.scale(5), from.x + 60);
        helper.assertTrue(Math.abs(crossed.y - from.y) < 0.02, name + ": zeroed at 60, passes " + (crossed.y - from.y) + " off");

        // a vehicle's gun
        RoundSpec spec = pull.on(new RoundSpec(5, round.drag(), round.gravity(), round.lifeTicks(), round.quadraticDrag()));
        FireSolution laid = BallisticSolver.solve(spec, 80, 3, FireArc.LOW);
        helper.assertTrue(laid != null, name + ": no solution at 80 blocks");
        double up = laid.elevationDegrees() * Mth.DEG_TO_RAD;
        crossed = shoot(helper, level, round, from, new Vec3(Math.cos(up), Math.sin(up), 0).scale(5), from.x + 80);
        helper.assertTrue(Math.abs(crossed.y - from.y - 3) < 0.1, name + ": laid 3 up at 80, passes " + (crossed.y - from.y));

        // Greg's lob comes down before the shell's life is over
        ItemStack shell = AmmoItems.stack(NtmShells.variant(ItemAmmoArty.ArtilleryShellType.CLASSIC), 1);
        RoundSpec lob = NtmShells.laid(level, Munitions.spec(shell), shell, true);
        if (gravity > 0) {
            for (int range : new int[]{250, 1000, 3000}) {
                FireSolution high = BallisticSolver.solve(lob, range, 0, FireArc.HIGH);
                helper.assertTrue(high != null && high.flightTicks() < Munitions.kinetic(shell).lifeTicks() && high.elevationDegrees() < 89,
                        name + ": lobbed " + range + ": " + high);
            }
        } else {
            helper.assertTrue(lob.muzzleSpeed() > 0, name + ": a shell without a charge");
        }
        LogUtils.getLogger().info("rounds on {}: {} after {} ticks", name, flown, TICKS);
    }

    /** Where a round passes {@code x}. */
    private static Vec3 shoot(GameTestHelper helper, ServerLevel level, KineticPreset round, Vec3 from, Vec3 velocity, double x) {
        long key = Rounds.launch(level, round, from, velocity, null, null);
        Vec3 at = from;
        for (int i = 0; i < 200; i++) {
            helper.assertTrue(Rounds.step(level, key), "the round is gone at " + at);
            Vec3 next = Rounds.position(level, key);
            if (next.x >= x) {
                return at.lerp(next, (x - at.x) / (next.x - at.x));
            }
            at = next;
        }
        throw new IllegalStateException("stopped at " + at);
    }
}
