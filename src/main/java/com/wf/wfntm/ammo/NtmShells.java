package com.wf.wfntm.ammo;

import com.google.gson.JsonObject;
import com.hbm.blocks.ModBlocks;
import com.hbm.blocks.generic.BlockSlag;
import com.hbm.config.BombConfig;
import com.hbm.entity.effect.EntityMist;
import com.hbm.entity.effect.EntityNukeTorex;
import com.hbm.entity.ModEntities;
import com.hbm.entity.projectile.EntityArtilleryShell;
import com.hbm.items.ModDataComponents;
import com.wf.combinedassault.indirect.RoundSpec;
import com.wf.combinedassault.vehicleai.VehicleAI;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.combinedassault.weapon.ordnance.Munitions;
import com.wf.combinedassault.weapon.part.WeaponUnit;
import com.hbm.entity.logic.EntityNukeExplosionMK5;
import com.hbm.explosion.ExplosionChaos;
import com.hbm.explosion.ExplosionLarge;
import com.hbm.explosion.vanillant.ExplosionVNT;
import com.hbm.explosion.vanillant.standard.BlockAllocatorStandard;
import com.hbm.explosion.vanillant.standard.BlockMutatorDebris;
import com.hbm.explosion.vanillant.standard.BlockProcessorStandard;
import com.hbm.explosion.vanillant.standard.EntityProcessorCross;
import com.hbm.explosion.vanillant.standard.PlayerProcessorStandard;
import com.hbm.handler.pollution.PollutionHandler;
import com.hbm.handler.pollution.PollutionType;
import com.hbm.inventory.fluid.FluidType;
import com.hbm.inventory.fluid.Fluids;
import com.hbm.items.weapon.ItemAmmoArty.ArtilleryShellType;
import com.hbm.particle.helper.ExplosionCreator;
import com.hbm.particle.helper.HbmEffectNT;
import com.hbm.potion.ModEffects;
import com.hbm.sound.ModSounds;
import com.hbm.util.Owners;
import com.wf.wfntm.empyrean.NtmSeams;
import com.wf.wfntm.convert.NtmConversions;
import com.wf.wfntm.empyrean.PlanetPull;
import com.wf.wflib.ammo.api.Ammo;
import com.wf.wflib.ammo.api.AmmoItems;
import com.wf.wflib.ammo.api.AmmoVariant;
import com.wf.wflib.round.api.ImpactContext;
import com.wf.wflib.round.api.ImpactEffect;
import com.wf.wflib.round.api.ImpactEffects;
import com.wf.wflib.round.api.ImpactTrigger;
import com.wf.wflib.round.api.KineticPreset;
import com.wf.wflib.round.api.KineticPresets;
import com.wf.wflib.round.api.Rounds;
import dev.golem.core.world.Effects;
import dev.golem.core.world.Explosions;
import dev.golem.core.world.Protection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * NTM 16" shells (no BulletConfig): WFLib {@code wfntm:406mm/<type>} rounds on the 406mm base flight; impact
 * {@code wfntm:arty/<type>}, MULTI split {@code wfntm:arty/<type>_split} (FLIGHT).
 * CARGO: fired as NTM's own shell entity ({@link #cargo}); the round stack carries {@code arty_cargo}.
 * Divergence: MULTI split height vs ground under the round (NTM: vs fire-mission target).
 */
public final class NtmShells {

    public static final double SPLIT_HEIGHT = 300.0;
    /** Ticks a shell lives: a lob on Minmus, the moon that pulls least, is up for 4000. */
    public static final int LIFE = 4800;
    /** NTM {@code TileEntityTurretArty}, artillery mode: b/t, b/t^2. */
    private static final double NTM_LOB_SPEED = 50.0;
    private static final double NTM_GRAVITY = 9.81 * 0.05;
    /** Unlaid cargo shot: aim = first block along the bore within this, blocks. */
    private static final double CARGO_REACH = 1000.0;
    static final Supplier<BlockState> SLAG =
            () -> ModBlocks.block_slag.get().defaultBlockState().setValue(BlockSlag.CRACKED, true);
    /** Lazy: items register after mod construction. */
    @Nullable
    private static Map<Item, ResourceLocation> byItem;

    private NtmShells() {
    }

    public static ResourceLocation variant(ArtilleryShellType type) {
        return NtmAmmo.rl("406mm/" + key(type));
    }

    public static boolean is(AmmoVariant round) {
        return round.calibre().equals(NtmAmmo.Cal.A406.id());
    }

    private static String key(ArtilleryShellType type) {
        return type.name().toLowerCase(Locale.ROOT);
    }

    /**
     * What {@code round} is laid with in {@code level}: {@code stock} under the planet's pull. A 16" shell lobbed leaves
     * on a reduced charge: at {@code stock} speed WFLib's gravity takes it 59 km, so Greg's 3 km would be a shot at 88
     * degrees and more, out of time before it lands. The charge has NTM's v^2 / g, hence the arc of NTM's gun (72
     * degrees at full range, steeper nearer), well over any mountain.
     */
    @Nullable
    public static RoundSpec laid(Level level, @Nullable RoundSpec stock, ItemStack round, boolean lobbed) {
        if (stock == null) {
            return null;
        }
        AmmoVariant v = AmmoItems.variantOf(round);
        RoundSpec here = PlanetPull.of(level).on(stock);
        if (v == null || !is(v)) {
            return here;
        }
        // cargo is NTM's own entity, under its own gravity
        double gravity = v.id().equals(variant(ArtilleryShellType.CARGO)) ? NTM_GRAVITY : here.gravity();
        // nothing comes down again in orbit
        return new RoundSpec(lobbed && gravity > 0 ? NTM_LOB_SPEED * Math.sqrt(gravity / NTM_GRAVITY) : here.muzzleSpeed(),
                here.drag(), gravity, here.lifeTicks(), here.quadraticDrag());
    }

    /**
     * Unmanned: the fire control's profile. Manned: the barrel past 45 degrees, all a server knows of the gunner's
     * laying. shortcut: so a gunner's direct shot that steep is lobbed too, until CA syncs the laying mode.
     */
    public static boolean lobbed(WeaponUnit unit) {
        if (unit.getOwner() == null && unit.vehicleAI() != null) {
            return unit.vehicleAI().profile().indirect();
        }
        return (unit.indirectFire().isIndirect() ? unit.indirectFire().elevation() : -unit.worldRot().x) > 45;
    }

    static void init() {
        Map<ArtilleryShellType, ImpactEffect> impacts = impacts();
        AmmoVariant base = NtmAmmo.Cal.A406.base();
        for (ArtilleryShellType type : ArtilleryShellType.values()) {
            ResourceLocation impact = NtmAmmo.rl("arty/" + key(type));
            ImpactEffects.register(impact, impacts.get(type));
            // no drag, as NTM: with it a lob is solved by stepping its 900 ticks, 40 ms of every tick a target is tracked
            AmmoVariant.Builder v = AmmoVariant.builder(variant(type), NtmAmmo.Cal.A406.id(), "16\" " + type.name())
                    .flight(base.speed(), base.projectileMassKg(), 0).drag(base.drag())
                    .gravity(base.gravity()).damagePerKJ(base.damagePerKJ()).blockPen(0)
                    .effect(effect(impact, ImpactTrigger.HIT)).effect(effect(impact, ImpactTrigger.BLOCK));
            ArtilleryShellType sub = type == ArtilleryShellType.MINI_NUKE_MULTI ? ArtilleryShellType.MINI_NUKE
                    : type == ArtilleryShellType.PHOSPHORUS_MULTI ? ArtilleryShellType.PHOSPHORUS : null;
            if (sub != null) {
                ResourceLocation split = NtmAmmo.rl("arty/" + key(type) + "_split");
                int count = sub == ArtilleryShellType.MINI_NUKE ? 5 : 10;
                ImpactEffects.register(split, ctx -> split(ctx, variant(sub), count, 5.0));
                v.effect(effect(split, ImpactTrigger.FLIGHT));
            }
            Ammo.register(v.build(), NtmAmmo.SOURCE);
        }
        Munitions.registerLauncher(variant(ArtilleryShellType.CARGO), NtmShells::cargo);
        NtmConversions.register(stack -> {
            ResourceLocation v = byItem().get(stack.getItem());
            if (v == null) {
                return null;
            }
            ItemStack out = AmmoItems.stack(v, stack.getCount());
            ModDataComponents.ARTY_CARGO.get(stack).ifPresent(cargo -> ModDataComponents.ARTY_CARGO.set(out, cargo));
            return out;
        });
    }

    /** NTM {@code TileEntityTurretArty.spawnShell}, CARGO: shell homes on the laid point, sticks, holds the stack. */
    private static void cargo(ServerLevel level, AbstractVehicle vehicle, WeaponUnit unit, Vec3 from, Vec3 velocity,
                              ItemStack round, Entity shooter) {
        EntityArtilleryShell shell = new EntityArtilleryShell(ModEntities.ARTILLERY_SHELL.get(), level);
        shell.setPos(from.x, from.y, from.z);
        shell.setDeltaMovement(velocity);
        Vec3 aim = unit.indirectFire() != null && unit.indirectFire().target() != null ? unit.indirectFire().target()
                : unit.vehicleAI() != null && unit.vehicleAI().target() != null
                ? NtmSeams.seen(level, from, unit.vehicleAI().target().position())
                : level.clip(new ClipContext(from, from.add(velocity.normalize().scale(CARGO_REACH)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, vehicle)).getLocation();
        shell.setTarget(aim.x, aim.y, aim.z);
        shell.setType(ArtilleryShellType.CARGO.ordinal());
        ModDataComponents.ARTY_CARGO.get(round).filter(c -> !c.isEmpty()).ifPresent(c -> shell.setCargo(c.copy()));
        // NTM: lobbed shots whistle, cannon mode does not
        shell.setWhistle(unit.vehicleAI() == null || unit.vehicleAI().mode() != VehicleAI.Mode.AUTO_DIRECT);
        level.addFreshEntity(shell);
    }

    private static AmmoVariant.Effect effect(ResourceLocation id, ImpactTrigger on) {
        return new AmmoVariant.Effect(id, on, 1f, new JsonObject());
    }

    private static Map<Item, ResourceLocation> byItem() {
        Map<Item, ResourceLocation> m = byItem;
        if (m == null) {
            m = new HashMap<>();
            for (ArtilleryShellType type : ArtilleryShellType.values()) {
                ResourceLocation item = ResourceLocation.fromNamespaceAndPath("hbm", type.name);
                if (!BuiltInRegistries.ITEM.containsKey(item)) {
                    throw new IllegalStateException("NTM shell " + item + " missing");
                }
                m.put(BuiltInRegistries.ITEM.get(item), variant(type));
            }
            byItem = m;
        }
        return m;
    }

    private static Map<ArtilleryShellType, ImpactEffect> impacts() {
        Map<ArtilleryShellType, ImpactEffect> m = new EnumMap<>(ArtilleryShellType.class);
        m.put(ArtilleryShellType.NORMAL, ctx -> {
            vnt(ctx, 10F, 3F, false);
            Vec3 at = ctx.at();
            ExplosionCreator.composeEffect(ctx.level(), at.x, at.y, at.z, 10, 2F, 0.5F, 25F, 5, 0, 20, 0.75F, 1F,
                    -2F, 150F);
        });
        m.put(ArtilleryShellType.CLASSIC, ctx -> {
            vnt(ctx, 15F, 5F, false);
            Vec3 at = ctx.at();
            ExplosionCreator.composeEffect(ctx.level(), at.x, at.y, at.z, 15, 5F, 1F, 45F, 10, 0, 50, 1F, 3F, -2F,
                    200F);
        });
        m.put(ArtilleryShellType.EXPLOSIVE, ctx -> {
            vnt(ctx, 15F, 3F, true);
            ExplosionCreator.composeEffectStandard(ctx.level(), ctx.at().x, ctx.at().y, ctx.at().z);
        });
        ImpactEffect miniNuke = ctx -> nuke(ctx.level(), back(ctx), 20, 20F);
        m.put(ArtilleryShellType.MINI_NUKE, miniNuke);
        m.put(ArtilleryShellType.MINI_NUKE_MULTI, miniNuke);
        m.put(ArtilleryShellType.NUKE, ctx -> nuke(ctx.level(), ctx.at(), BombConfig.missileRadius,
                BombConfig.missileRadius));
        ImpactEffect wp = ctx -> phosphorus(ctx, 10F, 15, 12, 15, 5, 10, 10F);
        m.put(ArtilleryShellType.PHOSPHORUS, wp);
        m.put(ArtilleryShellType.PHOSPHORUS_MULTI, wp);
        m.put(ArtilleryShellType.CARGO, ctx -> {
        });
        m.put(ArtilleryShellType.CHLORINE, ctx -> {
            Vec3 at = back(ctx);
            Explosions.explode(ctx.level(), null, at.x, at.y, at.z, 0F, Level.ExplosionInteraction.NONE);
            EntityMist mist = mist(ctx, Fluids.CHLORINE, 15F, 7.5F);
            mist.setPos(at.x, at.y - 3D, at.z);
            ctx.level().addFreshEntity(mist);
            pollute(ctx, PollutionType.HEAVYMETAL, 5F);
        });
        m.put(ArtilleryShellType.PHOSGENE, ctx -> {
            gas(ctx, Fluids.PHOSGENE, 3, 15D, 15F, 10F);
            pollute(ctx, PollutionType.HEAVYMETAL, 10F);
            pollute(ctx, PollutionType.POISON, 15F);
        });
        m.put(ArtilleryShellType.MUSTARD, ctx -> {
            gas(ctx, Fluids.MUSTARDGAS, 5, 25D, 20F, 10F);
            pollute(ctx, PollutionType.HEAVYMETAL, 15F);
            pollute(ctx, PollutionType.POISON, 30F);
        });
        for (ArtilleryShellType type : ArtilleryShellType.values()) {
            if (!m.containsKey(type)) {
                throw new IllegalStateException("NTM shell " + type + " has no impact");
            }
        }
        return m;
    }

    /** Descending, within {@link #SPLIT_HEIGHT} of the ground: round -> {@code count} sub rounds, first on course. */
    private static void split(ImpactContext ctx, ResourceLocation sub, int count, double deviation) {
        Vec3 v = ctx.velocity();
        Vec3 at = ctx.at();
        ServerLevel level = ctx.level();
        int x = BlockPos.containing(at).getX();
        int z = BlockPos.containing(at).getZ();
        if (v.y > 0.0 || !level.hasChunk(x >> 4, z >> 4)
                || level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) + SPLIT_HEIGHT < at.y) {
            return;
        }
        Rounds.destroy(level, (Long) ctx.key());
        KineticPreset preset = KineticPresets.get(sub);
        for (int i = 0; i < count; i++) {
            Vec3 dv = i == 0 ? v : v.add(level.random.nextGaussian() * deviation, 0.0,
                    level.random.nextGaussian() * deviation);
            Rounds.launch(level, preset, at, dv, ctx.shooter(), ctx.faction());
        }
    }

    /** NTM {@code behindImpact}: one block back along the flight. */
    static Vec3 back(ImpactContext ctx) {
        Vec3 v = ctx.velocity();
        return ctx.at().subtract(v.lengthSqr() < 1.0E-8 ? Vec3.ZERO : v.normalize());
    }

    private static Protection.Source source(ImpactContext ctx) {
        Protection.Source s = Protection.Source.of(ctx.shooter());
        return s.faction() != null || ctx.faction() == null ? s : new Protection.Source(s.player(), ctx.faction());
    }

    static void vnt(ImpactContext ctx, float size, float rangeMod, boolean breaksBlocks) {
        vnt(ctx, size, rangeMod, breaksBlocks, SLAG);
    }

    static void vnt(ImpactContext ctx, float size, float rangeMod, boolean breaksBlocks, Supplier<BlockState> debris) {
        Vec3 at = back(ctx);
        ExplosionVNT x = new ExplosionVNT(ctx.level(), at.x, at.y, at.z, size);
        x.setSource(source(ctx));
        if (breaksBlocks) {
            x.setBlockAllocator(new BlockAllocatorStandard(48));
            x.setBlockProcessor(new BlockProcessorStandard().setNoDrop().withBlockEffect(new BlockMutatorDebris(debris)));
        }
        x.setEntityProcessor(new EntityProcessorCross(7.5D).withRangeMod(rangeMod));
        x.setPlayerProcessor(new PlayerProcessorStandard());
        x.explode();
    }

    static void boom(ImpactContext ctx) {
        Vec3 at = ctx.at();
        ctx.level().playSound(null, at.x, at.y, at.z, ModSounds.EXPLOSION_MEDIUM.get(), SoundSource.BLOCKS, 20.0F,
                0.9F + ctx.level().getRandom().nextFloat() * 0.2F);
    }

    static void nuke(ServerLevel level, Vec3 at, int radius, float scale) {
        EntityNukeExplosionMK5 blast = EntityNukeExplosionMK5.statFac(level, radius, at.x, at.y, at.z);
        if (level.addFreshEntity(blast)) {
            blast.startChunkLoading();
        }
        EntityNukeTorex torex = EntityNukeTorex.statFac(level, at.x, at.y, at.z, scale);
        if (level.addFreshEntity(torex)) {
            torex.startChunkLoading();
        }
    }

    /** NTM white phosphorus: blast (no blocks), fire + phosphorus within {@code radius}, haze, mush. */
    static void phosphorus(ImpactContext ctx, float blast, int shrapnel, int igniteBound, int radius, int hazes,
                           double hazeSpread, float mush) {
        ServerLevel level = ctx.level();
        Vec3 at = ctx.at();
        boom(ctx);
        vnt(ctx, blast, 3F, false);
        ExplosionLarge.spawnShrapnels(level, at.x, at.y, at.z, shrapnel);
        ExplosionChaos.igniteAllBlocks(level, source(ctx), (int) at.x, (int) at.y, (int) at.z, igniteBound);
        for (Entity e : level.getEntities((Entity) null, new AABB(at, at).inflate(radius), e -> true)) {
            Effects.ignite(e, 5);
            if (e instanceof LivingEntity living) {
                Effects.addRegistered(living, ModEffects.PHOSPHORUS.get(), 30 * 20, 0);
            }
        }
        for (int i = 0; i < hazes; i++) {
            HbmEffectNT.Haze.sendAround(level, at.x + level.getRandom().nextGaussian() * hazeSpread, at.y,
                    at.z + level.getRandom().nextGaussian() * hazeSpread, null, at.x, at.y, at.z, 150D);
        }
        ExplosionCreator.composeEffectRBMKMush(level, at.x, at.y, at.z, mush);
    }

    private static EntityMist mist(ImpactContext ctx, FluidType fluid, float width, float height) {
        @Nullable UUID owner = Owners.of(ctx.shooter());
        return Owners.give(new EntityMist(ctx.level()), owner).setType(fluid).setArea(width, height);
    }

    /** First cloud on the impact, the rest scattered {@code spread} (gaussian) around it. */
    private static void gas(ImpactContext ctx, FluidType fluid, int count, double spread, float width, float height) {
        Vec3 at = back(ctx);
        Explosions.explode(ctx.level(), null, at.x, at.y, at.z, 5F, Level.ExplosionInteraction.NONE);
        for (int i = 0; i < count; i++) {
            double x = at.x;
            double z = at.z;
            if (i > 0) {
                x += ctx.level().getRandom().nextGaussian() * spread;
                z += ctx.level().getRandom().nextGaussian() * spread;
            }
            EntityMist mist = mist(ctx, fluid, width, height);
            mist.setPos(x, at.y - 5D, z);
            ctx.level().addFreshEntity(mist);
        }
    }

    private static void pollute(ImpactContext ctx, PollutionType type, float amount) {
        BlockPos pos = ctx.block() != null ? ctx.block().getBlockPos() : BlockPos.containing(ctx.at());
        PollutionHandler.incrementPollution(ctx.level(), pos, type, amount);
    }
}
