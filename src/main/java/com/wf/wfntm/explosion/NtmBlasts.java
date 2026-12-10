package com.wf.wfntm.explosion;

import com.hbm.api.event.HbmEvents;
import com.hbm.explosion.vanillant.ExplosionVNT;
import com.hbm.explosion.vanillant.interfaces.IBlockAllocator;
import com.hbm.explosion.vanillant.interfaces.IBlockMutator;
import com.hbm.explosion.vanillant.interfaces.IBlockProcessor;
import com.hbm.explosion.vanillant.interfaces.ICustomDamageHandler;
import com.hbm.explosion.vanillant.interfaces.IDropChanceMutator;
import com.hbm.explosion.vanillant.interfaces.IEntityProcessor;
import com.hbm.explosion.vanillant.interfaces.IEntityRangeMutator;
import com.hbm.explosion.vanillant.interfaces.IExplosionSFX;
import com.hbm.explosion.vanillant.interfaces.IFortuneMutator;
import com.hbm.explosion.vanillant.interfaces.IPlayerProcessor;
import com.hbm.explosion.vanillant.standard.BlockAllocatorStandard;
import com.hbm.explosion.vanillant.standard.BlockAllocatorWater;
import com.hbm.explosion.vanillant.standard.BlockMutatorDebris;
import com.hbm.explosion.vanillant.standard.BlockMutatorFire;
import com.hbm.explosion.vanillant.standard.BlockProcessorNoDamage;
import com.hbm.explosion.vanillant.standard.BlockProcessorStandard;
import com.hbm.explosion.vanillant.standard.CustomDamageHandlerAmat;
import com.hbm.explosion.vanillant.standard.DropChanceMutatorStandard;
import com.hbm.explosion.vanillant.standard.EntityProcessorCross;
import com.hbm.explosion.vanillant.standard.EntityProcessorCrossSmooth;
import com.hbm.explosion.vanillant.standard.EntityProcessorStandard;
import com.hbm.explosion.vanillant.standard.ExplosionEffectAmat;
import com.hbm.explosion.vanillant.standard.ExplosionEffectStandard;
import com.hbm.explosion.vanillant.standard.PlayerProcessorStandard;
import com.wf.wflib.damage.api.DamageClass;
import com.wf.wflib.explosion.api.ExplosionAEF;
import dev.golem.core.world.Protection;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Every NTM VNT blast runs as a WFLib AEF blast. Standard NTM parts -> AEF natives; others run as NTM parts inside
 * the AEF pipeline (seismic/trace, claim filter, AEF ordering). NTM {@link Protection} gate kept on the block set.
 */
public final class NtmBlasts {

    /** Edits (or rebuilds) the translated blast before it runs, e.g. {@code blast.makeShapedCharge(dir)}. */
    @FunctionalInterface
    public interface Override {
        void apply(ExplosionVNT source, ExplosionAEF blast);
    }

    /** Applied in registration order. */
    public static final List<Override> OVERRIDES = new CopyOnWriteArrayList<>();

    private NtmBlasts() {
    }

    public static void init() {
        ExplosionVNT.BACKEND.register(NtmBlasts::explode);
    }

    private static boolean explode(ExplosionVNT vnt) {
        ExplosionAEF aef = translate(vnt);
        for (Override o : OVERRIDES) {
            o.apply(vnt, aef);
        }
        aef.explode();
        HbmEvents.explosion(vnt.world, vnt.posX, vnt.posY, vnt.posZ, vnt.size, vnt.exploder, "vnt", vnt);
        return true;
    }

    public static ExplosionAEF translate(ExplosionVNT vnt) {
        ExplosionAEF aef = new ExplosionAEF(vnt.world, vnt.posX, vnt.posY, vnt.posZ, vnt.size, vnt.exploder);
        IBlockAllocator allocator = vnt.getBlockAllocator();
        IBlockProcessor processor = vnt.getBlockProcessor();
        if (allocator != null && processor != null) {
            aef.setBlockAllocator(gated(vnt, allocator(vnt, allocator)));
            aef.setBlockProcessor(processor(vnt, processor));
        }
        IEntityProcessor entities = vnt.getEntityProcessor();
        IPlayerProcessor players = vnt.getPlayerProcessor();
        if (entities != null && players != null) {
            aef.setEntityProcessor(entities(vnt, entities));
            aef.setPlayerProcessor(players instanceof PlayerProcessorStandard
                    ? new com.wf.wflib.explosion.api.PlayerProcessorStandard()
                    : (e, level, x, y, z, affected) -> players.process(vnt, level, x, y, z, new HashMap<>(affected)));
        }
        IExplosionSFX[] sfx = vnt.getSFX();
        if (sfx != null) {
            com.wf.wflib.explosion.api.IExplosionSFX[] out = new com.wf.wflib.explosion.api.IExplosionSFX[sfx.length];
            for (int i = 0; i < sfx.length; i++) {
                out[i] = sfx(vnt, sfx[i]);
            }
            aef.setSFX(out);
        }
        return aef;
    }

    private static com.wf.wflib.explosion.api.IBlockAllocator allocator(ExplosionVNT vnt, IBlockAllocator a) {
        if (a.getClass() == BlockAllocatorStandard.class && ((BlockAllocatorStandard) a).erosion() == null) {
            return new com.wf.wflib.explosion.api.BlockAllocatorStandard(((BlockAllocatorStandard) a).resolution());
        }
        if (a.getClass() == BlockAllocatorWater.class) {
            return new com.wf.wflib.explosion.api.BlockAllocatorWater(((BlockAllocatorWater) a).resolution());
        }
        return (e, level, x, y, z, size) -> a.allocate(vnt, level, x, y, z, size);
    }

    /** NTM claim/protection gate on top of the AEF WarForge filter. */
    private static com.wf.wflib.explosion.api.IBlockAllocator gated(ExplosionVNT vnt,
                                                                   com.wf.wflib.explosion.api.IBlockAllocator a) {
        return (e, level, x, y, z, size) -> {
            Set<BlockPos> blocks = a.allocate(e, level, x, y, z, size);
            ObjectOpenHashSet<BlockPos> set = blocks instanceof ObjectOpenHashSet<BlockPos> o ? o
                    : new ObjectOpenHashSet<>(blocks);
            Protection.gate(level, vnt.source, Protection.Cause.EXPLOSION).removeDenied(set);
            return set;
        };
    }

    private static com.wf.wflib.explosion.api.IBlockProcessor processor(ExplosionVNT vnt, IBlockProcessor p) {
        if (p.getClass() == BlockProcessorStandard.class && ((BlockProcessorStandard) p).erosion() == null) {
            BlockProcessorStandard std = (BlockProcessorStandard) p;
            var out = new com.wf.wflib.explosion.api.BlockProcessorStandard();
            if (std.chance() != null) {
                out.withChance(chance(vnt, std.chance()));
            }
            if (std.fortune() != null) {
                IFortuneMutator f = std.fortune();
                out.withFortune((e, state, x, y, z) -> f.mutateFortune(vnt, state.getBlock(), x, y, z));
            }
            if (std.convert() != null) {
                out.withBlockEffect(mutator(vnt, std.convert()));
            }
            return out;
        }
        if (p.getClass() == BlockProcessorNoDamage.class) {
            var out = new com.wf.wflib.explosion.standard.BlockProcessorNoDamage();
            IBlockMutator convert = ((BlockProcessorNoDamage) p).convert();
            if (convert != null) {
                out.withBlockEffect(mutator(vnt, convert));
            }
            return out;
        }
        return (e, level, x, y, z, blocks) -> p.process(vnt, level, x, y, z,
                blocks instanceof ObjectOpenHashSet<BlockPos> o ? o : new ObjectOpenHashSet<>(blocks));
    }

    private static com.wf.wflib.explosion.api.IDropChanceMutator chance(ExplosionVNT vnt, IDropChanceMutator c) {
        if (c instanceof DropChanceMutatorStandard std) {
            return new com.wf.wflib.explosion.standard.DropChanceMutatorStandard(std.chance());
        }
        return (e, state, x, y, z, chance) -> c.mutateDropChance(vnt, state.getBlock(), x, y, z, chance);
    }

    private static com.wf.wflib.explosion.api.IBlockMutator mutator(ExplosionVNT vnt, IBlockMutator m) {
        if (m.getClass() == BlockMutatorFire.class) {
            return new com.wf.wflib.explosion.api.BlockMutatorFire();
        }
        if (m.getClass() == BlockMutatorDebris.class) {
            return new com.wf.wflib.explosion.api.BlockMutatorDebris(((BlockMutatorDebris) m).target());
        }
        return new com.wf.wflib.explosion.api.IBlockMutator() {
            @java.lang.Override
            public void mutatePre(ExplosionAEF e, BlockState state,
                                  BlockPos pos) {
                m.mutatePre(vnt, state, pos);
            }

            @java.lang.Override
            public void mutatePost(ExplosionAEF e, BlockPos pos) {
                m.mutatePost(vnt, pos);
            }
        };
    }

    /** Entity damage always through AEF: CA hull, AHF and WFLib damage processing see NTM blasts. */
    private static com.wf.wflib.explosion.api.IEntityProcessor entities(ExplosionVNT vnt, IEntityProcessor p) {
        if (p instanceof EntityProcessorCrossSmooth smooth) {
            var out = new com.wf.wflib.explosion.standard.EntityProcessorCrossSmooth(smooth.nodeDist(),
                    smooth.fixedDamage())
                    .setupPiercing(smooth.pierceDT(), smooth.pierceDR())
                    .setDamageClass(damageClass(smooth.damageClass()));
            return cross(vnt, smooth, out);
        }
        if (p instanceof EntityProcessorCross cross) {
            return cross(vnt, cross, new com.wf.wflib.explosion.api.EntityProcessorCross(cross.nodeDist()));
        }
        if (p instanceof EntityProcessorStandard std) {
            // TODO: NTM Standard = vanilla-style 2x range sweep; AEF has no vanilla-style processor, Cross stands in
            var out = new com.wf.wflib.explosion.api.EntityProcessorCross();
            if (std.allowsSelfDamage()) {
                out.setAllowSelfDamage();
            }
            if (std.range() != null) {
                IEntityRangeMutator range = std.range();
                out.withRange((e, r) -> range.mutateRange(vnt, r));
            }
            if (std.damage() != null) {
                out.withDamageMod(damage(vnt, std.damage()));
            }
            return out;
        }
        return (e, level, x, y, z, size) -> p.process(vnt, level, x, y, z, size);
    }

    private static com.wf.wflib.explosion.api.IEntityProcessor cross(ExplosionVNT vnt, EntityProcessorCross in,
                                                                    com.wf.wflib.explosion.api.EntityProcessorCross out) {
        out.setKnockback(in.knockbackMult());
        if (in.allowsSelfDamage()) {
            out.setAllowSelfDamage();
        }
        if (in.range() != null) {
            IEntityRangeMutator range = in.range();
            out.withRange((e, r) -> range.mutateRange(vnt, r));
        }
        if (in.damage() != null) {
            out.withDamageMod(damage(vnt, in.damage()));
        }
        return out;
    }

    private static com.wf.wflib.explosion.api.ICustomDamageHandler damage(ExplosionVNT vnt, ICustomDamageHandler d) {
        if (d instanceof CustomDamageHandlerAmat amat) {
            return new com.wf.wflib.explosion.api.CustomDamageHandlerAmat(amat.radiation());
        }
        return (e, entity, distanceScaled) -> d.handleAttack(vnt, entity, distanceScaled);
    }

    private static com.wf.wflib.explosion.api.IExplosionSFX sfx(ExplosionVNT vnt, IExplosionSFX fx) {
        if (fx.getClass() == ExplosionEffectStandard.class) {
            return new com.wf.wflib.explosion.standard.ExplosionEffectStandard();
        }
        if (fx.getClass() == ExplosionEffectAmat.class) {
            return new com.wf.wflib.explosion.standard.ExplosionEffectAmat();
        }
        return (e, level, x, y, z, size) -> fx.doEffect(vnt, level, x, y, z, size);
    }

    private static DamageClass damageClass(com.hbm.lib.ModDamageSources.DamageClass ntm) {
        return switch (ntm) {
            case PHYSICAL -> DamageClass.PHYSICAL;
            case FIRE -> DamageClass.FIRE;
            case ELECTRIC -> DamageClass.ELECTRIC;
            case LASER, MICROWAVE, PLASMA -> DamageClass.LASER;
            case EXPLOSIVE, SUBATOMIC, OTHER -> DamageClass.EXPLOSIVE;
        };
    }
}
