package com.wf.wfntm.plant;

import com.hbm.api.energymk2.IEnergyConnectorBlock;
import com.hbm.blocks.multiblock.BlockMultiblockMachine;
import com.hbm.blocks.multiblock.MultiblockSurface;
import com.wf.combinedassault.vehicle.api.VehicleCatalogue;
import com.wf.wfntm.WfNtm;
import dev.golem.core.gui.Menus;
import dev.golem.core.registry.BlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.WorldlyContainerHolder;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.items.wrapper.SidedInvWrapper;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.stream.Stream;

/**
 * Vehicle Assembly Plant: a flat bed the finished vehicle drives off towards {@code FACING}. Power and items go in along
 * its long sides.
 */
public final class VehiclePlant extends BlockMultiblockMachine implements WorldlyContainerHolder, IEnergyConnectorBlock {

    static final int HALF_LENGTH = 6;
    /** Column of the arms and ports. */
    static final int SIDE = 4;
    public static final double BED = 0.25;
    /** Room a vehicle may take up. */
    static final double BED_WIDTH = 2 * SIDE - 1;
    static final double BED_LENGTH = 2 * HALF_LENGTH + 1;
    static final double CLEARANCE = 4;

    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(WfNtm.MOD_ID);
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(WfNtm.MOD_ID);
    static final DeferredRegister<BlockEntityType<?>> TILES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, WfNtm.MOD_ID);
    static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, WfNtm.MOD_ID);

    public static final DeferredBlock<VehiclePlant> BLOCK = BLOCKS.register("vehicle_plant", () -> new VehiclePlant(
            BlockBehaviour.Properties.of().strength(5.0F, 18.0F).sound(SoundType.METAL).requiresCorrectToolForDrops().noOcclusion()
                    .isSuffocating((state, level, pos) -> false).isViewBlocking((state, level, pos) -> false)));
    public static final DeferredItem<BlockItem> ITEM = ITEMS.registerSimpleBlockItem(BLOCK);
    /** What vehicles are built from, each in every metal; icons: tools/vehicle_parts.py, recipes: tools/vehicle_recipes.py. */
    public static final List<DeferredItem<Item>> PARTS = Stream.of("steel", "dura_steel", "aluminium", "titanium", "desh", "tcalloy")
            .flatMap(metal -> Stream.of("frame", "track", "wheel", "leg", "engine", "cockpit", "weapons", "launcher", "barrel", "armour",
                    "airframe", "wing", "canopy", "rotor", "jet_engine", "hull", "propeller").map(part -> "vehicle_" + part + "_" + metal))
            .map(part -> ITEMS.registerSimpleItem(part, new Item.Properties().stacksTo(16))).toList();
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<VehiclePlantTile>> TILE = TILES.register("vehicle_plant",
            () -> BlockEntities.ticking(VehiclePlantTile::new, VehiclePlantTile::clientTick, VehiclePlantTile::serverTick, BLOCK.get()));
    public static final DeferredHolder<MenuType<?>, MenuType<VehiclePlantMenu>> MENU = MENUS.register("vehicle_plant",
            () -> Menus.typeWithPos(VehiclePlantMenu::new));

    private VehiclePlant(Properties properties) {
        super(properties);
        bounding.add(new AABB(-HALF_LENGTH - 0.5, 0, -SIDE - 0.5, HALF_LENGTH + 0.5, BED, SIDE + 0.5)); // NTM's frame: length along x
    }

    public static void init(IEventBus modBus) {
        VehicleRecipes.declare();
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        TILES.register(modBus);
        MENUS.register(modBus);
        modBus.addListener(RegisterCapabilitiesEvent.class, event -> event.registerBlock(Capabilities.ItemHandler.BLOCK,
                (level, pos, state, be, side) -> {
                    WorldlyContainer plant = BLOCK.get().getContainer(state, level, pos);
                    return plant == null ? null : new SidedInvWrapper(plant, side);
                }, BLOCK.get()));
        modBus.addListener(BuildCreativeModeTabContentsEvent.class, event -> {
            if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
                event.accept(ITEM.get());
            } else if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
                PARTS.forEach(event::accept);
            }
        });
    }

    /** Where the vehicle's origin goes for its footprint to be centred on the bed; null = unknown or too big. */
    @Nullable
    public static Vec3 origin(BlockPos core, Direction facing, ResourceLocation vehicle) {
        AABB size = VehicleCatalogue.footprint(vehicle, Vec3.ZERO, 0, 1).orElse(null);
        // negated: a def without boxes has a NaN footprint
        if (size == null || !(size.getXsize() <= BED_WIDTH && size.getZsize() <= BED_LENGTH)) {
            return null;
        }
        Vec3 centre = new Vec3(size.getCenter().x, 0, size.getCenter().z).yRot((float) Math.toRadians(-facing.toYRot()));
        return Vec3.atBottomCenterOf(core).add(0, BED, 0).subtract(centre);
    }

    @Override
    protected BlockEntity createCoreBlockEntity(BlockPos pos, BlockState state) {
        return new VehiclePlantTile(pos, state);
    }

    @Override
    @Nullable
    public WorldlyContainer getContainer(BlockState state, LevelAccessor level, BlockPos pos) {
        BlockPos core = MultiblockSurface.coreOfAny(level, pos);
        return core != null && level.getBlockEntity(core) instanceof VehiclePlantTile plant ? plant : null;
    }

    @Override
    public int[] getDimensions() {
        return new int[]{0, 0, HALF_LENGTH, HALF_LENGTH, SIDE, SIDE};
    }

    @Override
    public int getOffset() {
        return HALF_LENGTH;
    }

    @Override
    protected void visitCells(BlockPos core, Direction facing, CellVisitor visitor) {
        super.visitCells(core, facing, visitor);
        Direction across = facing.getClockWise();
        for (int side = -SIDE; side <= SIDE; side += 2 * SIDE) {
            BlockPos flank = core.relative(across, side);
            for (int along = -HALF_LENGTH; along <= HALF_LENGTH; along++) {
                visitor.cell(flank.relative(facing, along), side > 0 ? MASK_WEST : MASK_EAST);
            }
        }
    }

    @Override
    protected void visitPassiveCells(BlockPos core, Direction facing, PassiveCellVisitor visitor) {
        Direction across = facing.getClockWise();
        for (int side = -SIDE; side <= SIDE; side += 2 * SIDE) {
            for (int along = -HALF_LENGTH; along <= HALF_LENGTH; along++) {
                visitor.passiveCell(core.relative(across, side).relative(facing, along), MASK_ALL, PASSIVE_POWER_IN | PASSIVE_ITEMS);
            }
        }
    }
}
