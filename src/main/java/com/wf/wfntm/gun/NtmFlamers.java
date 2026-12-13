package com.wf.wfntm.gun;

import com.hbm.explosion.vanillant.ExplosionVNT;
import com.hbm.explosion.vanillant.standard.EntityProcessorCrossSmooth;
import com.hbm.explosion.vanillant.standard.ExplosionEffectWeapon;
import com.hbm.explosion.vanillant.standard.PlayerProcessorStandard;
import com.hbm.inventory.fluid.Fluids;
import com.hbm.items.ModAmmoItems;
import com.hbm.items.weapon.sedna.BulletConfig;
import com.hbm.items.weapon.sedna.factory.XFactoryFlamer;
import com.hbm.lib.ModDamageSources;
import com.hbm.util.EntityDamageUtil;
import com.mojang.serialization.Codec;
import com.wf.mineassault.gun.CellRef;
import com.wf.mineassault.gun.Cells;
import com.wf.mineassault.gun.Guns;
import com.wf.mineassault.pack.api.feature.Features;
import com.wf.mineassault.pack.api.feature.GunFeature;
import com.wf.mineassault.pack.api.feature.PackFeature;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.mist.api.WFFluids;
import com.wf.wflib.fire.api.FireLingeringEntity;
import com.wf.wflib.fire.api.FireType;
import com.wf.wflib.fire.api.WFFire;
import com.wf.wflib.mist.api.spray.SprayContact;
import com.wf.wfntm.fire.NtmFire;
import com.wf.wflib.mist.api.spray.SprayJet;
import com.wf.wflib.mist.api.spray.SprayJets;
import com.wf.wflib.mist.api.spray.SprayStream;
import com.wf.wflib.mist.api.spray.Sprays;
import dev.golem.core.world.Protection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * NTM flamers on WFLib spray parcels: seated canister -> fuel -> NTM flame {@link BulletConfig} of the variant -> jet
 * {@code wfntm:<config>} (life, velocity, gravity, spread, projectiles) + NTM impact lambdas as contacts.
 * Divergences: flames pass through bodies (one contact per target per tick, damage x projectiles); burnable test =
 * NeoForge {@code isFlammable}; daybreaker cadence = held feature every {@link #DAYBREAKER_DELAY} ticks.
 */
public final class NtmFlamers {

    /** NTM {@code setReloadCount(500)}: rounds per canister = mB-equivalent units. */
    public static final int CANISTER = 500;
    /** NTM daybreaker receiver {@code delay(10)}. */
    static final int DAYBREAKER_DELAY = 10;
    private static final String LEFT = "wfntm_fuel";
    /** Contact radius of a flame parcel and its growth per tick: NTM's 0.3 + 0.01/t made a jet a 2.6 block wide wall. */
    private static final float FLAME_RADIUS = 0.15F;
    private static final float FLAME_GROWTH = 0.004F;
    /** A stream that hits a surface leaves a small patch burning on it: width, height, ticks. */
    private static final float STICK_WIDTH = 1.1F, STICK_HEIGHT = 0.6F;
    private static final float CANISTER_RADIUS = 0.2F;

    public enum Variant implements StringRepresentable {
        FLAMER("flamer"), TOPAZ("topaz"), DAYBREAKER("daybreaker");

        static final Codec<Variant> CODEC = StringRepresentable.fromEnum(Variant::values);
        private final String name;

        Variant(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }

        float damage() {
            return switch (this) {
                case FLAMER -> XFactoryFlamer.GUN_FLAMER_DAMAGE.get();
                case TOPAZ -> XFactoryFlamer.GUN_TOPAZ_DAMAGE.get();
                case DAYBREAKER -> XFactoryFlamer.GUN_DAYBREAKER_DAMAGE.get();
            };
        }
    }

    public enum Fuel {
        DIESEL(() -> ModAmmoItems.flame_diesel.get(), () -> Fluids.DIESEL.getFluid()),
        GAS(() -> ModAmmoItems.flame_gas.get(), () -> Fluids.GAS.getFluid()),
        NAPALM(() -> ModAmmoItems.flame_napalm.get(), () -> WFFluids.NAPALM.get()),
        BALEFIRE(() -> ModAmmoItems.flame_balefire.get(), () -> Fluids.BALEFIRE.getFluid());

        final Supplier<Item> canister;
        final Supplier<Fluid> fluid;

        Fuel(Supplier<Item> canister, Supplier<Fluid> fluid) {
            this.canister = canister;
            this.fluid = fluid;
        }

        @Nullable
        static Fuel of(ItemStack s) {
            for (Fuel f : values()) {
                if (s.is(f.canister.get())) {
                    return f;
                }
            }
            return null;
        }
    }

    public record Config(Variant variant) {
        static final Codec<Config> CODEC = Variant.CODEC.fieldOf("variant").xmap(Config::new, Config::variant)
                .codec();
    }

    private static final Map<Variant, Map<Fuel, ResourceLocation>> JETS = new EnumMap<>(Variant.class);

    private NtmFlamers() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path);
    }

    public static void init(IEventBus modBus) {
        Features.REGISTRY.register(id("flamer"), new GunFeature<Config>() {
            @Override
            public Codec<Config> codec() {
                return Config.CODEC;
            }

            @Override
            public Set<Target> targets() {
                return Set.of(PackFeature.Target.GUN);
            }

            @Override
            public boolean held(ServerPlayer p, ItemStack gun, GunDef def, Config config, Vec3 origin, Vec3 dir) {
                fire(p, gun, config.variant(), origin, dir);
                return true;
            }

            @Override
            public boolean igniting() {
                return true;
            }
        });
        Cells.FLUID.register(id("flame_canister"), new Cells.FluidSource() {
            @Nullable
            @Override
            public FluidStack contents(ItemStack s) {
                Fuel f = Fuel.of(s);
                return f == null ? null : new FluidStack(f.fluid.get(), total(s));
            }

            @Override
            public int capacity(ItemStack s) {
                return CANISTER;
            }

            @Override
            public ItemStack drained(ItemStack s, int mb) {
                ItemStack out = s.copy();
                int left = total(s) - mb;
                CustomData.update(DataComponents.CUSTOM_DATA, out, tag -> tag.putInt(LEFT, left));
                return out;
            }
        });
        // NTM bullet configs exist once its items have registered.
        modBus.addListener(FMLCommonSetupEvent.class, e -> e.enqueueWork(NtmFlamers::registerJets));
    }

    /** Rounds left in a canister; absent = full. */
    static int total(ItemStack s) {
        CompoundTag tag = s.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(LEFT) ? tag.getInt(LEFT) : CANISTER;
    }

    private static BulletConfig config(Variant v, Fuel f) {
        return switch (v) {
            case FLAMER -> switch (f) {
                case DIESEL -> XFactoryFlamer.flame_diesel;
                case GAS -> XFactoryFlamer.flame_gas;
                case NAPALM -> XFactoryFlamer.flame_napalm;
                case BALEFIRE -> XFactoryFlamer.flame_balefire;
            };
            case TOPAZ -> switch (f) {
                case DIESEL -> XFactoryFlamer.flame_topaz_diesel;
                case GAS -> XFactoryFlamer.flame_topaz_gas;
                case NAPALM -> XFactoryFlamer.flame_topaz_napalm;
                case BALEFIRE -> XFactoryFlamer.flame_topaz_balefire;
            };
            case DAYBREAKER -> switch (f) {
                case DIESEL -> XFactoryFlamer.flame_daybreaker_diesel;
                case GAS -> XFactoryFlamer.flame_daybreaker_gas;
                case NAPALM -> XFactoryFlamer.flame_daybreaker_napalm;
                case BALEFIRE -> XFactoryFlamer.flame_daybreaker_balefire;
            };
        };
    }

    private static void registerJets() {
        for (Variant v : Variant.values()) {
            Map<Fuel, ResourceLocation> ids = new EnumMap<>(Fuel.class);
            for (Fuel f : Fuel.values()) {
                BulletConfig c = config(v, f);
                boolean canister = v == Variant.DAYBREAKER;
                ResourceLocation id = id("flame_" + v.getSerializedName() + "_" + f.name().toLowerCase());
                SprayJets.register(id, new SprayJet(c.velocity, c.gravity, 1F, 1F, c.expires,
                        canister ? CANISTER_RADIUS : FLAME_RADIUS, canister ? 0F : FLAME_GROWTH,
                        SprayJet.Surface.STOP, canister, new Contact(v, f, c)));
                ids.put(f, id);
            }
            JETS.put(v, ids);
        }
    }

    private static void fire(ServerPlayer p, ItemStack gun, Variant v, Vec3 origin, Vec3 dir) {
        ItemStack cell = Guns.state(gun).cell().map(CellRef::stack).orElse(ItemStack.EMPTY);
        Fuel f = Fuel.of(cell);
        if (f == null || v == Variant.DAYBREAKER && p.level().getGameTime() % DAYBREAKER_DELAY != 0) {
            return;
        }
        BulletConfig c = config(v, f);
        Sprays.jet(p.serverLevel(), new SprayStream(p, 0, JETS.get(v).get(f), true, null), f.fluid.get(), origin,
                dir, (float) Math.toDegrees(c.spread), c.projectilesMax);
    }

    /** NTM flame round impact: entity ignite + bullet damage; block linger / ignite; daybreaker blast + patch. */
    private record Contact(Variant variant, Fuel fuel, BulletConfig config) implements SprayJet.Hit {
        @Override
        public void entity(ServerLevel level, SprayContact at, Entity target) {
            if (variant == Variant.DAYBREAKER) {
                canister(level, at, at.position());
                return;
            }
            if (!(target instanceof LivingEntity living)) {
                return;
            }
            EntityDamageUtil.attackEntityFromIgnoreIFrame(living,
                    ModDamageSources.bullet(level, config.dmgClass.type(), at.owner(), at.owner()),
                    variant.damage() * config.damageMult * config.projectilesMax);
            if (fuel == Fuel.BALEFIRE) {
                WFFire.ignite(living, NtmFire.BALEFIRE, 200);
            } else {
                WFFire.ignite(living, FireType.NORMAL, 100);
            }
        }

        @Override
        public void block(ServerLevel level, SprayContact at, BlockHitResult hit) {
            if (variant == Variant.DAYBREAKER) {
                canister(level, at, hit.getLocation());
                return;
            }
            switch (fuel) {
                case DIESEL -> {
                    if (!ignite(level, at, hit)) {
                        linger(level, hit, STICK_WIDTH, STICK_HEIGHT, 100, FireType.NORMAL);
                    }
                }
                case GAS -> {
                    if (!ignite(level, at, hit)) {
                        linger(level, hit, STICK_WIDTH * 0.8F, STICK_HEIGHT, 40, FireType.NORMAL);
                    }
                }
                case NAPALM -> {
                    if (!ignite(level, at, hit)) {
                        linger(level, hit, STICK_WIDTH * 1.2F, STICK_HEIGHT, 200, FireType.NORMAL);
                    }
                }
                case BALEFIRE -> linger(level, hit, STICK_WIDTH * 1.4F, STICK_HEIGHT, 300, NtmFire.BALEFIRE);
            }
        }

        /** NTM daybreaker canister: {@code standardExplode} + wide patch; gas: blast only. */
        private void canister(ServerLevel level, SprayContact at, Vec3 c) {
            at.end();
            ExplosionVNT vnt = new ExplosionVNT(level, c.x, c.y, c.z, fuel == Fuel.NAPALM ? 7.5F : 5F, at.owner());
            vnt.setEntityProcessor(new EntityProcessorCrossSmooth(1, variant.damage() * config.damageMult)
                    .setupPiercing(config.armorThresholdNegation, config.armorPiercingPercent));
            vnt.setPlayerProcessor(new PlayerProcessorStandard());
            vnt.setSFX(new ExplosionEffectWeapon(10, 2.5F, 1F));
            vnt.explode();
            switch (fuel) {
                case DIESEL -> linger(level, c, 6F, 2F, 200, FireType.NORMAL);
                case NAPALM -> linger(level, c, 6F, 2F, 300, FireType.NORMAL);
                case BALEFIRE -> linger(level, c, 7.5F, 2.5F, 400, NtmFire.BALEFIRE);
                case GAS -> {
                }
            }
        }

        /** NTM {@code igniteIfPossible}: fire on the struck face of a burnable block. */
        private static boolean ignite(ServerLevel level, SprayContact at, BlockHitResult hit) {
            BlockPos pos = hit.getBlockPos();
            if (!level.getBlockState(pos).isFlammable(level, pos, hit.getDirection())) {
                return false;
            }
            BlockPos target = pos.relative(hit.getDirection());
            if (level.getBlockState(target).isAir()
                    && Protection.mayAlter(level, target, Protection.Source.of(at.owner()), Protection.Cause.FIRE)) {
                level.setBlockAndUpdate(target, Blocks.FIRE.defaultBlockState());
                return true;
            }
            return false;
        }

        /** The patch of a stream that struck a face: sits on that face (pushed a hair out of it), not inside the block. */
        private static void linger(ServerLevel level, BlockHitResult hit, float width, float height, int ticks, FireType type) {
            Vec3 n = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
            linger(level, hit.getLocation().add(n.scale(0.05)), width, height, ticks, type);
        }

        /** NTM {@code spawnFire}: one patch per spot; ignites as NTM's diesel / balefire patch. */
        private static void linger(ServerLevel level, Vec3 c, float width, float height, int ticks, FireType type) {
            if (!level.getEntitiesOfClass(FireLingeringEntity.class, new AABB(c, c).inflate(width / 2 + 0.5,
                    height / 2 + 0.5, width / 2 + 0.5)).isEmpty()) {
                return;
            }
            FireLingeringEntity.spawn(level, c.x, c.y, c.z, width, height, ticks, type)
                    .setIgniteTicks(type == NtmFire.BALEFIRE ? 100 : 60);
        }
    }
}
