package com.wf.wfntm.gun;

import com.hbm.blocks.ModBlocks;
import com.hbm.blocks.ModFallingBlocks;
import com.hbm.blocks.machine.rbmk.ModRBMKBlocks;
import com.hbm.blocks.multiblock.MultiblockSurface;
import com.hbm.interfaces.IRepairable;
import com.mojang.serialization.Codec;
import com.wf.mineassault.gun.CellRef;
import com.wf.mineassault.gun.Cells;
import com.wf.mineassault.gun.Guns;
import com.wf.mineassault.pack.api.feature.Features;
import com.wf.mineassault.pack.api.feature.GunFeature;
import com.wf.mineassault.pack.api.feature.PackFeature;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.gun.client.NtmExtinguisherFx;
import com.wf.wfntm.gun.client.NtmExtinguisherTextures;
import com.wf.wfntm.fire.NtmFire;
import com.wf.wflib.fire.api.FireLingeringEntity;
import com.wf.wflib.fire.api.FireType;
import com.wf.wflib.fire.api.FireTypes;
import com.wf.wflib.fire.api.WFFire;
import com.wf.wflib.mist.api.spray.SprayContact;
import com.wf.wflib.mist.api.spray.SprayJet;
import com.wf.wflib.mist.api.spray.SprayJets;
import com.wf.wflib.mist.api.spray.SprayLook;
import com.wf.wflib.mist.api.spray.SprayStream;
import com.wf.wflib.mist.api.spray.Sprays;
import com.wf.wflib.mist.api.spray.client.SprayLooks;
import dev.golem.core.world.Protection;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Set;

/**
 * The fire extinguisher on NTM's own tanks ({@code hbm:ammo_fireext}, {@code _foam}, {@code _sand}): a wide cone of foam,
 * water or sand. Foam puts out everything (vanilla, WFLib and NTM fire, burning machines) and leaves foam on the ground;
 * sand almost as well and leaves more of it; water only the plain flames, sometimes, and leaves nothing.
 *
 * <p>The tank is the fluid cell ({@code wfntm:extinguisher_tank}): 300 units, read as a stand-in fluid so the pack's
 * {@code fluid} feed takes it. The stand-in doubles as the parcel look's key (water / calcium solution / alumina).
 */
public final class NtmExtinguisher {
    static final int CAPACITY = 300;
    private static final String LEFT = "wfntm_left";

    public enum Mode {
        FOAM("ammo_fireext_foam", () -> com.hbm.inventory.fluid.Fluids.CALCIUM_SOLUTION.getFluid(), 24F, 9, 1.0F, 1.0F, 22),
        WATER("ammo_fireext", () -> net.minecraft.world.level.material.Fluids.WATER, 14F, 6, 0.55F, 0F, 26),
        SAND("ammo_fireext_sand", () -> com.hbm.inventory.fluid.Fluids.ALUMINA.getFluid(), 30F, 10, 0.8F, 1.0F, 18);

        final String item;
        final java.util.function.Supplier<Fluid> standIn;
        /** Cone half-angle (deg), parcels a tick, chance a fire block / burning thing is put out per contact, how much is left on the ground, life. */
        final float cone, strength, ground;
        final int parcels, life;

        Mode(String item, java.util.function.Supplier<Fluid> standIn, float cone, int parcels, float strength, float ground, int life) {
            this.item = item;
            this.standIn = standIn;
            this.cone = cone;
            this.parcels = parcels;
            this.strength = strength;
            this.ground = ground;
            this.life = life;
        }

        /** Its {@link SprayJets} id. */
        public ResourceLocation jet() {
            return id("ext_" + name().toLowerCase());
        }

        @Nullable
        static Mode of(ItemStack s) {
            if (s.isEmpty()) {
                return null;
            }
            ResourceLocation key = BuiltInRegistries.ITEM.getKey(s.getItem());
            if (!"hbm".equals(key.getNamespace())) {
                return null;
            }
            for (Mode m : values()) {
                if (m.item.equals(key.getPath())) {
                    return m;
                }
            }
            return null;
        }
    }

    private NtmExtinguisher() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path);
    }

    public static void init(IEventBus modBus) {
        Features.REGISTRY.register(id("extinguisher"), new GunFeature<Unit>() {
            @Override
            public Codec<Unit> codec() {
                return Codec.unit(Unit.INSTANCE);
            }

            @Override
            public Set<Target> targets() {
                return Set.of(PackFeature.Target.GUN);
            }

            @Override
            public boolean held(ServerPlayer p, ItemStack gun, GunDef def, Unit config, Vec3 origin, Vec3 dir) {
                spray(p, gun, origin, dir);
                return true;
            }
        });
        Cells.FLUID.register(id("extinguisher_tank"), new Cells.FluidSource() {
            @Nullable
            @Override
            public FluidStack contents(ItemStack s) {
                Mode m = Mode.of(s);
                return m == null ? null : new FluidStack(m.standIn.get(), left(s));
            }

            @Override
            public int capacity(ItemStack s) {
                return CAPACITY;
            }

            @Override
            public ItemStack drained(ItemStack s, int mb) {
                ItemStack out = s.copy();
                int left = left(s) - mb;
                CustomData.update(DataComponents.CUSTOM_DATA, out, tag -> tag.putInt(LEFT, left));
                return out;
            }
        });
        modBus.addListener(FMLCommonSetupEvent.class, e -> e.enqueueWork(NtmExtinguisher::registerJets));
    }

    /** Client: the gun's own jet, and the same fluids as billboards when something else sprays them. */
    public static void initClient() {
        NtmExtinguisherFx.init();
        SprayLooks.RESOLVERS.register(id("extinguisher"), 10, (fluid, burning) -> {
            if (burning) {
                return null;
            }
            for (Mode m : Mode.values()) {
                if (m.standIn.get() == fluid) {
                    NtmExtinguisherTextures.ensure();
                    return switch (m) {
                        case FOAM -> new SprayLook(0xFFFFFF, 0xDCE4EC, 1F, 0.15F, 0.3F, 1.7F, false, NtmExtinguisherTextures.FOAM).shaded(SprayLook.Material.FOAM);
                        case WATER -> new SprayLook(0xE8F4FF, 0xA8D0FF, 1F, 0.2F, 0.14F, 0.34F, false, NtmExtinguisherTextures.WATER).shaded(SprayLook.Material.DROPLET);
                        case SAND -> new SprayLook(0xD6BC7C, 0xBFA062, 1F, 0.2F, 0.22F, 1.2F, false, NtmExtinguisherTextures.SAND).shaded(SprayLook.Material.GRAIN);
                    };
                }
            }
            return null;
        });
    }

    /** Units left in a tank; absent = full. */
    static int left(ItemStack s) {
        CompoundTag tag = s.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(LEFT) ? tag.getInt(LEFT) : CAPACITY;
    }

    private static void registerJets() {
        for (Mode m : Mode.values()) {
            float gravity = m == Mode.SAND ? 0.05F : m == Mode.WATER ? 0.04F : 0.03F;
            SprayJets.register(m.jet(), new SprayJet(m == Mode.WATER ? 0.95F : 0.8F, gravity, 0.96F, 0.8F, m.life,
                    0.25F, 0.02F, SprayJet.Surface.STOP, false, new Contact(m)));
        }
    }

    private static void spray(ServerPlayer p, ItemStack gun, Vec3 origin, Vec3 dir) {
        Mode m = Mode.of(Guns.state(gun).cell().map(CellRef::stack).orElse(ItemStack.EMPTY));
        if (m == null) {
            return;
        }
        Sprays.jet(p.serverLevel(), new SprayStream(p, 0, m.jet(), false, null), m.standIn.get(), origin, dir, m.cone,
                m.parcels);
    }

    private record Contact(Mode mode) implements SprayJet.Hit {
        @Override
        public void entity(ServerLevel level, SprayContact at, Entity target) {
            if (target instanceof FireLingeringEntity patch) {
                if (puts(level, patch.getFireType())) {
                    patch.discard();
                }
                return;
            }
            if (!(target instanceof LivingEntity living)) {
                return;
            }
            if (level.random.nextFloat() < mode.strength) {
                living.clearFire();
            }
            var data = WFFire.get(living);
            for (FireType type : FireTypes.all()) {
                if (data.isBurning(type) && puts(level, type)) {
                    data.setTicks(type, 0);
                }
            }
        }

        @Override
        public void block(ServerLevel level, SprayContact at, BlockHitResult hit) {
            BlockPos centre = hit.getBlockPos();
            boolean fizz = false;
            for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-1, -1, -1), centre.offset(1, 1, 1))) {
                if (level.random.nextFloat() >= mode.strength) {
                    continue;
                }
                BlockState state = level.getBlockState(pos);
                if (state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)) {
                    if (Protection.mayAlter(level, pos, Protection.Source.NONE, Protection.Cause.FLUID)) {
                        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                        fizz = true;
                    }
                } else if (state.getBlock() instanceof CampfireBlock && state.getValue(BlockStateProperties.LIT)) {
                    level.setBlockAndUpdate(pos, state.setValue(BlockStateProperties.LIT, false));
                    fizz = true;
                }
            }
            // WFLib / NTM fire patches standing there
            AABB area = new AABB(centre).inflate(1.5);
            for (FireLingeringEntity patch : level.getEntitiesOfClass(FireLingeringEntity.class, area)) {
                if (puts(level, patch.getFireType()) && level.random.nextFloat() < mode.strength) {
                    patch.discard();
                    fizz = true;
                }
            }
            // burning machines (reactors and the like): NTM's own extinguish callback
            BlockEntity core = MultiblockSurface.coreEntity(level, centre);
            if (core instanceof IRepairable repairable) {
                repairable.tryExtinguish(level, centre, switch (mode) {
                    case FOAM -> IRepairable.EnumExtinguishType.FOAM;
                    case WATER -> IRepairable.EnumExtinguishType.WATER;
                    case SAND -> IRepairable.EnumExtinguishType.SAND;
                });
                fizz = true;
            }
            if (fizz) {
                level.playSound(null, hit.getLocation().x, hit.getLocation().y, hit.getLocation().z,
                        SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.6F, 1.5F + level.random.nextFloat() * 0.5F);
            }
            if (mode == Mode.FOAM) {
                layer(level, centre.relative(hit.getDirection()), ModRBMKBlocks.foam_layer.get(), ModBlocks.block_foam.get());
            } else if (mode == Mode.SAND) {
                // sand covers more ground than foam: the face and a neighbour or two
                BlockPos face = centre.relative(hit.getDirection());
                layer(level, face, ModRBMKBlocks.sand_boron_layer.get(), ModFallingBlocks.sand_boron.get());
                for (int i = 0; i < 2; i++) {
                    BlockPos near = face.offset(level.random.nextInt(3) - 1, 0, level.random.nextInt(3) - 1);
                    layer(level, near, ModRBMKBlocks.sand_boron_layer.get(), ModFallingBlocks.sand_boron.get());
                }
            }
        }

        /** Whether this agent can put out a {@code type} fire: foam everything, sand all but the balefire family, water plain flames. */
        private boolean puts(ServerLevel level, FireType type) {
            boolean chemical = type == NtmFire.BALEFIRE || type == NtmFire.BLACK_FIRE;
            boolean ok = switch (mode) {
                case FOAM -> true;
                case SAND -> !chemical;
                case WATER -> type == FireType.NORMAL;
            };
            return ok && level.random.nextFloat() < Math.max(mode.strength, 0.5F);
        }

        private static void layer(ServerLevel level, BlockPos pos, Block layer, Block full) {
            BlockState state = level.getBlockState(pos);
            if (!state.is(layer) && !state.canBeReplaced()) {
                return;
            }
            if (!Protection.mayAlter(level, pos, Protection.Source.NONE, Protection.Cause.FLUID)
                    || !layer.defaultBlockState().canSurvive(level, pos)) {
                return;
            }
            if (!state.is(layer)) {
                level.setBlockAndUpdate(pos, layer.defaultBlockState());
            } else {
                int layers = state.getValue(SnowLayerBlock.LAYERS);
                level.setBlockAndUpdate(pos, layers < 7 ? state.setValue(SnowLayerBlock.LAYERS, layers + 1)
                        : full.defaultBlockState());
            }
        }
    }
}
