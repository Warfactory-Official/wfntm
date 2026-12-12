package com.wf.wfntm.missile;

import com.hbm.api.entity.ProjectileHits;
import com.hbm.entity.missile.EntityMissileBaseNT;
import com.hbm.items.ModMissileItems;
import com.hbm.tileentity.bomb.TileEntityLaunchPadBase;
import com.hbm.tileentity.turret.TileEntityTurretBaseNT;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.missile.api.InterceptTarget;
import com.wf.wflib.missile.api.InterceptTargets;
import com.wf.wflib.missile.api.MissileDamage;
import com.wf.wflib.missile.api.MissileEntity;
import com.wf.wflib.missile.api.MissilePresets;
import com.wf.wflib.recon.api.ContactClass;
import dev.golem.core.hook.Verdict;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** NTM ABM -> WFLib interceptor; NTM missiles as WFLib air targets; NTM turrets vs WFLib missiles. */
public final class NtmAirDefence {

    /** NTM ABM top speed 1.5 * 6 b/t = this preset's cruise. */
    private static final ResourceLocation ABM_PRESET = MissilePresets.rl("interceptor_supersonic");
    /** Entity tag on turret-fired projectiles. */
    private static final String TURRET_ROUND = WfNtm.MOD_ID + ".turret_round";

    private NtmAirDefence() {
    }

    public static void init() {
        TileEntityLaunchPadBase.MISSILE_OVERRIDE.register(NtmAirDefence::abm);
        InterceptTargets.ADAPTERS.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_missile"), 0,
                e -> e instanceof EntityMissileBaseNT m && m.canBeSeenBy(null) ? new NtmMissileTarget(m) : null);
        // 1.7 entityAcceptableTarget: targetMachines => descending missiles
        TileEntityTurretBaseNT.TARGET.register((turret, e) ->
                turret.targetMachines && e instanceof MissileEntity m && m.interceptEngageable()
                        && m.getDeltaMovement().y < 0D ? Verdict.ALLOW : Verdict.PASS);
        // WFLib missiles: isPickable only as duds
        ProjectileHits.SHOOTABLE.register(e -> e instanceof MissileEntity);
        TileEntityTurretBaseNT.FIRED.register((turret, projectile) -> projectile.addTag(TURRET_ROUND));
        // hit-scan turrets (Howard, Methusalem, Tauon, Maxwell): no direct entity => AIR_DEFENCE never matches
        TileEntityTurretBaseNT.STRUCK.register((turret, target, amount) -> {
            InterceptTarget t = InterceptTargets.of(target);
            if (t == null || t.interceptClass() != ContactClass.MISSILE || !t.interceptEngageable()) return false;
            t.interceptDamage(amount);
            return true;
        });
        MissileDamage.AIR_DEFENCE.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_turret"), 0,
                source -> source.getDirectEntity() != null && source.getDirectEntity().getTags().contains(TURRET_ROUND));
    }

    @Nullable
    private static Entity abm(TileEntityLaunchPadBase pad, ItemStack stack, Vec3 start,
                              int targetX, int targetZ, @Nullable Entity tracking) {
        if (stack.getItem() != ModMissileItems.missile_anti_ballistic.get()) {
            return null;
        }
        MissileEntity m = MissilePresets.catalogueEntry(ABM_PRESET).build(pad.getLevel(), start);
        m.setModelId(NtmMissiles.model("abm"));
        m.moveTo(start.x, start.y, start.z, 0.0F, 0.0F);
        if (tracking != null) {
            m.interceptor().setLock(tracking.getUUID());
        }
        return m;
    }

    private record NtmMissileTarget(EntityMissileBaseNT missile) implements InterceptTarget {

        @Override
        public Entity interceptEntity() {
            return missile;
        }

        @Override
        public boolean interceptEngageable() {
            return missile.isAlive() && missile.health > 0;
        }

        @Override
        public ContactClass interceptClass() {
            return ContactClass.MISSILE;
        }

        @Override
        public @Nullable UUID interceptControlId() {
            return null;
        }

        @Override
        public @Nullable UUID interceptTeamId() {
            return null;
        }

        @Override
        public void interceptDamage(float amount) {
            missile.hurt(missile.damageSources().generic(), amount);
        }

        @Override
        public void interceptKill() {
            missile.hurt(missile.damageSources().generic(), missile.health);
        }
    }
}
