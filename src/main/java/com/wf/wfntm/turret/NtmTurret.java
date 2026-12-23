package com.wf.wfntm.turret;

import com.hbm.api.energymk2.IBatteryItem;
import com.hbm.items.machine.ItemTurretBiometry;
import com.wf.combinedassault.vehicleai.VehicleAI;
import com.wf.combinedassault.vehicle.part.PartUnit;
import com.wf.combinedassault.weapon.part.WeaponUnit;
import com.wf.combinedassault.vehicle.VehicleContent;
import com.wf.combinedassault.vehicle.entity.AbstractVehicle;
import com.wf.combinedassault.vehicle.entity.NoneVehicle;
import com.wf.combinedassault.vehicle.lock.VehicleLock;
import com.wf.wfntm.WfNtm;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * NTM turret: CA builds this class for {@code wfntm:<id>} (entity type id = vehicle id). Storage gesture / probe
 * storage row -> {@link NtmTurretMenu}; NTM batteries in the bay charge it (CA bay drains FE / GT only).
 */
public class NtmTurret extends NoneVehicle {

    /** Vehicle defs in {@code combinedassault_packs/wfntm_turrets}. */
    public static final List<String> IDS = List.of("arty", "chekhov", "friendly", "fritz", "himars", "howard",
            "howard_damaged", "jeremy", "maxwell", "richard", "sentry", "sentry_damaged", "tauon");
    static final int CHARGE_INTERVAL = 10;
    /** NTM Maxwell: upgrades in its 9 ammo slots. */
    static final int MAXWELL_UPGRADES = 9;
    static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, WfNtm.MOD_ID);

    static {
        IDS.forEach(id -> VehicleContent.registerVehicle(ENTITIES, id, NtmTurret::new, false));
    }

    /** Saved as {@code combinedassault:none_vehicle} before this class existed; re-created next tick. */
    private static final List<Legacy> LEGACY = new ArrayList<>();

    private record Legacy(ServerLevel level, CompoundTag tag) {
    }

    private final SimpleContainer upgrades;
    /** NTM slot 0: {@code turret_chip}; whitelist names live on it. */
    private final SimpleContainer chip = new SimpleContainer(1);
    /** NTM mob filter: entity type ids, never players. */
    private final List<ResourceLocation> filter = new ArrayList<>();
    /** true: {@link #filter} entries are refused; false: only they are engaged. */
    private boolean blacklist = true;
    /** NTM {@code stattrak}: targets that died while engaged. */
    private int kills;
    @Nullable
    private Entity engaged;

    public NtmTurret(EntityType<? extends AbstractVehicle> type, Level level) {
        super(type, level);
        upgrades = new SimpleContainer(EntityType.getKey(type).getPath().equals("maxwell") ? MAXWELL_UPGRADES : 0);
    }

    public SimpleContainer chip() {
        return chip;
    }

    public int kills() {
        return kills;
    }

    public void setKills(int kills) {
        this.kills = kills;
    }

    /** Whitelist on the chip; no chip => none (NTM {@code getWhitelist} null). */
    public List<String> chipNames() {
        ItemStack stack = chip.getItem(0);
        String[] names = stack.isEmpty() ? null : ItemTurretBiometry.getNames(stack);
        return names == null ? List.of() : List.of(names);
    }

    public List<ResourceLocation> filter() {
        return filter;
    }

    public boolean blacklist() {
        return blacklist;
    }

    public void setBlacklist(boolean blacklist) {
        this.blacklist = blacklist;
    }

    /** Chip names (player / custom name) and mob filter. */
    boolean refuses(Entity e) {
        String name = e instanceof Player p ? p.getGameProfile().getName()
                : e.hasCustomName() ? e.getCustomName().getString() : null;
        return name != null && chipNames().contains(name)
                || !(e instanceof Player) && !filter.isEmpty()
                && filter.contains(EntityType.getKey(e.getType())) == blacklist;
    }

    @Nullable
    public VehicleAI station() {
        for (PartUnit<?> part : getPartUnits()) {
            if (part instanceof WeaponUnit unit && unit.vehicleAI() != null) {
                return unit.vehicleAI();
            }
        }
        return null;
    }

    /** Maxwell: NTM machine upgrades ({@link NtmTurrets#upgrade}); others: empty. */
    public SimpleContainer upgrades() {
        return upgrades;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (upgrades.getContainerSize() > 0) {
            tag.put("Upgrades", ContainerHelper.saveAllItems(new CompoundTag(), upgrades.getItems(), registryAccess()));
        }
        tag.put("Chip", ContainerHelper.saveAllItems(new CompoundTag(), chip.getItems(), registryAccess()));
        tag.putInt("Kills", kills);
        tag.put("Filter", filterTag());
        tag.putBoolean("Blacklist", blacklist);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (upgrades.getContainerSize() > 0) {
            ContainerHelper.loadAllItems(tag.getCompound("Upgrades"), upgrades.getItems(), registryAccess());
        }
        ContainerHelper.loadAllItems(tag.getCompound("Chip"), chip.getItems(), registryAccess());
        kills = tag.getInt("Kills");
        filter.clear();
        tag.getList("Filter", Tag.TAG_STRING).forEach(t -> filter.add(ResourceLocation.parse(t.getAsString())));
        blacklist = !tag.contains("Blacklist") || tag.getBoolean("Blacklist");
    }

    ListTag filterTag() {
        ListTag out = new ListTag();
        filter.forEach(id -> out.add(StringTag.valueOf(id.toString())));
        return out;
    }

    static void register(IEventBus modBus) {
        ENTITIES.register(modBus);
        NtmTurretMenu.MENUS.register(modBus);
        NtmTurretPad.register(modBus);
        NtmTurretItem.register(modBus);
        NtmTurretTools.register();
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, NtmTurret::legacy);
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> {
            LEGACY.forEach(l -> EntityType.create(l.tag(), l.level()).ifPresent(l.level()::addFreshEntity));
            LEGACY.clear();
        });
    }

    /** Join cancelled, swap deferred: entity add inside a chunk load FORBIDDEN. */
    private static void legacy(EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        if (event.loadedFromDisk() && event.getLevel() instanceof ServerLevel level && entity instanceof AbstractVehicle v
                && !(v instanceof NtmTurret) && v.getVehicleId().getNamespace().equals(WfNtm.MOD_ID)
                && IDS.contains(v.getVehicleId().getPath())) {
            CompoundTag tag = v.saveWithoutId(new CompoundTag());
            tag.putString("id", v.getVehicleId().toString());
            LEGACY.add(new Legacy(level, tag));
            event.setCanceled(true);
        }
    }

    /** Maxwell has no hold; its screen still opens from the storage gesture / row. */
    @Override
    public boolean hasContainer() {
        return true;
    }

    @Override
    public boolean ownScreen() {
        return true;
    }

    @Override
    public void openCustomInventoryScreen(Player player) {
        if (player instanceof ServerPlayer sp && VehicleLock.check(this, sp)) {
            sp.openMenu(this, buf -> buf.writeVarInt(getId()));
        }
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return player.isSpectator() ? null : new NtmTurretMenu(containerId, inventory, this, false);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) {
            return;
        }
        if (hasBatterySlot() && tickCount % CHARGE_INTERVAL == 0) {
            charge();
        }
        VehicleAI fc = station();
        if (fc == null) {
            return;
        }
        Entity target = fc.target();
        if (target != engaged) {
            if (engaged != null && !engaged.isAlive()) {
                kills++;
            }
            engaged = target;
        }
        if (upgrades.getContainerSize() > 0 && tickCount % NtmTurrets.UPGRADE_SCAN == 0) {
            NtmTurrets.tuneMaxwell(this, fc);
        }
    }

    /** NTM {@link IBatteryItem}: HE = FE 1:1, at {@code charge_rate}. */
    private void charge() {
        ItemStack stack = batteryItem();
        if (!(stack.getItem() instanceof IBatteryItem battery)) {
            return;
        }
        float room = energyInfo.capacityUnits() - rawEnergy();
        long fe = Math.min((long) (room * energyInfo.fePerUnit()), (long) energyInfo.chargeRateFe() * CHARGE_INTERVAL);
        fe = Math.min(fe, Math.min(battery.getCharge(stack), battery.getDischargeRate(stack) * CHARGE_INTERVAL));
        if (fe > 0) {
            battery.dischargeBattery(stack, fe);
            addEnergy((float) fe / energyInfo.fePerUnit());
        }
    }
}
