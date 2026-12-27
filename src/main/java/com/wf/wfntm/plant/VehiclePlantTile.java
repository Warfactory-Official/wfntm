package com.wf.wfntm.plant;

import com.hbm.api.energymk2.IEnergyReceiverMK2;
import com.hbm.interfaces.IControlReceiver;
import com.hbm.inventory.UpgradeManagerNT;
import com.hbm.inventory.recipes.loader.GenericRecipe;
import com.hbm.inventory.recipes.loader.GenericRecipes;
import com.hbm.items.machine.ItemBlueprints;
import com.hbm.items.machine.ItemMachineUpgrade.UpgradeType;
import com.hbm.lib.ForgeDirection;
import com.hbm.lib.Library;
import com.hbm.module.machine.ModuleMachineBase;
import com.hbm.tileentity.IUpgradeInfoProvider;
import com.hbm.tileentity.TileEntityMachineBase;
import com.hbm.tileentity.TilePort.PortDef;
import com.wf.combinedassault.vehicle.api.VehicleCatalogue;
import com.wf.wfntm.plant.client.AircraftHallRenderer;
import com.wf.wfntm.plant.client.VehiclePlantRenderer;
import dev.golem.core.data.DataIn;
import dev.golem.core.data.DataOut;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.stream.IntStream;

/** Slots and upgrade formulas = NTM's assembly machine, without its output slot: the vehicle appears on the bed. */
public final class VehiclePlantTile extends TileEntityMachineBase implements MenuProvider, IEnergyReceiverMK2, WorldlyContainer,
        IControlReceiver, IUpgradeInfoProvider, ModuleMachineBase.Holder {

    static final int SLOT_BATTERY = 0;
    static final int SLOT_BLUEPRINT = 1;
    static final int SLOT_UPGRADES = 2;
    static final int SLOT_INPUTS = 4;
    static final int SLOTS = SLOT_INPUTS + 12;
    private static final int[] INPUTS = IntStream.range(SLOT_INPUTS, SLOTS).toArray();
    private static final long MIN_BUFFER = 100_000;

    public long power;
    public long maxPower = MIN_BUFFER;
    /** Waits for the bed to be cleared. */
    public boolean blocked;
    public final Module module = new Module();
    private final UpgradeManagerNT upgrades = new UpgradeManagerNT(this);
    private PortDef @Nullable [] ports;

    /** Client: progress as shown, now and a tick ago, and how fast it goes. */
    private double shown, before, pace;
    /** Client: frees what the renderer built for this plant. */
    @Nullable
    public Runnable release;

    public VehiclePlantTile(BlockPos pos, BlockState state) {
        super(((VehiclePlant) state.getBlock()).kind.tile(), pos, state, SLOTS);
        kind().recipes.registerRecipes();
    }

    public VehiclePlant.Kind kind() {
        return ((VehiclePlant) getBlockState().getBlock()).kind;
    }

    /** Where the vehicle's origin goes; null = unknown or too big. */
    @Nullable
    public Vec3 origin(ResourceLocation vehicle) {
        return kind().block().get().origin(worldPosition, facing(), vehicle);
    }

    public Direction facing() {
        return getBlockState().getValue(VehiclePlant.FACING);
    }

    /** Runs one recipe; its product is the vehicle, not an item. */
    public final class Module extends ModuleMachineBase {

        private Module() {
            super(0, VehiclePlantTile.this, VehiclePlantTile.this.inventory);
            inputSlots = INPUTS;
            outputSlots = new int[0];
        }

        @Override
        public GenericRecipes getRecipeSet() {
            return kind().recipes;
        }

        @Override
        protected boolean canFitOutput(GenericRecipe recipe, ItemStack[] outputs) {
            return place(recipe) != null;
        }

        /** Unlike NTM's: waits at its progress for power and for the bed, starts over only without its parts. */
        @Override
        public void update(double speed, double power, boolean allowed, ItemStack blueprint) {
            GenericRecipe recipe = getRecipe();
            didProcess = markDirty = blocked = false;
            if (recipe != null && recipe.isPooled() && !recipe.isPartOfPool(ItemBlueprints.grabPool(blueprint))) {
                this.recipe = "null";
                recipe = null;
            }
            if (recipe == null || !hasInput(recipe) || !canFitOutput(recipe)) {
                progress = 0;
                return;
            }
            if (!allowed || battery.getPower() < (long) (recipe.power * power)) {
                return;
            }
            if (progress == 0 || progress + speed / recipe.duration >= 1) {
                blocked = !clear(recipe);
                if (blocked) {
                    return;
                }
            }
            double before = progress;
            process(recipe, speed, power);
            didProcess = true;
            if (progress < before) {
                progress = 0;
            }
        }

        @Override
        protected boolean complete(GenericRecipe recipe, ItemStack[] outputs) {
            int[] parts = matchInputs(recipe);
            Vec3 at = place(recipe);
            if (parts == null || at == null
                    || !VehicleCatalogue.summon(level, at, facing().toYRot(), VehicleRecipes.vehicle(recipe))) {
                return false;
            }
            consumeInput(recipe, parts);
            completed(recipe);
            markDirty = true;
            return true;
        }
    }

    @Nullable
    private Vec3 place(GenericRecipe recipe) {
        ResourceLocation vehicle = VehicleRecipes.vehicle(recipe);
        return vehicle == null ? null : origin(vehicle);
    }

    /** Nobody on the bed, no blocks where the vehicle goes. */
    private boolean clear(GenericRecipe recipe) {
        Vec3 middle = Vec3.atBottomCenterOf(worldPosition).add(0, VehiclePlant.BED, 0);
        boolean alongX = facing().getAxis() == Direction.Axis.X;
        double x = (alongX ? kind().length() : kind().width()) / 2;
        double z = (alongX ? kind().width() : kind().length()) / 2;
        AABB bed = new AABB(middle.x - x, middle.y, middle.z - z, middle.x + x, middle.y + kind().clearance, middle.z + z)
                .deflate(0.01);
        if (!level.getEntities((Entity) null, bed, e -> !e.isSpectator() && e.isPickable()).isEmpty()) {
            return false;
        }
        AABB hull = VehicleCatalogue.footprint(VehicleRecipes.vehicle(recipe), place(recipe), facing().toYRot(), kind().clearance)
                .orElseThrow().deflate(0.01);
        return !level.getBlockCollisions(null, hull).iterator().hasNext();
    }

    /** Times the recipe's speed and power use. */
    public record Rate(double speed, double power) {
    }

    /** With the upgrades in it; a client knows them while its menu is open. */
    public Rate rate() {
        upgrades.checkSlots(inventory, SLOT_UPGRADES, SLOT_UPGRADES + 1);
        int fast = Math.min(upgrades.getLevel(UpgradeType.SPEED), 3);
        int saving = Math.min(upgrades.getLevel(UpgradeType.POWER), 3);
        int over = Math.min(upgrades.getLevel(UpgradeType.OVERDRIVE), 3);
        return new Rate(1 + fast / 3.0 + over, 1 - saving * 0.25 + fast + over * 10 / 3.0);
    }

    static void serverTick(Level level, BlockPos pos, BlockState state, VehiclePlantTile plant) {
        plant.setupAllPorts(plant.ports());
        plant.updatePortPIFIFO();
        GenericRecipe recipe = plant.module.getRecipe();
        plant.maxPower = Math.max(plant.power, Math.max(recipe == null ? 0 : recipe.power * 100, MIN_BUFFER));
        plant.power = Library.chargeTEFromItems(plant.inventory, SLOT_BATTERY, plant.power, plant.maxPower);

        Rate rate = plant.rate();
        plant.module.update(rate.speed, rate.power, true,
                plant.inventory.getStackInSlot(SLOT_BLUEPRINT));
        if (plant.module.markDirty) {
            plant.setChanged();
        }
        plant.networkPackNT();
    }

    static void clientTick(Level level, BlockPos pos, BlockState state, VehiclePlantTile plant) {
        plant.follow();
        if (plant.kind() == VehiclePlant.Kind.GROUND) {
            VehiclePlantRenderer.tick(plant);
        } else {
            AircraftHallRenderer.tick(plant);
        }
    }

    /** Client: a clock of its own that leans towards the server's, whose packets come none, one or two to a tick. */
    private void follow() {
        double told = module.progress, behind = told - shown;
        before = shown;
        GenericRecipe recipe = module.getRecipe();
        if (told == 0 || recipe == null || Math.abs(behind) * recipe.duration > 20) {
            shown = before = told;
            pace = recipe == null ? 0 : 1.0 / recipe.duration;
        } else if (module.didProcess) {
            pace += behind * 0.001;
            shown = Math.max(shown, Math.min(1, shown + pace + behind * 0.06));
        } else {
            shown += behind * 0.3;
        }
    }

    /** Client. */
    public float progress(float partial) {
        return (float) Mth.lerp(partial, before, shown);
    }

    private PortDef[] ports() {
        if (ports == null) {
            List<PortDef> all = new ArrayList<>();
            kind().block().get().visitPorts(worldPosition, facing(), (port, side) -> all.add(PortDef.make(port, ForgeDirection.getOrientation(side))));
            ports = all.toArray(PortDef[]::new);
        }
        return ports;
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (release != null) {
            release.run();
            release = null;
        }
    }

    // Inventory

    @Override
    public boolean isItemValidForSlot(int slot, ItemStack stack) {
        return switch (slot) {
            case SLOT_BATTERY -> true;
            case SLOT_BLUEPRINT -> stack.getItem() instanceof ItemBlueprints;
            case SLOT_UPGRADES, SLOT_UPGRADES + 1 -> Library.isMachineUpgrade(stack);
            default -> module.isItemValid(slot, stack);
        };
    }

    @Override
    public int[] getSlotsForFace(Direction side) {
        return INPUTS;
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction side) {
        return slot >= SLOT_INPUTS && isItemValidForSlot(slot, stack);
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
        return module.isSlotClogged(slot);
    }

    // Energy

    @Override
    public long getPower() {
        return power;
    }

    @Override
    public void setPower(long power) {
        this.power = power;
    }

    @Override
    public long getMaxPower() {
        return maxPower;
    }

    @Override
    public long getReceiverSpeed() {
        return maxPower;
    }

    // Menu

    @Override
    public String getDefaultName() {
        return "block.wfntm." + kind().id;
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new VehiclePlantMenu(id, inventory, this);
    }

    @Override
    public boolean hasPermission(Player player) {
        return player.containerMenu instanceof VehiclePlantMenu menu && menu.plant == this && menu.stillValid(player);
    }

    /** NTM's recipe selector. */
    @Override
    public void receiveControl(CompoundTag data) {
        if (data.contains("selection") && data.getInt("index") == 0 && !data.getString("selection").equals(module.recipe)) {
            module.setRecipe(data.getString("selection"), false);
            module.progress = 0;
            setChanged();
        }
    }

    // Upgrades

    @Override
    protected int[] getUpgradeSlotRange() {
        return new int[]{SLOT_UPGRADES, SLOT_UPGRADES + 1};
    }

    @Override
    public boolean canProvideInfo(UpgradeType type, int level, boolean extended) {
        return getValidUpgrades().containsKey(type);
    }

    @Override
    public void provideInfo(UpgradeType type, int level, List<Component> info, boolean extended) {
        info.add(IUpgradeInfoProvider.getStandardLabel(kind().block().get()));
        switch (type) {
            case SPEED -> {
                info.add(Component.translatable(KEY_SPEED, "+" + level * 100 / 3 + "%").withStyle(ChatFormatting.GREEN));
                info.add(Component.translatable(KEY_CONSUMPTION, "+" + level * 100 + "%").withStyle(ChatFormatting.RED));
            }
            case POWER -> info.add(Component.translatable(KEY_CONSUMPTION, "-" + level * 25 + "%").withStyle(ChatFormatting.GREEN));
            default -> {
                info.add(Component.translatable(KEY_SPEED, "+" + level * 100 + "%").withStyle(ChatFormatting.GREEN));
                info.add(Component.translatable(KEY_CONSUMPTION, "+" + level * 1000 / 3 + "%").withStyle(ChatFormatting.RED));
            }
        }
    }

    @Override
    public HashMap<UpgradeType, Integer> getValidUpgrades() {
        HashMap<UpgradeType, Integer> valid = new HashMap<>();
        valid.put(UpgradeType.SPEED, 3);
        valid.put(UpgradeType.POWER, 3);
        valid.put(UpgradeType.OVERDRIVE, 3);
        return valid;
    }

    @Override
    public ModuleMachineBase[] machineModules() {
        return new ModuleMachineBase[]{module};
    }

    // Sync, save

    @Override
    public void serialize(RegistryFriendlyByteBuf buf) {
        super.serialize(buf);
        buf.writeLong(power);
        buf.writeLong(maxPower);
        buf.writeBoolean(blocked);
        buf.writeBoolean(module.didProcess);
        module.serialize(buf);
    }

    @Override
    public void deserialize(RegistryFriendlyByteBuf buf) {
        super.deserialize(buf);
        power = buf.readLong();
        maxPower = buf.readLong();
        blocked = buf.readBoolean();
        module.didProcess = buf.readBoolean();
        module.deserialize(buf);
    }

    @Override
    protected void saveData(DataOut out) {
        super.saveData(out);
        out.putLong("power", power);
        module.save(out);
    }

    @Override
    protected void loadData(DataIn in) {
        super.loadData(in);
        power = in.getLongOr("power", 0);
        module.load(in);
    }
}
