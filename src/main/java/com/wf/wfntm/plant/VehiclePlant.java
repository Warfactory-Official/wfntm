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
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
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
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * A flat bed the finished vehicle leaves towards {@code FACING}: Vehicle Assembly Plant, Aircraft Assembly Hall. Power and
 * items go in along its sides.
 */
public final class VehiclePlant extends BlockMultiblockMachine implements WorldlyContainerHolder, IEnergyConnectorBlock {

    /** Blocks from the core: {@code front} and {@code back} end, {@code side} of the bed, {@code edge} with the ports, {@code top}. */
    public enum Kind {
        GROUND("vehicle_plant", 6, 6, 4, 4, 0, 4, VehicleRecipes.GROUND),
        /** Measures: tools/aircraft_hall_model.py. */
        AIRCRAFT("aircraft_hall", 12, 24, 13, 18, 5, 7, VehicleRecipes.AIRCRAFT) {
            @Override
            boolean solid(int along, int out, int up) {
                if (along <= STORE) {
                    return Math.abs(out) <= 14 && (up == 0 || up == top || along == STORE || along == -back || Math.abs(out) == 14);
                }
                return up < 2 && Math.abs(out) > side && along >= -13;
            }
        };

        /** Front wall of the hall's workshop, which is hollow. */
        private static final int STORE = -17;

        public final String id;
        final int front;
        final int back;
        final int side;
        final int edge;
        final int top;
        /** Kept free over the bed. */
        final double clearance;
        public final VehicleRecipes recipes;

        Kind(String id, int front, int back, int side, int edge, int top, double clearance, VehicleRecipes recipes) {
            this.id = id;
            this.front = front;
            this.back = back;
            this.side = side;
            this.edge = edge;
            this.top = top;
            this.clearance = clearance;
            this.recipes = recipes;
        }

        /** Room a vehicle may take up. */
        double width() {
            return 2 * side - 1;
        }

        double length() {
            return 2 * front + 1;
        }

        /** Whether a full block stands there; the bed itself is flat. */
        boolean solid(int along, int out, int up) {
            return false;
        }

        boolean has(int along, int out, int up) {
            return solid(along, out, up) || up == 0 && Math.abs(out) <= side;
        }

        public DeferredBlock<VehiclePlant> block() {
            return this == GROUND ? BLOCK : HALL;
        }

        BlockEntityType<VehiclePlantTile> tile() {
            return (this == GROUND ? TILE : HALL_TILE).get();
        }
    }

    public static final double BED = 0.25;
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, BED * 16, 16);
    /** In the state: WFLib's vehicle physics asks for a cell's shape without a world to find its core in. */
    private static final BooleanProperty SOLID = BooleanProperty.create("solid");

    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(WfNtm.MOD_ID);
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(WfNtm.MOD_ID);
    static final DeferredRegister<BlockEntityType<?>> TILES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, WfNtm.MOD_ID);
    static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, WfNtm.MOD_ID);

    public static final DeferredBlock<VehiclePlant> BLOCK = block(Kind.GROUND), HALL = block(Kind.AIRCRAFT);
    public static final DeferredItem<BlockItem> ITEM = ITEMS.registerSimpleBlockItem(BLOCK), HALL_ITEM = ITEMS.registerSimpleBlockItem(HALL);
    /** What vehicles are built from, each in every metal; icons: tools/vehicle_parts.py, recipes: tools/vehicle_recipes.py. */
    public static final List<DeferredItem<Item>> PARTS = Stream.of("steel", "dura_steel", "aluminium", "titanium", "desh", "tcalloy")
            .flatMap(metal -> Stream.of("frame", "track", "wheel", "leg", "engine", "cockpit", "weapons", "launcher", "barrel", "armour",
                    "airframe", "wing", "canopy", "rotor", "jet_engine", "hull", "propeller").map(part -> "vehicle_" + part + "_" + metal))
            .map(part -> ITEMS.registerSimpleItem(part, new Item.Properties().stacksTo(16))).toList();
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<VehiclePlantTile>> TILE = tile(BLOCK), HALL_TILE = tile(HALL);
    public static final DeferredHolder<MenuType<?>, MenuType<VehiclePlantMenu>> MENU = MENUS.register("vehicle_plant",
            () -> Menus.typeWithPos(VehiclePlantMenu::new));

    public final Kind kind;

    private VehiclePlant(Kind kind) {
        super(BlockBehaviour.Properties.of().strength(5.0F, 18.0F).sound(SoundType.METAL).requiresCorrectToolForDrops().noOcclusion()
                .isSuffocating((state, level, pos) -> false).isViewBlocking((state, level, pos) -> false));
        this.kind = kind;
        registerDefaultState(defaultBlockState().setValue(SOLID, false));
        double front = -kind.front - 0.5, side = kind.side + 0.5; // NTM's frame: length along x, front at x-
        if (kind == Kind.GROUND) {
            bounding.add(new AABB(front, 0, -side, kind.back + 0.5, BED, side));
        } else {
            double store = -Kind.STORE - 0.5, edge = kind.edge + 0.5;
            bounding.add(new AABB(front, 0, -side, store, BED, side));
            bounding.add(new AABB(front, 0, -edge, 13.5, 2, -side));
            bounding.add(new AABB(front, 0, side, 13.5, 2, edge));
            bounding.add(new AABB(store, 0, -14.5, kind.back + 0.5, kind.top + 1, 14.5));
        }
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(SOLID);
    }

    @Override
    protected BlockState cellStateFor(int localX, int localY, int localZ, Direction facing, int shapeId) {
        return super.cellStateFor(localX, localY, localZ, facing, shapeId).setValue(SOLID, kind.solid(localZ, localX, localY));
    }

    private static DeferredBlock<VehiclePlant> block(Kind kind) {
        return BLOCKS.register(kind.id, () -> new VehiclePlant(kind));
    }

    private static DeferredHolder<BlockEntityType<?>, BlockEntityType<VehiclePlantTile>> tile(DeferredBlock<VehiclePlant> block) {
        return TILES.register(block.getId().getPath(),
                () -> BlockEntities.ticking(VehiclePlantTile::new, VehiclePlantTile::clientTick, VehiclePlantTile::serverTick, block.get()));
    }

    public static void init(IEventBus modBus) {
        VehicleRecipes.declare();
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        TILES.register(modBus);
        MENUS.register(modBus);
        modBus.addListener(RegisterCapabilitiesEvent.class, event -> event.registerBlock(Capabilities.ItemHandler.BLOCK,
                (level, pos, state, be, side) -> {
                    WorldlyContainer plant = ((VehiclePlant) state.getBlock()).getContainer(state, level, pos);
                    return plant == null ? null : new SidedInvWrapper(plant, side);
                }, BLOCK.get(), HALL.get()));
        modBus.addListener(BuildCreativeModeTabContentsEvent.class, event -> {
            if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
                event.accept(ITEM.get());
                event.accept(HALL_ITEM.get());
            } else if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
                PARTS.forEach(event::accept);
            }
        });
    }

    /** Where the vehicle's origin goes for its footprint to be centred on the bed; null = unknown or too big. */
    @Nullable
    public Vec3 origin(BlockPos core, Direction facing, ResourceLocation vehicle) {
        AABB size = VehicleCatalogue.footprint(vehicle, Vec3.ZERO, 0, 1).orElse(null);
        // negated: a def without boxes has a NaN footprint
        if (size == null || !(size.getXsize() <= kind.width() && size.getZsize() <= kind.length())) {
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
    protected VoxelShape shapeAt(BlockState state, BlockGetter level, BlockPos pos, boolean forCollision) {
        return state.getValue(SOLID) ? Shapes.block() : SHAPE;
    }

    @Override
    public int[] getDimensions() {
        return new int[]{kind.top, 0, kind.back, kind.front, kind.edge, kind.edge};
    }

    @Override
    public int getOffset() {
        return kind.front;
    }

    @Override
    protected void visitCells(BlockPos core, Direction facing, CellVisitor visitor) {
        Direction across = facing.getCounterClockWise(); // x+ in NTM's local frame
        for (int up = 0; up <= kind.top; up++) {
            for (int along = -kind.back; along <= kind.front; along++) {
                for (int out = -kind.edge; out <= kind.edge; out++) {
                    if (kind.has(along, out, up) && (along != 0 || out != 0 || up != 0)) {
                        visitor.cell(core.relative(facing, along).relative(across, out).above(up),
                                up > 0 || Math.abs(out) != kind.edge ? MASK_NONE : out > 0 ? MASK_EAST : MASK_WEST);
                    }
                }
            }
        }
    }

    @Override
    protected void visitPassiveCells(BlockPos core, Direction facing, PassiveCellVisitor visitor) {
        visitPorts(core, facing, (port, side) -> visitor.passiveCell(port, MASK_ALL, PASSIVE_POWER_IN | PASSIVE_ITEMS));
    }

    /** Along both edges, on the ground; with the way each faces. */
    void visitPorts(BlockPos core, Direction facing, BiConsumer<BlockPos, Direction> visitor) {
        for (Direction side : List.of(facing.getClockWise(), facing.getCounterClockWise())) {
            for (int along = -kind.back; along <= kind.front; along++) {
                if (kind.has(along, kind.edge, 0)) {
                    visitor.accept(core.relative(side, kind.edge).relative(facing, along), side);
                }
            }
        }
    }
}
