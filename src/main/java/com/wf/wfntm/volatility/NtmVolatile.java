package com.wf.wfntm.volatility;

import com.hbm.blocks.ModFluidNetBlocks;
import com.hbm.blocks.generic.RedBarrel;
import com.hbm.blocks.machine.BlockFluidBarrel;
import com.hbm.blocks.machine.MachineExplosionDamage;
import com.hbm.blocks.multiblock.BlockMultiblockCell;
import com.hbm.blocks.multiblock.BlockMultiblockCore;
import com.hbm.blocks.multiblock.MultiblockSurface;
import com.hbm.entity.projectile.EntityChemical;
import com.hbm.explosion.vanillant.ExplosionVNT;
import com.hbm.explosion.vanillant.IBlockExplodedVNT;
import com.hbm.explosion.vanillant.standard.BlockMutatorFire;
import com.hbm.explosion.vanillant.standard.BlockProcessorStandard;
import com.hbm.explosion.vanillant.standard.EntityProcessorCross;
import com.hbm.inventory.fluid.FluidCombustion;
import com.hbm.inventory.fluid.FluidType;
import com.hbm.inventory.fluid.Fluids;
import com.hbm.inventory.fluid.tank.FluidTankNTM;
import com.hbm.inventory.fluid.trait.FluidTraitSimple;
import com.hbm.tileentity.machine.TileEntityMachineFluidTank;
import com.hbm.tileentity.machine.TileEntityMachineGiantTank;
import com.hbm.tileentity.machine.storage.TileEntityBarrel;
import com.hbm.util.Owners;
import com.wf.wflib.compat.api.WarforgeCompat;
import com.wf.wflib.explosion.api.ExplosionAEF;
import com.wf.wflib.explosion.api.ExplosionCreator;
import com.wf.wflib.fire.api.FireLingeringEntity;
import com.wf.wflib.fire.api.FireType;
import com.wf.wflib.round.api.KineticPreset;
import com.wf.wflib.round.api.event.RoundImpactEvent;
import com.wf.wflib.round.api.event.RoundPierceEvent;
import com.wf.wfntm.balefire.NtmBalefire;
import com.wf.wfntm.explosion.NtmBlasts;
import com.wf.wfntm.fire.NtmFire;
import com.wf.wfntm.mixin.CompatBlockInvoker;
import dev.golem.core.world.Protection;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Fuel drums, fluid barrels and tanks burst when a blast or a bullet reaches them: a blast scaled to the fuel inside,
 * then the fluid itself thrown out ({@link EntityChemical}) and burning where it lands. Other NTM explosives get the
 * reaction NTM gives them, which WFLib's block stage skips.
 */
public final class NtmVolatile {
    /** Below this (mB) a container just breaks. */
    private static final int MIN_FUEL = 250;
    private static final int DRUM_FUEL = 8000;
    /** Fuel goes off this many blast sizes away, broken or not: a tank's wall outlasts TNT. */
    private static final double REACH = 1.5, MIN_REACH = 1.5, MAX_REACH = 10.0;
    /** Per level and tick; the rest of a chain waits. */
    private static final int BURSTS_PER_TICK = 3;
    /** A round of this energy (J) always holes a tank: .50 BMG at the muzzle. */
    private static final double SURE_HIT_ENERGY = 18000.0;

    private record Burst(ServerLevel level, BlockPos core, Vec3 at, FluidType fluid, int amount,
                         @Nullable Entity exploder, @Nullable UUID faction, long due) {
    }

    private static final List<Burst> PENDING = new ArrayList<>();

    private NtmVolatile() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, NtmVolatile::vanillaBlast);
        NeoForge.EVENT_BUS.addListener(LevelTickEvent.Post.class, NtmVolatile::tick);
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, e -> PENDING.clear());
        NeoForge.EVENT_BUS.addListener(RoundImpactEvent.class, e -> shot(e.level(), e.preset(), e.hit(), e.velocity()));
        NeoForge.EVENT_BUS.addListener(RoundPierceEvent.class, e -> {
            if (e.pass().exited()) {
                shot(e.level(), e.preset(), e.entry(), e.velocity());
            }
        });
    }

    //: what sets it off ---------------------------------------------------------------------------

    /** Before a WFLib blast runs. */
    public static void reach(ExplosionAEF blast, ServerLevel level) {
        reach(level, new Vec3(blast.posX, blast.posY, blast.posZ), blast.size, blast::inBlastShape, blast.compat,
                blast.exploder, blast.igniterFaction(), true);
    }

    private static void reach(ServerLevel level, Vec3 from, float size, Predicate<Vec3> shape, Explosion blast,
                              @Nullable Entity exploder, @Nullable UUID faction, boolean others) {
        double reach = Mth.clamp(size * REACH, MIN_REACH, MAX_REACH);
        List<BlockPos> found = new ArrayList<>();
        BlockPos min = BlockPos.containing(from.subtract(reach, reach, reach));
        BlockPos max = BlockPos.containing(from.add(reach, reach, reach));
        SectionPos lo = SectionPos.of(min), hi = SectionPos.of(max);
        SectionPos.betweenClosedStream(lo.x(), lo.y(), lo.z(), hi.x(), hi.y(), hi.z()).forEach(s -> {
            LevelChunk chunk = level.getChunkSource().getChunkNow(s.x(), s.z());
            int index = level.getSectionIndexFromSectionY(s.y());
            if (chunk == null || index < 0 || index >= chunk.getSectionsCount()) {
                return;
            }
            LevelChunkSection section = chunk.getSection(index);
            if (!section.maybeHas(NtmVolatile::candidate)) {
                return;
            }
            for (BlockPos p : BlockPos.betweenClosed(
                    Math.max(min.getX(), s.minBlockX()), Math.max(min.getY(), s.minBlockY()), Math.max(min.getZ(), s.minBlockZ()),
                    Math.min(max.getX(), s.maxBlockX()), Math.min(max.getY(), s.maxBlockY()), Math.min(max.getZ(), s.maxBlockZ()))) {
                Vec3 to = Vec3.atCenterOf(p);
                if (candidate(section.getBlockState(p.getX() & 15, p.getY() & 15, p.getZ() & 15))
                        && to.distanceToSqr(from) <= reach * reach && shape.test(to) && open(level, from, p, to)) {
                    found.add(p.immutable());
                }
            }
        });
        if (found.isEmpty()) {
            return;
        }
        WarforgeCompat.filterClaimProtected(level, faction, found);
        Protection.gate(level, Protection.Source.of(exploder), Protection.Cause.EXPLOSION).removeDenied(found);
        for (BlockPos p : found) {
            BlockState state = level.getBlockState(p);
            // an empty tank or a refinery is torn only by a blast that breaks blocks
            hit(level, p, state, blast, exploder, faction, others && !machine(state));
        }
    }

    private static boolean open(ServerLevel level, Vec3 from, BlockPos pos, Vec3 to) {
        if (from.distanceToSqr(to) <= MIN_REACH * MIN_REACH) {
            return true;
        }
        BlockHitResult clip = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                CollisionContext.empty()));
        return clip.getType() == HitResult.Type.MISS || clip.getBlockPos().equals(pos);
    }

    /** Vanilla blasts give NTM's own explosives their reaction already: only the fuel is taken here. */
    private static void vanillaBlast(ExplosionEvent.Detonate event) {
        Explosion blast = event.getExplosion();
        if (!(event.getLevel() instanceof ServerLevel level) || !blast.interactsWithBlocks()
                || blast.getBlockInteraction() == Explosion.BlockInteraction.TRIGGER_BLOCK) {
            return;
        }
        Entity source = blast.getDirectSourceEntity();
        event.getAffectedBlocks().removeIf(p -> hit(level, p, level.getBlockState(p), blast, source, null, false));
        reach(level, blast.center(), blast.radius(), to -> true, blast, source, null, false);
    }

    private static void shot(ServerLevel level, KineticPreset round, BlockHitResult hit, Vec3 velocity) {
        BlockPos pos = hit.getBlockPos();
        BlockState state = level.getBlockState(pos);
        if (!candidate(state) || !Protection.mayAlter(level, pos, Protection.Source.NONE, Protection.Cause.EXPLOSION)) {
            return;
        }
        double energy = 0.5 * round.mass() * velocity.lengthSqr() * 400.0;
        boolean burning = round.effects().stream().anyMatch(b -> b.id().getPath().equals("ignite"));
        if (RedBarrel.isFlammable(state.getBlock()) || burning
                || level.random.nextDouble() < energy / SURE_HIT_ENERGY) {
            hit(level, pos, state, new Object(), null, null, false);
        }
    }

    //: what it does -------------------------------------------------------------------------------

    private static boolean candidate(BlockState state) {
        Block b = state.getBlock();
        return b instanceof IBlockExplodedVNT || b instanceof BlockFluidBarrel || b instanceof BlockMultiblockCell
                || b instanceof BlockMultiblockCore;
    }

    private static boolean machine(BlockState state) {
        return state.getBlock() instanceof BlockMultiblockCell || state.getBlock() instanceof BlockMultiblockCore;
    }

    /**
     * @param blast  identity of the blast (a tank is torn once per blast, however many of its cells are hit)
     * @param others NTM's other explosives react too
     * @return the block took care of itself: do not break it
     */
    public static boolean hit(ServerLevel level, BlockPos pos, BlockState state, Object blast,
                              @Nullable Entity exploder, @Nullable UUID faction, boolean others) {
        if (!candidate(state)) {
            return false;
        }
        BlockPos core = machine(state) ? MultiblockSurface.coreOfAny(level, pos) : pos;
        if (core == null) {
            return false;
        }
        core = core.immutable();
        BlockState coreState = level.getBlockState(core);
        Block block = coreState.getBlock();
        BlockEntity be = level.getBlockEntity(core);
        Vec3 at = Vec3.atCenterOf(core);
        if (RedBarrel.isFlammable(block)) {
            level.removeBlock(core, false);
            schedule(level, core, at, drumFuel(block), DRUM_FUEL, exploder, faction);
            return true;
        }
        if (be instanceof TileEntityMachineFluidTank tank) {
            if (tank.lastExplosion == blast) {
                return true;
            }
            if (volatileFuel(tank.tank)) {
                FluidType fluid = tank.tank.getTankType();
                int fill = tank.tank.getFill();
                // torn open, a quarter stays in to leak and burn as NTM has it; hit again it goes up with the rest
                int out = tank.hasExploded ? fill : fill - fill / 4;
                MachineExplosionDamage.hit(level, core, blast, exploder);
                tank.tank.setFill(fill - out);
                schedule(level, core, at.add(0, 1, 0), fluid, out, exploder, faction);
                return true;
            }
        } else if (be instanceof TileEntityBarrel barrel && volatileFuel(barrel.tank)) { // the orbus is one too
            return emptied(level, core, at, barrel.tank, exploder, faction);
        } else if (be instanceof TileEntityMachineGiantTank tank && volatileFuel(tank.tankNew)) {
            return emptied(level, core, at.add(0, 1, 0), tank.tankNew, exploder, faction);
        }
        return others && blast instanceof Explosion compat && block instanceof IBlockExplodedVNT
                && block instanceof CompatBlockInvoker reacting
                && reacting.wfntm$onExplosion(coreState, level, core, compat, (stack, p) -> Block.popResource(level, p, stack));
    }

    private static boolean emptied(ServerLevel level, BlockPos core, Vec3 at, FluidTankNTM tank,
                                   @Nullable Entity exploder, @Nullable UUID faction) {
        FluidType fluid = tank.getTankType();
        int fill = tank.getFill();
        tank.setFill(0);
        level.removeBlock(core, false);
        schedule(level, core, at, fluid, fill, exploder, faction);
        return true;
    }

    private static boolean volatileFuel(FluidTankNTM tank) {
        FluidType fluid = tank.getTankType();
        return tank.getFill() >= MIN_FUEL
                && (FluidCombustion.isFlammable(fluid) || FluidCombustion.getCombustible(fluid) != null);
    }

    private static FluidType drumFuel(Block drum) {
        return drum == ModFluidNetBlocks.pink_barrel.get() ? Fluids.KEROSENE : Fluids.GASOLINE;
    }

    private static void schedule(ServerLevel level, BlockPos core, Vec3 at, FluidType fluid, int amount,
                                 @Nullable Entity exploder, @Nullable UUID faction) {
        PENDING.add(new Burst(level, core, at, fluid, amount, exploder, faction,
                level.getGameTime() + 2 + level.random.nextInt(6)));
    }

    /** NTM's own drum detonation (fire beside it, a primed drum landing, its guns). */
    public static void drum(ServerLevel level, Vec3 at, Block drum, @Nullable Entity exploder) {
        PENDING.add(new Burst(level, BlockPos.containing(at), at, drumFuel(drum), DRUM_FUEL, exploder, null,
                level.getGameTime()));
    }

    private static void tick(LevelTickEvent.Post event) {
        if (PENDING.isEmpty() || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        List<Burst> due = new ArrayList<>();
        for (Iterator<Burst> it = PENDING.iterator(); it.hasNext() && due.size() < BURSTS_PER_TICK; ) {
            Burst b = it.next();
            if (b.level() == level && b.due() <= level.getGameTime()) {
                it.remove();
                due.add(b);
            }
        }
        due.forEach(NtmVolatile::burst);
    }

    /** How hard a fuel goes off next to diesel (1): flash-prone fuels more, crude and tar less, any gas well. */
    private static double violence(FluidType fluid) {
        FluidCombustion.Combustible c = FluidCombustion.getCombustible(fluid);
        double energy = Math.max(FluidCombustion.getFlammableEnergy(fluid), c == null ? 0 : c.energyPerBucket());
        double v = 1.0 + 0.25 * Math.log10(Math.max(energy, 1.0) / 1_000_000.0);
        return Mth.clamp(v, FluidTraitSimple.isGaseousAny(fluid) ? 1.2 : 0.6, 1.6);
    }

    private static void burst(Burst b) {
        ServerLevel level = b.level();
        if (!level.isLoaded(b.core())) {
            return;
        }
        Vec3 at = b.at();
        double buckets = b.amount() / 1000.0;
        if (b.fluid() == Fluids.BALEFIRE) {
            // 16 buckets: radius 15, a 256 bucket tank: 38
            NtmBalefire.detonate(level, at, (int) Mth.clamp(6 * Math.cbrt(buckets), 8, 60), Owners.of(b.exploder()));
            return;
        }
        float size = (float) Mth.clamp(1.2 * Math.cbrt(buckets) * violence(b.fluid()), 1.5, 12.0);
        ExplosionAEF blast = NtmBlasts.translate(new ExplosionVNT(level, at.x, at.y, at.z, size, b.exploder())
                .makeStandard()
                .setBlockProcessor(new BlockProcessorStandard().setNoDrop().withBlockEffect(new BlockMutatorFire()))
                .setEntityProcessor(new EntityProcessorCross().setAllowSelfDamage())
                .setSFX())
                .igniterFaction(b.faction());
        if (level.getBlockEntity(b.core()) instanceof TileEntityMachineFluidTank torn) {
            torn.lastExplosion = blast.compat; // its own blast leaves it standing, burning
        }
        blast.explode();
        if (size >= 6F) {
            ExplosionCreator.composeEffectLarge(level, at.x, at.y, at.z);
        } else {
            ExplosionCreator.composeEffectSmall(level, at.x, at.y, at.z);
        }
        spill(b, at, buckets, size);
    }

    private static void spill(Burst b, Vec3 at, double buckets, float size) {
        ServerLevel level = b.level();
        boolean gas = FluidTraitSimple.isGaseousAny(b.fluid());
        FireType fire = FireType.NORMAL;
        Protection.Source source = Protection.Source.of(b.exploder());
        if (Protection.mayAlter(level, BlockPos.containing(at), source, Protection.Cause.FIRE)) {
            // the fireball; a gas has nothing else to leave behind
            FireLingeringEntity.spawn(level, at.x, at.y - 0.5, at.z, size * (gas ? 1.6F : 1F), size * 0.8F,
                    gas ? 40 : 20, fire);
        }
        int globs = Mth.clamp((int) (4 * Math.cbrt(buckets)), 4, 40);
        float pool = (float) Mth.clamp(1.5 + Math.cbrt(buckets / globs), 2.0, 5.0);
        int burns = b.fluid().hasTrait(FluidTraitSimple.FT_Viscous.class) ? 400 : 200;
        globs(level, at, b.fluid(), source, b.exploder(), globs, gas ? 0F : pool, burns, fire, size);
    }

    /** Burning balefire thrown out of a blast of {@code size}. */
    public static void balefireGlobs(ServerLevel level, Vec3 at, Protection.Source source, int count, float size) {
        globs(level, at, Fluids.BALEFIRE, source, null, count, 2.5F, 300, NtmFire.BALEFIRE, size);
    }

    private static void globs(ServerLevel level, Vec3 at, FluidType fluid, Protection.Source source, @Nullable Entity thrower,
                              int count, float pool, int burns, FireType fire, float size) {
        RandomSource rand = level.random;
        for (int i = 0; i < count; i++) {
            Glob glob = new Glob(level, pool, burns, fire);
            glob.setFluid(fluid);
            glob.setPos(at.x, at.y + 0.5, at.z);
            glob.setProtectionOwner(source.player());
            if (thrower instanceof LivingEntity living) {
                glob.setThrower(living);
            }
            double yaw = rand.nextDouble() * Math.PI * 2, up = 0.4 + rand.nextDouble() * 0.9;
            glob.setThrowableHeading(Math.cos(yaw), up, Math.sin(yaw),
                    (0.25F + 0.05F * size) * (0.5F + rand.nextFloat() * 0.8F), 0F);
            level.addFreshEntity(glob);
        }
    }

    /** A thrown glob of the fluid; NTM's splash, and it goes on burning where it lands. Saved, it is a plain splash. */
    private static final class Glob extends EntityChemical {
        private final float pool;
        private final int burns;
        private final FireType fire;

        Glob(ServerLevel level, float pool, int burns, FireType fire) {
            super(com.hbm.entity.ModEntities.CHEMICAL.get(), level);
            this.pool = pool;
            this.burns = burns;
            this.fire = fire;
        }

        @Override
        public void blockImpact(BlockHitResult hit) {
            super.blockImpact(hit);
            BlockPos open = hit.getBlockPos().relative(hit.getDirection());
            if (pool > 0F && Protection.mayAlter(level(), open, Protection.Source.of(this), Protection.Cause.FIRE)) {
                Vec3 p = hit.getLocation();
                FireLingeringEntity.spawn(level(), p.x, p.y, p.z, pool, 1F, burns / 2 + random.nextInt(burns), fire);
            }
        }
    }
}
