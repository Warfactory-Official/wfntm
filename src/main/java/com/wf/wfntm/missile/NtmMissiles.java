package com.wf.wfntm.missile;

import com.hbm.api.entity.IRadarDetectableNT;
import com.hbm.api.entity.RadarEntry;
import com.hbm.entity.missile.EntityMissileBaseNT;
import com.hbm.entity.missile.EntityMissileCustom;
import com.hbm.items.ModMissileItems;
import com.hbm.items.weapon.ItemCustomMissilePart;
import com.hbm.items.weapon.ItemCustomMissilePart.PartSize;
import com.hbm.items.weapon.ItemCustomMissilePart.WarheadType;
import com.hbm.handler.MissileStruct;
import com.hbm.tileentity.bomb.TileEntityCustomMissileLauncher;
import com.hbm.tileentity.bomb.TileEntityLaunchPadBase;
import com.hbm.tileentity.machine.TileEntityMachineRadarNT;
import com.hbm.util.Owners;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.empyrean.NtmSeams;
import com.wf.wfntm.mixin.MissileFlightAccessor;
import com.wf.wflib.damage.api.ThreatKind;
import com.wf.wflib.explosion.api.BlockAllocatorStandard;
import com.wf.wflib.explosion.api.BlockMutatorFire;
import com.wf.wflib.explosion.api.BlockProcessorStandard;
import com.wf.wflib.explosion.api.EntityProcessorCross;
import com.wf.wflib.explosion.api.ExplosionAEF;
import com.wf.wflib.explosion.api.ExplosionCreator;
import com.wf.wflib.explosion.api.PlayerProcessorStandard;
import com.wf.wflib.missile.api.MissileBuilder;
import com.wf.wflib.missile.api.MissileContent;
import com.wf.wflib.missile.api.MissileEntity;
import com.wf.wflib.missile.api.MissileEntity.FuelType;
import com.wf.wflib.missile.api.MissileModels;
import com.wf.wflib.missile.api.SimMissile;
import com.wf.wflib.missile.api.SimMissileManager;
import com.wf.wflib.warhead.api.EMPWarhead;
import com.wf.wflib.warhead.api.WarheadCarrier;
import com.wf.wflib.warhead.api.Warheads;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** NTM pad and custom missiles launched as WFLib missiles: NTM bodies, WFLib flight/damage/interception. */
public final class NtmMissiles {

    /** Look id + look data key of a custom missile: its {@link MissileStruct}. */
    public static final ResourceLocation CUSTOM_LOOK = rl("custom");
    public static final String STRUCT = "struct";
    /** Persistent data: NTM radar blip of the source missile. */
    private static final String RADAR_NAME = WfNtm.MOD_ID + ".radar_name";
    private static final String RADAR_LEVEL = WfNtm.MOD_ID + ".radar_level";
    private static final String RADAR_HIDDEN = WfNtm.MOD_ID + ".radar_hidden";

    private static final ResourceLocation STANDARD = Warheads.rl("standard");
    private static final ResourceLocation FRAGMENTATION = Warheads.rl("fragmentation");
    private static final ResourceLocation SHAPED = Warheads.rl("shaped_charge");
    private static final ResourceLocation MININUKE = Warheads.rl("mininuke");
    private static final ResourceLocation INERT = Warheads.rl("inert");
    private static final ResourceLocation INCENDIARY = rl("incendiary");
    private static final ResourceLocation EMP = rl("emp");
    private static final ResourceLocation EMP_FIELD = rl("emp_field");
    private static final ResourceLocation CUSTOM_PAYLOAD = rl("custom_payload");
    /** Cluster split: NTM splits mid-descent. */
    private static final float CLUSTER_AIRBURST = 40F;

    /** Over the highest ground on the way, blocks. */
    private static final double GROUND_CLEARANCE = 32D;
    /** From the pad: still climbing, blocks. */
    private static final double CLIMB_OUT = 64D;

    /** Cruise speeds stay under {@code interceptor_supersonic} (9 b/t). */
    private enum Tier {
        T0(3.0, 120.0), T1(4.0, 150.0), T2(5.0, 180.0), T3(6.0, 220.0), T4(7.0, 260.0);

        final double speed;
        final double altitude;

        Tier(double speed, double altitude) {
            this.speed = speed;
            this.altitude = altitude;
        }
    }

    private record Spec(Supplier<? extends Item> item, String model, ResourceLocation warhead, float blast, Tier tier,
                        Consumer<MissileBuilder> extra) {
    }

    private static final List<Spec> SPECS = List.of(
            spec(ModMissileItems.missile_micro, "micro", MININUKE, 0F, Tier.T0),
            spec(ModMissileItems.missile_taint, "micro_taint", null, 0F, Tier.T0),
            spec(ModMissileItems.missile_test, "micro_test", null, 0F, Tier.T0),
            spec(ModMissileItems.missile_schrabidium, "micro_schrab", null, 0F, Tier.T0),
            spec(ModMissileItems.missile_bhole, "micro_bhole", null, 0F, Tier.T0),
            spec(ModMissileItems.missile_emp, "micro_emp", EMP, 0F, Tier.T0),
            spec(ModMissileItems.missile_generic, "v2", STANDARD, 15F, Tier.T1),
            spec(ModMissileItems.missile_decoy, "v2_decoy", STANDARD, 4F, Tier.T1, b -> b.blast(4F, false)),
            spec(ModMissileItems.missile_incendiary, "v2_inc", INCENDIARY, 15F, Tier.T1),
            spec(ModMissileItems.missile_cluster, "v2_cl", FRAGMENTATION, 0F, Tier.T1, cluster(25)),
            spec(ModMissileItems.missile_buster, "v2_bu", SHAPED, 10F, Tier.T1, shaped(1500F)),
            spec(ModMissileItems.missile_strong, "strong", STANDARD, 30F, Tier.T2),
            spec(ModMissileItems.missile_incendiary_strong, "strong_inc", INCENDIARY, 30F, Tier.T2),
            spec(ModMissileItems.missile_cluster_strong, "strong_cl", FRAGMENTATION, 0F, Tier.T2, cluster(50)),
            spec(ModMissileItems.missile_buster_strong, "strong_bu", SHAPED, 15F, Tier.T2, shaped(3000F)),
            spec(ModMissileItems.missile_emp_strong, "strong_emp", EMP_FIELD, 0F, Tier.T2),
            spec(ModMissileItems.missile_stealth, "stealth", STANDARD, 20F, Tier.T2, b -> b.stealth(true)),
            spec(ModMissileItems.missile_burst, "huge", STANDARD, 50F, Tier.T3),
            spec(ModMissileItems.missile_inferno, "huge_inc", INCENDIARY, 50F, Tier.T3),
            spec(ModMissileItems.missile_rain, "huge_cl", FRAGMENTATION, 0F, Tier.T3, cluster(100)),
            spec(ModMissileItems.missile_drill, "huge_bu", SHAPED, 20F, Tier.T3, shaped(6000F)),
            spec(ModMissileItems.missile_shuttle, "shuttle", STANDARD, 20F, Tier.T3),
            spec(ModMissileItems.missile_nuclear, "atlas_nuclear", null, 0F, Tier.T4),
            spec(ModMissileItems.missile_nuclear_cluster, "atlas_thermo", null, 0F, Tier.T4),
            spec(ModMissileItems.missile_volcano, "atlas_tectonic", null, 0F, Tier.T4),
            spec(ModMissileItems.missile_doomsday, "atlas_doomsday", null, 0F, Tier.T4),
            spec(ModMissileItems.missile_doomsday_rusted, "atlas_doomsday_weathered", null, 0F, Tier.T4),
            spec(ModMissileItems.missile_n2, "n2", null, 0F, Tier.T4));

    /** Body -> entity-renderer scale (NTM {@code HbmEntityRenderers}). */
    private static final Map<String, Float> SCALES = Map.of("huge", 0.8F, "atlas", 1.5F, "n2", 1.5F,
            "stealth", 2.0F);

    private static volatile Map<Item, Spec> byItem;

    private NtmMissiles() {
    }

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path);
    }

    /** {@code warhead} null = NTM's own payload ({@code wfntm:ntm/<model>}). */
    private static Spec spec(Supplier<? extends Item> item, String model, @Nullable ResourceLocation warhead,
                             float blast, Tier tier, Consumer<MissileBuilder> extra) {
        return new Spec(item, model, warhead, blast, tier, extra);
    }

    private static Spec spec(Supplier<? extends Item> item, String model, @Nullable ResourceLocation warhead,
                             float blast, Tier tier) {
        return spec(item, model, warhead, blast, tier, b -> {
        });
    }

    private static Consumer<MissileBuilder> cluster(int fragments) {
        return b -> b.fragmentCount(fragments).explosionOffset(CLUSTER_AIRBURST);
    }

    private static Consumer<MissileBuilder> shaped(float penetrationMm) {
        return b -> b.threat(ThreatKind.HEAT, 0F, penetrationMm);
    }

    public static ResourceLocation model(String name) {
        return rl(name);
    }

    public static void init() {
        for (String name : List.of("micro", "micro_taint", "micro_test", "micro_schrab", "micro_bhole", "micro_emp",
                "v2", "v2_decoy", "v2_inc", "v2_bu", "v2_cl", "strong", "strong_inc", "strong_bu", "strong_emp",
                "strong_cl", "huge", "huge_inc", "huge_cl", "huge_bu", "atlas_nuclear", "atlas_thermo",
                "atlas_doomsday", "atlas_doomsday_weathered", "atlas_tectonic", "n2", "stealth", "abm", "shuttle")) {
            String body = name.contains("_") ? name.substring(0, name.indexOf('_')) : name;
            MissileModels.register(rl(name), rl("entity/missiles/" + name), SCALES.getOrDefault(body, 1.0F));
        }

        for (ResourceLocation id : List.of(STANDARD, FRAGMENTATION, SHAPED, MININUKE, INERT)) {
            Warheads.require(id);
        }
        Warheads.register(INCENDIARY, NtmMissiles::incendiary);
        Warheads.register(EMP, (source, pos) -> EMPWarhead.pulse(source.level(), pos, 50, 10));
        // NTM EntityEMP: r100 field; lock = its 30 s burst
        Warheads.register(EMP_FIELD, (source, pos) -> EMPWarhead.pulse(source.level(), pos, 100, 30));
        Warheads.register(CUSTOM_PAYLOAD, NtmMissiles::customPayload);
        for (Spec spec : SPECS) {
            if (spec.warhead == null) {
                Warheads.register(ntmPayload(spec), (source, pos) -> ntmPayload(spec.item.get(), source, pos));
            }
        }

        TileEntityLaunchPadBase.MISSILE_OVERRIDE.register((pad, stack, start, targetX, targetZ, tracking) ->
                launch(pad, stack, start, targetX, targetZ));
        TileEntityCustomMissileLauncher.CUSTOM_MISSILE_OVERRIDE.register(NtmMissiles::launchCustom);

        TileEntityMachineRadarNT.classes.add(MissileEntity.class);
        TileEntityMachineRadarNT.converters.add(scan -> {
            if (!(scan.entity() instanceof MissileEntity m) || !scan.params().scanMissiles) {
                return null;
            }
            CompoundTag data = m.getPersistentData();
            if (data.getBoolean(RADAR_HIDDEN)) {
                return null;
            }
            String name = data.contains(RADAR_NAME) ? data.getString(RADAR_NAME) : "Unknown";
            int level = data.contains(RADAR_LEVEL) ? data.getInt(RADAR_LEVEL) : IRadarDetectableNT.SPECIAL;
            return new RadarEntry(name, level, m.getBlockX(), m.getBlockY(), m.getBlockZ(), RadarEntry.dimOf(m),
                    m.getId(), !(scan.params().smartMode && m.getDeltaMovement().y >= 0D));
        });
    }

    private static ResourceLocation ntmPayload(Spec spec) {
        return rl("ntm/" + spec.model);
    }

    @Nullable
    private static Spec specOf(Item item) {
        if (byItem == null) {
            Map<Item, Spec> map = new IdentityHashMap<>();
            for (Spec spec : SPECS) {
                map.put(spec.item.get(), spec);
            }
            byItem = map;
        }
        return byItem.get(item);
    }

    /**
     * Lifts the missile's cruise over the ground on its way: WFLib's own look-ahead sees some 50 blocks of loaded ground,
     * too late for a mountain at these speeds. Every block of loaded ground counts, before it leaves; the rest is asked
     * of the world generator, off-thread, while it climbs.
     * shortcut: not loaded = a point every 16 blocks or more, no buildings, no thin spires.
     */
    private static void clearGround(MissileEntity missile, Vec3 start, int targetX, int targetZ) {
        if (!(missile.level() instanceof ServerLevel level)) {
            return;
        }
        Vec3 target = NtmSeams.seen(level, start, new Vec3(targetX + 0.5D, start.y, targetZ + 0.5D));
        double length = target.subtract(start).horizontalDistance();
        int points = Math.max(1, Mth.ceil(length));
        int sparse = Math.max(16, points / 256);
        double highest = Double.NEGATIVE_INFINITY;
        List<BlockPos> unseen = new ArrayList<>();
        for (int i = 0; i <= points; i++) {
            Vec3 p = start.lerp(target, (double) i / points);
            double[] at = NtmSeams.walked(level, start.x, start.z, p.x, p.z);
            BlockPos column = BlockPos.containing(at[0], 0, at[1]);
            LevelChunk chunk = level.getChunkSource().getChunkNow(column.getX() >> 4, column.getZ() >> 4);
            if (chunk == null) {
                if (i % sparse == 0) {
                    unseen.add(column);
                }
                continue;
            }
            double clear = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, column.getX(), column.getZ())
                    + GROUND_CLEARANCE;
            // it leans over from half its climb: by the pad, clear at two thirds of it
            highest = Math.max(highest, length * i / points < CLIMB_OUT ? start.y + (clear - start.y) * 1.5D : clear);
        }
        raise(level, missile, highest);
        if (unseen.isEmpty()) {
            return;
        }
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState random = level.getChunkSource().randomState();
        CompletableFuture.supplyAsync(() -> unseen.stream().mapToInt(c -> generator.getBaseHeight(c.getX(), c.getZ(),
                        Heightmap.Types.MOTION_BLOCKING, level, random)).max().getAsInt() + GROUND_CLEARANCE,
                        Util.backgroundExecutor())
                .thenAcceptAsync(altitude -> raise(level, missile, altitude), level.getServer());
    }

    private static void raise(ServerLevel level, MissileEntity missile, double altitude) {
        SimMissile sim = missile.isRemoved() ? SimMissileManager.find(level, missile.getUUID()) : null;
        if (sim != null) {
            sim.cruiseAltitude = Math.max(sim.cruiseAltitude, altitude);
            sim.simY = Math.max(sim.simY, altitude);
        }
        MissileFlightAccessor flight = (MissileFlightAccessor) (Object) missile.flight();
        flight.wfntm$cruiseAltitude(Math.max(missile.flight().getCruiseAltitude(), altitude));
    }

    @Nullable
    private static Entity launch(TileEntityLaunchPadBase pad, ItemStack stack, Vec3 start, int targetX, int targetZ) {
        Spec spec = specOf(stack.getItem());
        if (spec == null) {
            return null;
        }
        Level level = pad.getLevel();
        MissileBuilder b = MissileEntity.builder(MissileContent.STEALTH_MISSILE.get(), level)
                .model(rl(spec.model))
                .detonation(spec.warhead != null ? spec.warhead : ntmPayload(spec))
                .target(new Vec3(targetX + 0.5D, start.y, targetZ + 0.5D))
                .highAltitude(spec.tier.altitude)
                .cruiseSpeed(spec.tier.speed)
                .fuel(FuelType.LIQUID, 24_000);
        if (spec.blast > 0F) {
            b.blast(spec.blast, true);
        }
        spec.extra.accept(b);
        MissileEntity missile = b.build();
        clearGround(missile, start, targetX, targetZ);
        missile.moveTo(start.x, start.y, start.z, 0F, 0F);
        missile.setDeltaMovement(0D, 1D, 0D);
        missile.setOwner(pad.detonator);
        missile.setGroundTarget();
        Entity ntm = TileEntityLaunchPadBase.createMissileEntity(level, stack.getItem(), (float) start.x,
                (float) start.y, (float) start.z, targetX, targetZ);
        radar(missile, (EntityMissileBaseNT) ntm);
        return missile;
    }

    @Nullable
    private static Entity launchCustom(TileEntityCustomMissileLauncher launcher, ItemStack stack,
                                       @Nullable MissileStruct struct, Vec3 spawn, int targetX, int targetZ) {
        if (struct == null || struct.fuselage() == null) {
            return null;
        }
        Level level = launcher.getLevel();
        ItemCustomMissilePart fuselage = struct.fuselage();
        ItemCustomMissilePart warhead = struct.warhead();
        ItemCustomMissilePart thruster = struct.thruster();
        WarheadType type = warhead == null ? null : warhead.warheadType();
        float strength = warhead == null ? 0F : warhead.warheadStrength();
        Tier tier = fuselage.bottom == PartSize.SIZE_20 ? Tier.T3 : fuselage.bottom == PartSize.SIZE_15 ? Tier.T2 : Tier.T1;
        String model = tier == Tier.T3 ? "huge" : tier == Tier.T2 ? "strong" : "v2";
        int fuelTicks = thruster == null || thruster.consumption() <= 0F ? 0
                : (int) (fuselage.fuelAmount() / thruster.consumption());

        CompoundTag look = new CompoundTag();
        look.put(STRUCT, MissileStruct.CODEC.encodeStart(NbtOps.INSTANCE, struct).getOrThrow());
        MissileBuilder b = MissileEntity.builder(MissileContent.STEALTH_MISSILE.get(), level)
                .model(rl(model))
                .look(CUSTOM_LOOK, look)
                .target(new Vec3(targetX + 0.5D, spawn.y, targetZ + 0.5D))
                .highAltitude(tier.altitude)
                .cruiseSpeed(tier.speed)
                .fuel(FuelType.LIQUID, fuelTicks);
        if (type == null) {
            b.detonation(INERT);
        } else if (type == WarheadType.HE && type.impactCustom == null) {
            b.detonation(STANDARD).blast(strength, true);
        } else if (type == WarheadType.INC && type.impactCustom == null) {
            b.detonation(INCENDIARY).blast(strength, true);
        } else if (type == WarheadType.BUSTER && type.impactCustom == null) {
            b.detonation(SHAPED).blast(strength, true).threat(ThreatKind.HEAT, 0F, strength * 200F);
        } else if (type == WarheadType.CLUSTER && type.impactCustom == null) {
            b.detonation(FRAGMENTATION).fragmentCount(Math.max(1, (int) (strength * 5F)))
                    .explosionOffset(CLUSTER_AIRBURST);
        } else {
            b.detonation(CUSTOM_PAYLOAD);
        }
        MissileEntity missile = b.build();
        clearGround(missile, spawn, targetX, targetZ);
        missile.moveTo(spawn.x, spawn.y, spawn.z, 0F, 0F);
        missile.setDeltaMovement(0D, 1D, 0D);
        missile.setGroundTarget();
        radar(missile, customProxy(level, struct, spawn, targetX, targetZ));
        return missile;
    }

    /** NTM radar blip = the NTM missile it replaces. */
    private static void radar(MissileEntity missile, EntityMissileBaseNT ntm) {
        CompoundTag data = missile.getPersistentData();
        data.putString(RADAR_NAME, ntm.getRadarName());
        data.putInt(RADAR_LEVEL, ntm.getBlipLevel());
        data.putBoolean(RADAR_HIDDEN, !ntm.canBeSeenBy(null));
    }

    private static EntityMissileCustom customProxy(Level level, MissileStruct struct, Vec3 at, int targetX,
                                                   int targetZ) {
        return new EntityMissileCustom(level, (float) at.x, (float) at.y, (float) at.z, targetX, targetZ,
                stack(struct.warhead()), stack(struct.fuselage()), stack(struct.fins()), stack(struct.thruster()));
    }

    private static ItemStack stack(@Nullable Item item) {
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }

    /** NTM {@code explodeStandard(size, ..., fire=true)} on AEF. */
    private static void incendiary(WarheadCarrier source, Vec3 pos) {
        Level level = source.level();
        if (level.isClientSide) {
            return;
        }
        float size = source.blastSize();
        var xnt = new ExplosionAEF(level, pos.x, pos.y, pos.z, size, source.exploder());
        if (source.breaksBlocks()) {
            xnt.setBlockAllocator(new BlockAllocatorStandard(size < 20F ? 24 : 48));
            xnt.setBlockProcessor(new BlockProcessorStandard().setNoDrop().withBlockEffect(new BlockMutatorFire()));
        }
        xnt.setEntityProcessor(new EntityProcessorCross().withRangeMod(2F));
        xnt.setPlayerProcessor(new PlayerProcessorStandard());
        xnt.igniterFaction(source.igniterFactionId());
        xnt.explode();
        ExplosionCreator.composeEffectStandard(level, pos.x, pos.y, pos.z);
    }

    /** NTM's own warhead: its missile entity, unspawned, impacts at {@code pos}. */
    private static void ntmPayload(Item item, WarheadCarrier source, Vec3 pos) {
        Level level = source.level();
        if (level.isClientSide) {
            return;
        }
        EntityMissileBaseNT ntm = (EntityMissileBaseNT) TileEntityLaunchPadBase.createMissileEntity(level, item,
                (float) pos.x, (float) pos.y, (float) pos.z, (int) pos.x, (int) pos.z);
        impact(ntm, (Entity) source, pos);
    }

    private static void customPayload(WarheadCarrier source, Vec3 pos) {
        Level level = source.level();
        if (level.isClientSide) {
            return;
        }
        MissileEntity missile = (MissileEntity) source;
        MissileStruct struct = MissileStruct.CODEC.parse(NbtOps.INSTANCE, missile.getLookData().get(STRUCT))
                .getOrThrow();
        impact(customProxy(level, struct, pos, (int) pos.x, (int) pos.z), missile, pos);
    }

    private static void impact(EntityMissileBaseNT ntm, Entity carrier, Vec3 pos) {
        ntm.setPos(pos);
        ntm.setDeltaMovement(carrier.getDeltaMovement());
        Owners.inherit(ntm, carrier);
        ntm.onMissileImpact(new BlockHitResult(pos, Direction.UP, BlockPos.containing(pos), false));
    }
}
