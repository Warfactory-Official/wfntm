package com.wf.wfntm.balefire;

import com.hbm.blocks.bomb.ModBombBlocks;
import com.hbm.config.BombConfig;
import com.hbm.entity.ModNtmEntities;
import com.hbm.entity.effect.EntityNukeTorex;
import com.hbm.entity.logic.EntityBalefire;
import com.hbm.explosion.ExplosionNukeGeneric;
import com.hbm.explosion.vanillant.ExplosionVNT;
import com.hbm.explosion.vanillant.standard.BlockAllocatorStandard;
import com.hbm.explosion.vanillant.standard.BlockMutatorBalefire;
import com.hbm.explosion.vanillant.standard.BlockProcessorStandard;
import com.hbm.explosion.vanillant.standard.EntityProcessorCross;
import com.hbm.explosion.vanillant.standard.PlayerProcessorStandard;
import com.hbm.util.ContaminationUtil.ContaminationType;
import com.hbm.util.ContaminationUtil.HazardType;
import com.hbm.util.ContaminationUtil;
import com.hbm.util.Owners;
import com.hbm.util.Shielding;
import com.wf.wflib.warhead.api.Warheads;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.balefire.client.NtmBalefireClient;
import com.wf.wfntm.volatility.NtmVolatile;
import dev.golem.core.world.Protection;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Every NTM balefire crater ({@link EntityBalefire}: bomb, dud, custom nuke and missile, our mini nuke and barrels) as
 * one violent event instead of a creeping spiral: a pull inward, a shock front that hits once and throws, the crater
 * opening behind it, then smaller detonations in the crater. Damage, protection and crater shape stay NTM's.
 * A blast with a {@link EntityBalefire#variant} (NTM: Space's antimatter) is left alone.
 */
public final class NtmBalefire {
    public static final ResourceLocation WARHEAD = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "balefire");
    /** The Fat Man's balefire round: NTM's unexploded balefire bomb. */
    public static final int MINI_NUKE_RADIUS = 43;
    /** Ticks everything is dragged inward before the front leaves; the front then covers this many blocks a tick. */
    public static final int PULL_TICKS = 6;
    public static final double FRONT_SPEED = 5;
    /** The crater follows the front, slower. */
    private static final double CRATER_SPEED = 3;
    /** Ticks an entity stays inside the front: as many hits as an NTM nuke of this class lands while its crater runs. */
    private static final int HITS = 6;
    /** Share of NTM's crater time per tick ({@link BombConfig#mk5}) all balefire together may take. */
    private static final double BUDGET = 0.7;
    /** Columns outside the crater the front strips each tick. */
    private static final int MAX_STRIPPED = 4000;
    private static final int ROOF = 8;

    private static final class Front {
        final Int2IntOpenHashMap hits = new Int2IntOpenHashMap();
        final Vec3 at;
        /** Next of the detonations in the crater, and when. */
        int burst;
        int nextBurst;

        Front(EntityBalefire b) {
            at = b.position();
            nextBurst = PULL_TICKS + 14 + (int) (b.destructionRange / CRATER_SPEED * 0.3);
        }
    }

    private static final Map<EntityBalefire, Front> FRONTS = new WeakHashMap<>();
    private static long budgetTick = -1, budgetSpent;

    private NtmBalefire() {
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, e -> e.registrar(WfNtm.MOD_ID).optional()
                .playToClient(Fx.TYPE, Fx.CODEC, (p, ctx) -> ctx.enqueueWork(() -> NtmBalefireClient.add(p))));
        Warheads.register(WARHEAD, (source, pos) -> {
            if (source.level() instanceof ServerLevel level) {
                detonate(level, pos, MINI_NUKE_RADIUS, Owners.of(source.exploder()));
            }
        });
        EntityBalefire.TICK.register(NtmBalefire::tick);
        ExplosionNukeGeneric.ENTITY.register(NtmBalefire::reaches);
        NeoForge.EVENT_BUS.addListener(NtmBalefire::quiet);
    }

    /** NTM: Space thunders at full volume, heard anywhere at once, on every tick of any balefire; ours has its own sound. */
    private static void quiet(PlayLevelSoundEvent.AtPosition event) {
        if (event.getSound() == null || event.getLevel().isClientSide()) {
            return;
        }
        SoundEvent sound = event.getSound().value();
        if (sound != SoundEvents.LIGHTNING_BOLT_THUNDER && sound != SoundEvents.GENERIC_EXPLODE.value()) {
            return;
        }
        AABB spot = AABB.ofSize(event.getPosition(), 1, 1, 1);
        if (!event.getLevel().getEntitiesOfClass(EntityBalefire.class, spot, NtmBalefire::ours).isEmpty()) {
            event.setCanceled(true);
        }
    }

    /** A balefire detonation with its green cloud. */
    public static EntityBalefire detonate(ServerLevel level, Vec3 at, int radius, @Nullable UUID owner) {
        EntityBalefire blast = new EntityBalefire(ModNtmEntities.BALEFIRE.get(), level);
        blast.setPos(at);
        blast.destructionRange = radius;
        level.addFreshEntity(Owners.give(blast, owner));
        EntityNukeTorex cloud = EntityNukeTorex.statFacBale(level, at.x, at.y, at.z, radius * 2);
        if (level.addFreshEntity(cloud)) {
            cloud.startChunkLoading();
        }
        return blast;
    }

    private static boolean ours(EntityBalefire b) {
        return b.variant == null && b.getClass() == EntityBalefire.class;
    }

    /** Blocks the front has covered at {@code age}. */
    static double front(int age) {
        return Math.max(0, age - PULL_TICKS) * FRONT_SPEED;
    }

    /** Detonations in the crater after the main one. */
    static int bursts(int radius) {
        return radius < 15 ? 0 : Math.min(8, 4 + radius / 60);
    }

    private static void tick(EntityBalefire b, boolean finished) {
        if (!ours(b) || finished || b.exp == null || !(b.level() instanceof ServerLevel level)) {
            return;
        }
        Front f = FRONTS.computeIfAbsent(b, Front::new);
        int r = b.destructionRange;
        if (b.age == 0) {
            PacketDistributor.sendToPlayersInDimension(level, new Fx(f.at, r, true));
        }
        b.speed = 0; // its own spiral: one column a tick, or it would finish the blast too early
        if (b.age < PULL_TICKS) {
            pull(level, b);
            return;
        }
        double from = front(b.age), to = front(b.age + 1);
        irradiate(level, b, from);
        if (from < 2 * r) {
            strip(level, b, Math.max(from, r * 0.9), Math.min(to, 1.8 * r));
        }
        boolean open = carve(level, b, (b.age - PULL_TICKS + 1) * CRATER_SPEED);
        if (f.burst < bursts(r) && b.age >= f.nextBurst) {
            f.burst++;
            f.nextBurst = b.age + 7 + level.random.nextInt(12);
            burst(level, b);
        }
        if (open && f.burst >= bursts(r) && from > 2 * r + HITS * FRONT_SPEED) {
            while (!b.exp.update()) {
                // only the empty rim is left: NTM's entity ends itself next tick
            }
        }
    }

    /** Runs NTM's own spiral out to {@code reach}; true once the crater is whole. */
    private static boolean carve(ServerLevel level, EntityBalefire b, double reach) {
        long now = level.getGameTime();
        if (budgetTick != now) {
            budgetTick = now;
            budgetSpent = 0;
        }
        long limit = (long) (BombConfig.mk5 * BUDGET * 1_000_000), start = System.nanoTime();
        double shell = Math.min(reach, b.destructionRange);
        Protection.Gate gate = Protection.gate(level, Owners.sourceOf(b), Protection.Cause.EXPLOSION);
        while (shell(b) < shell) {
            level(level, b, gate);
            // at least a column each, however many go off at once
            if (b.exp.update() || budgetSpent + System.nanoTime() - start > limit) {
                break;
            }
        }
        budgetSpent += System.nanoTime() - start;
        return shell(b) >= b.destructionRange;
    }

    /**
     * NTM digs each column from its highest block, so a tree or a roof would leave a pillar under it: take away what
     * stands over open air (at most {@link #ROOF} blocks thick or high) in the next column first.
     */
    private static void level(ServerLevel level, EntityBalefire b, Protection.Gate gate) {
        double dx = b.exp.lastposX, dz = b.exp.lastposZ;
        if (dx * dx + dz * dz >= (double) b.destructionRange * b.destructionRange) {
            return;
        }
        int x = b.exp.posX + b.exp.lastposX, z = b.exp.posZ + b.exp.lastposZ;
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, ground = top;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = top, last = top - ROOF; y > last && y > level.getMinBuildHeight(); y--) {
            BlockState state = level.getBlockState(pos.set(x, y, z));
            if (state.isAir() || state.is(BlockTags.LOGS) || fragile(state)) {
                ground = y - 1;
                last = y - ROOF;
            }
        }
        for (int y = top; y > ground; y--) {
            if (!level.getBlockState(pos.set(x, y, z)).isAir() && gate.mayAlter(pos)) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }

    private static int shell(EntityBalefire b) {
        return Math.max(Math.abs(b.exp.lastposX), Math.abs(b.exp.lastposZ));
    }

    /**
     * {@link ExplosionNukeGeneric#ENTITY}, for each entity NTM's blast sees: true = not hit this tick. NTM damages everything
     * in twice the radius for as long as the crater runs; here only while the front passes, once it is in sight.
     */
    private static boolean reaches(Level level, Entity e, double x, double y, double z, double distance, double radius, float damage) {
        for (Map.Entry<EntityBalefire, Front> entry : FRONTS.entrySet()) {
            EntityBalefire b = entry.getKey();
            if (b.level() != level || b.isRemoved() || b.getX() != x || b.getY() != y || b.getZ() != z) {
                continue;
            }
            Front f = entry.getValue();
            int hit = f.hits.get(e.getId());
            if (distance > front(b.age) || hit >= HITS) {
                return true;
            }
            f.hits.put(e.getId(), hit + 1);
            if (hit == 0) {
                fling(e, f.at, distance / radius, b.destructionRange);
            }
            return false;
        }
        return false;
    }

    private static boolean loose(Entity e) {
        return e instanceof LivingEntity || e instanceof ItemEntity;
    }

    private static void fling(Entity e, Vec3 from, double far, int radius) {
        if (!loose(e)) {
            return;
        }
        double push = Math.max(0.5, 3.2 * (1 - far)) * Mth.clamp(radius / 43.0, 0.5, 1.3);
        Vec3 out = e.getBoundingBox().getCenter().subtract(from).normalize();
        e.setDeltaMovement(e.getDeltaMovement().add(out.x * push, Math.max(out.y, 0) * push + 0.35 * push, out.z * push));
        e.hurtMarked = true;
    }

    /** The air going in: everything loose near the crater slides toward the centre. */
    private static void pull(ServerLevel level, EntityBalefire b) {
        double reach = b.destructionRange * 1.2;
        for (Entity e : level.getEntities(b, new AABB(b.position(), b.position()).inflate(reach), NtmBalefire::loose)) {
            Vec3 in = b.position().subtract(e.position());
            double d = in.length();
            if (d > reach || d < 1.5 || e instanceof Player p && (p.isCreative() || p.isSpectator())
                    || !Protection.mayHarm(level, e, Owners.sourceOf(b), Protection.Hazard.BLAST)) {
                continue;
            }
            Vec3 v = in.scale(0.3 * (1 - 0.6 * d / reach) / d);
            e.setDeltaMovement(e.getDeltaMovement().add(v.x, v.y + 0.04, v.z));
            e.hurtMarked = true;
        }
    }

    /**
     * A nuke's ten ticks of radiation, which NTM's balefire lacks; less from a blast smaller than a nuke. It comes with the
     * front: ahead of it, it would kill before anything is pulled or thrown.
     */
    private static void irradiate(ServerLevel level, EntityBalefire b, double front) {
        double scale = Math.min(1, b.destructionRange / 38.0);
        double reach = b.destructionRange * 2.0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(b.position(), b.position()).inflate(reach))) {
            Vec3 eye = e.getEyePosition();
            double d = eye.distanceTo(b.position());
            int tick = (int) ((front - d) / FRONT_SPEED);
            if (d > 0.1 && d <= front && d <= reach && tick < 10) {
                float rads = (float) (2_500_000 / (tick * 5 + 1.0) * scale * scale);
                ContaminationUtil.contaminate(e, HazardType.RADIATION, ContaminationType.RAD_BYPASS,
                        Shielding.dose(level, b.position(), eye, rads), Owners.sourceOf(b));
            }
        }
    }

    /** Beyond the crater the passing front takes leaves, glass and plants, thinning out, and lights what burns. */
    private static void strip(ServerLevel level, EntityBalefire b, double from, double to) {
        int r = b.destructionRange;
        if (to <= from) {
            return;
        }
        double thin = Mth.clamp(2 - 2 * (from - r) / r, 0.1, 2);
        int columns = (int) Math.min(MAX_STRIPPED, Math.PI * (to * to - from * from) * thin);
        RandomSource random = level.random;
        Protection.Gate gate = Protection.gate(level, Owners.sourceOf(b), Protection.Cause.EXPLOSION);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < columns; i++) {
            double angle = random.nextDouble() * Math.PI * 2, d = from + random.nextDouble() * (to - from);
            int x = Mth.floor(b.getX() + Math.cos(angle) * d), z = Mth.floor(b.getZ() + Math.sin(angle) * d);
            if (!level.hasChunk(x >> 4, z >> 4)) {
                continue;
            }
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            for (int y = top; y > top - 24 && y >= level.getMinBuildHeight(); y--) {
                BlockState state = level.getBlockState(pos.set(x, y, z));
                if (state.isAir() || state.getBlock() instanceof BaseFireBlock) {
                    continue;
                }
                if (fragile(state)) {
                    if (gate.mayAlter(pos)) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                    }
                    continue;
                }
                // a late age: it burns what stands there and does not walk through the whole forest
                if (state.is(BlockTags.LOGS_THAT_BURN) && random.nextInt(4) == 0 && level.isEmptyBlock(pos.move(0, 1, 0))
                        && gate.mayAlter(pos)) {
                    level.setBlockAndUpdate(pos, ModBombBlocks.balefire.get().defaultBlockState()
                            .setValue(com.hbm.blocks.bomb.BlockBalefire.AGE, 12));
                }
                break;
            }
        }
    }

    private static boolean fragile(BlockState state) {
        return state.is(BlockTags.LEAVES) || state.is(Tags.Blocks.GLASS_BLOCKS) || state.is(Tags.Blocks.GLASS_PANES)
                || state.is(BlockTags.FLOWERS) || state.canBeReplaced() && state.getFluidState().isEmpty();
    }

    /** One of the smaller detonations, tearing at the crater's edge: leaves balefire and throws burning globs. */
    private static void burst(ServerLevel level, EntityBalefire b) {
        RandomSource random = level.random;
        double angle = random.nextDouble() * Math.PI * 2;
        double d = Math.min(b.destructionRange, shell(b)) * (0.6 + 0.35 * random.nextDouble());
        double x = b.getX() + Math.cos(angle) * d, z = b.getZ() + Math.sin(angle) * d;
        Vec3 at = new Vec3(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, Mth.floor(x), Mth.floor(z)) + 1, z);
        float size = Mth.clamp(b.destructionRange * 0.3F, 5F, 18F);
        ExplosionVNT blast = new ExplosionVNT(level, at.x, at.y, at.z, size);
        blast.setSource(Owners.sourceOf(b));
        blast.setBlockAllocator(new BlockAllocatorStandard(24));
        blast.setBlockProcessor(new BlockProcessorStandard().setNoDrop().withBlockEffect(new BlockMutatorBalefire()));
        blast.setEntityProcessor(new EntityProcessorCross(5D).withRangeMod(1.5F));
        blast.setPlayerProcessor(new PlayerProcessorStandard());
        blast.explode();
        NtmVolatile.balefireGlobs(level, at, Owners.sourceOf(b), 6, size);
        PacketDistributor.sendToPlayersInDimension(level, new Fx(at, size * 1.3F, false));
    }

    /** Server -> client: draw a detonation; {@code main} = the whole event, else one of the bursts in its crater. */
    public record Fx(Vec3 at, float radius, boolean main) implements CustomPacketPayload {
        static final Type<Fx> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "balefire"));
        static final StreamCodec<FriendlyByteBuf, Fx> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeVec3(p.at);
            buf.writeFloat(p.radius);
            buf.writeBoolean(p.main);
        }, buf -> new Fx(buf.readVec3(), buf.readFloat(), buf.readBoolean()));

        @Override
        public Type<Fx> type() {
            return TYPE;
        }
    }
}
