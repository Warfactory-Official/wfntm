package com.wf.wfntm.turret;

import com.wf.wfntm.WfNtm;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * NTM turret pad stand-in: FE + fluid receiver (all faces) forwarding into the {@link NtmTurret} standing on it.
 * NTM cables / ducts (and other mods') treat it as a foreign endpoint and push; CA's parked pull cannot reach NTM
 * (providers expose only side ports in role, cables hold no buffer).
 */
public final class NtmTurretPad {

    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(WfNtm.MOD_ID);
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(WfNtm.MOD_ID);
    public static final DeferredBlock<Block> PAD = BLOCKS.register("turret_pad", () -> new Block(
            BlockBehaviour.Properties.of().strength(5.0F, 6.0F).sound(SoundType.METAL).requiresCorrectToolForDrops()));
    public static final DeferredItem<BlockItem> PAD_ITEM = ITEMS.registerSimpleBlockItem(PAD);

    private NtmTurretPad() {
    }

    static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(RegisterCapabilitiesEvent.class, event -> {
            event.registerBlock(Capabilities.EnergyStorage.BLOCK, (level, pos, state, be, side) -> new Energy(level, pos),
                    PAD.get());
            event.registerBlock(Capabilities.FluidHandler.BLOCK, (level, pos, state, be, side) -> new Fluids(level, pos),
                    PAD.get());
        });
        modBus.addListener(BuildCreativeModeTabContentsEvent.class, event -> {
            if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
                event.accept(PAD_ITEM.get());
            }
        });
    }

    /** Turret whose hull stands in the cell above {@code pos}; resolved per call (capability objects are cached). */
    @Nullable
    static NtmTurret turret(Level level, BlockPos pos) {
        List<NtmTurret> on = level.getEntitiesOfClass(NtmTurret.class, new AABB(pos.above()));
        return on.isEmpty() ? null : on.get(0);
    }

    record Energy(Level level, BlockPos pos) implements IEnergyStorage {

        @Nullable
        private IEnergyStorage target() {
            NtmTurret t = turret(level, pos);
            return t == null || !t.isElectric() ? null : t.energyBuffer();
        }

        @Override
        public int receiveEnergy(int max, boolean simulate) {
            IEnergyStorage t = target();
            return t == null ? 0 : t.receiveEnergy(max, simulate);
        }

        @Override
        public int extractEnergy(int max, boolean simulate) {
            return 0;
        }

        @Override
        public int getEnergyStored() {
            IEnergyStorage t = target();
            return t == null ? 0 : t.getEnergyStored();
        }

        @Override
        public int getMaxEnergyStored() {
            IEnergyStorage t = target();
            return t == null ? 0 : t.getMaxEnergyStored();
        }

        @Override
        public boolean canExtract() {
            return false;
        }

        @Override
        public boolean canReceive() {
            return true;
        }
    }

    /** Fill only: CA routes fuel to the tank, anything else to the first spray tank that takes it. */
    record Fluids(Level level, BlockPos pos) implements IFluidHandler {

        @Nullable
        private IFluidHandler target() {
            NtmTurret t = turret(level, pos);
            return t == null ? null : t.fluids();
        }

        @Override
        public int getTanks() {
            IFluidHandler t = target();
            return t == null ? 1 : t.getTanks();
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            IFluidHandler t = target();
            return t == null || tank >= t.getTanks() ? FluidStack.EMPTY : t.getFluidInTank(tank);
        }

        @Override
        public int getTankCapacity(int tank) {
            IFluidHandler t = target();
            return t == null || tank >= t.getTanks() ? 0 : t.getTankCapacity(tank);
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            IFluidHandler t = target();
            return t != null && tank < t.getTanks() && t.isFluidValid(tank, stack);
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            IFluidHandler t = target();
            return t == null ? 0 : t.fill(resource, action);
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            return FluidStack.EMPTY;
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            return FluidStack.EMPTY;
        }
    }
}
