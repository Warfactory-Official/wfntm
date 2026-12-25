package com.wf.wfntm.gun;

import com.hbm.entity.projectile.EntityBulletBeamBase;
import com.hbm.explosion.vanillant.ExplosionVNT;
import com.hbm.explosion.vanillant.interfaces.IBlockMutator;
import com.hbm.explosion.vanillant.standard.BlockAllocatorStandard;
import com.hbm.explosion.vanillant.standard.BlockProcessorStandard;
import com.hbm.explosion.vanillant.standard.EntityProcessorCrossSmooth;
import com.hbm.explosion.vanillant.standard.PlayerProcessorStandard;
import com.hbm.items.weapon.sedna.BulletConfig;
import com.hbm.items.weapon.sedna.BulletConfigs;
import com.hbm.items.weapon.sedna.BulletImpact;
import com.hbm.lib.ModDamageSources.DamageClass;
import com.hbm.sound.ModSounds;
import com.mojang.serialization.Codec;
import com.wf.mineassault.pack.api.feature.Features;
import com.wf.mineassault.pack.api.feature.GunFeature;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.wflib.compat.api.WarforgeCompat;
import com.wf.wflib.round.api.Rounds;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.gun.client.NtmDissolve;
import com.wf.wfntm.gun.client.NtmImfeClient;
import dev.golem.core.world.Protection;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Feature {@code wfntm:imfe}: the ZOMG's charged shot (semi) and charged beam (auto), both NTM hitscans that go through
 * whatever they hit; what they kill dissolves ({@code NtmDissolve}). Blocks stop them: the beam scorches and, held on one,
 * burns through; the shot ends in a small blast. {@code NtmImfeClient} draws and sounds them, and kicks.
 */
public final class NtmImfe {
    public static final ResourceLocation GUN = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "gun_zomg");
    /** A full charge's damage; a lesser one does its share. */
    static final float SHOT_DAMAGE = 500;
    static final float BEAM_DPS = 200;
    /** A full charge's blast: size (4 = TNT) and damage at its middle. */
    private static final float BLAST = 4.5F, BLAST_DAMAGE = 40;
    public static final BulletConfig SHOT = BulletConfigs.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "imfe"),
            new BulletConfig().setupDamageClass(DamageClass.SUBATOMIC).setBeam().setLife(16).setRenderRotations(false)
                    .setDoesPenetrate(true).setDamageFalloffByPen(false).setOnBeamImpact(NtmImfe::struck));

    private NtmImfe() {
    }

    /** S2C: {@code entity} was killed at {@code hit} by a shot flying {@code dir}. */
    public record Dissolve(int entity, Vec3 hit, Vec3 dir) implements CustomPacketPayload {
        static final Type<Dissolve> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "dissolve"));
        static final StreamCodec<FriendlyByteBuf, Dissolve> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeVarInt(p.entity);
            buf.writeVec3(p.hit);
            buf.writeVec3(p.dir);
        }, buf -> new Dissolve(buf.readVarInt(), buf.readVec3(), buf.readVec3()));

        @Override
        public Type<Dissolve> type() {
            return TYPE;
        }
    }

    /** S2C: {@code blocks} ({@code states} by id) went at {@code hit}; {@code blast}: the shot's charge, 0 = burnt out by the beam. */
    public record Vaporise(Vec3 hit, Vec3 dir, float blast, List<BlockPos> blocks, List<Integer> states) implements CustomPacketPayload {
        static final Type<Vaporise> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "vaporise"));
        static final StreamCodec<FriendlyByteBuf, Vaporise> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeVec3(p.hit);
            buf.writeVec3(p.dir);
            buf.writeFloat(p.blast);
            buf.writeCollection(p.blocks, (b, pos) -> b.writeBlockPos(pos));
            buf.writeCollection(p.states, FriendlyByteBuf::writeVarInt);
        }, buf -> new Vaporise(buf.readVec3(), buf.readVec3(), buf.readFloat(), buf.readList(b -> b.readBlockPos()),
                buf.readList(FriendlyByteBuf::readVarInt)));

        @Override
        public Type<Vaporise> type() {
            return TYPE;
        }

        void send(ServerLevel level) {
            PacketDistributor.sendToPlayersNear(level, null, hit.x, hit.y, hit.z, 160, this);
        }
    }

    private static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(WfNtm.MOD_ID).optional().playToClient(Dissolve.TYPE, Dissolve.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> NtmDissolve.start(p.entity, p.hit, p.dir)))
                .playToClient(Vaporise.TYPE, Vaporise.CODEC, (p, ctx) -> ctx.enqueueWork(() -> NtmImfeClient.vaporised(p)));
    }

    /** Ticks the beam needs on one block: dirt 1.1 s, stone 1.6 s, iron 2.5 s, obsidian 6.9 s; infinite => never. */
    public static float burnTicks(Level level, BlockPos pos, BlockState state) {
        float hardness = state.getDestroySpeed(level, pos);
        return hardness < 0 ? Float.POSITIVE_INFINITY : 10 + 18 * (float) Math.sqrt(hardness);
    }

    /** One tick of the beam on a block; {@code p} null = nobody's. */
    public static void burn(ServerLevel level, @Nullable ServerPlayer p, BlockPos pos, Vec3 hit, Vec3 dir) {
        BlockState state = level.getBlockState(pos);
        float ticks = burnTicks(level, pos, state);
        if (Float.isInfinite(ticks) || WarforgeCompat.claimProtected(level, p == null ? null : p.getUUID(), pos)
                || !Protection.mayAlter(level, pos, Protection.Source.of(p), Protection.Cause.TERRAFORM)) {
            return;
        }
        if (Rounds.blastBlock(level, pos, 1 / ticks, p)) {  // cracks, and heals when left alone, as any shot-up block
            new Vaporise(hit, dir, 0, List.of(pos), List.of(Block.getId(state))).send(level);
        }
    }

    /** The shot's end: a crater that dissolves instead of dropping. */
    public static void burst(ServerLevel level, @Nullable ServerPlayer p, Vec3 hit, Vec3 dir, float charge) {
        List<BlockPos> blocks = new ArrayList<>();
        List<Integer> states = new ArrayList<>();
        Vec3 at = hit.subtract(dir.scale(0.1));
        ExplosionVNT blast = new ExplosionVNT(level, at.x, at.y, at.z, BLAST * charge, p);
        blast.setBlockAllocator(new BlockAllocatorStandard(16));
        blast.setBlockProcessor(new BlockProcessorStandard().setNoDrop().withBlockEffect(new IBlockMutator() {
            @Override
            public void mutatePre(ExplosionVNT e, BlockState state, BlockPos pos) {
                blocks.add(pos.immutable());
                states.add(Block.getId(state));
            }

            @Override
            public void mutatePost(ExplosionVNT e, BlockPos pos) {
            }
        }));
        blast.setEntityProcessor(new EntityProcessorCrossSmooth(1, BLAST_DAMAGE * charge).setDamageClass(DamageClass.SUBATOMIC));
        blast.setPlayerProcessor(new PlayerProcessorStandard());
        blast.setSFX((e, l, x, y, z, size) -> l.playSound(null, x, y, z, ModSounds.EXPLOSION_TINY.get(), SoundSource.BLOCKS, 6, 0.8F));
        blast.explode();
        new Vaporise(hit, dir, charge, blocks, states).send(level);
    }

    /** The block under the sight line, where {@code NtmImfeClient} ends the beam too. */
    private static BlockHitResult wall(ServerPlayer p, Vec3 dir) {
        Vec3 eye = p.getEyePosition();
        return p.level().clip(new ClipContext(eye, eye.add(dir.normalize().scale(NtmTau.RANGE)), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, p));
    }

    private static void struck(EntityBulletBeamBase beam, HitResult hit) {
        LivingEntity victim = hit instanceof EntityHitResult e && e.getEntity() instanceof LivingEntity l && l.isAlive() ? l : null;
        BulletImpact.standardBeamHit(beam, hit);
        if (victim == null || victim.isAlive() || victim.level().isClientSide) {
            return;
        }
        Vec3 dir = new Vec3(beam.headingX, beam.headingY, beam.headingZ).normalize();
        // from inside the body, not off the box the shot entered
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(victim, new Dissolve(victim.getId(),
                hit.getLocation().add(dir.scale(victim.getBbWidth() / 2)), dir));
        if (!(victim instanceof Player) && !(victim instanceof EnderDragon)) {  // a dragon's fight ends with its own dying
            victim.remove(Entity.RemovalReason.KILLED);  // drops are out; no falling over, no white puff
        }
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(NtmImfe::register);
        Features.REGISTRY.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "imfe"), new GunFeature<Unit>() {
            @Override
            public Codec<Unit> codec() {
                return Codec.unit(Unit.INSTANCE);
            }

            @Override
            public Set<Target> targets() {
                return Set.of(Target.GUN);
            }

            @Override
            public boolean launchesShots() {
                return true;
            }

            @Override
            public boolean drawsHeld() {
                return true;
            }

            @Override
            public long[] launch(ServerPlayer p, ItemStack gun, GunDef def, Unit config, Vec3 origin, Vec3 dir,
                                 float charge, boolean alt, long viewTick) {
                BlockHitResult wall = wall(p, dir);  // before the blast opens it
                long id = NtmLagComp.during(p, viewTick, () -> NtmTau.beam(p, SHOT, SHOT_DAMAGE * charge, origin, dir)).getId();
                if (wall.getType() == HitResult.Type.BLOCK) {
                    burst(p.serverLevel(), p, wall.getLocation(), dir.normalize(), charge);
                }
                return new long[]{id};
            }

            @Override
            public boolean held(ServerPlayer p, ItemStack gun, GunDef def, Unit config, Vec3 origin, Vec3 dir,
                                long viewTick) {
                NtmLagComp.during(p, viewTick, () -> NtmTau.hit(p, SHOT, BEAM_DPS / 20, origin, dir));
                BlockHitResult wall = wall(p, dir);
                if (wall.getType() == HitResult.Type.BLOCK) {
                    burn(p.serverLevel(), p, wall.getBlockPos(), wall.getLocation(), dir.normalize());
                }
                return true;
            }
        });
    }
}
