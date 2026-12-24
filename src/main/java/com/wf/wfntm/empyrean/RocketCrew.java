package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.space.Places;
import com.golem.spacemod.api.space.SpaceTravel;
import com.golem.spacemod.space.SpaceLevels;
import com.ntmspace.entity.rocket.EntityRideableRocket;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Who sits in which flying rocket. Vanilla saves a vehicle with its rider only when it has one: with two aboard, whoever
 * leaves the game or lives through a restart would come back to empty space. They are put back in their seat, or, if the
 * rocket has come down without them, beside it.
 */
public final class RocketCrew extends SavedData {
    private static final String NAME = "wfntm_rocket_crew";
    private static final TicketType<ChunkPos> TICKET = TicketType.create("wfntm_rocket", java.util.Comparator.comparingLong(ChunkPos::toLong), 40);
    /** How long a rocket may take to load for a player who comes back to it. */
    private static final int WAIT = 100;
    /** Players looking for their rocket, and the tick they give up. */
    private static final Map<UUID, Integer> RETURNING = new HashMap<>();

    /** @param rocket none once it has come down without the player: {@code at} is the place beside it */
    record Seat(UUID rocket, ResourceKey<Level> level, Vec3 at) {
    }

    final Map<UUID, Seat> seats = new HashMap<>();

    static void init() {
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, event -> {
            if (event.getEntity() instanceof ServerPlayer player && of(player.server).seats.containsKey(player.getUUID())) {
                RETURNING.put(player.getUUID(), player.server.getTickCount() + WAIT);
            }
        });
        // who dies aboard has left it
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerRespawnEvent.class, event -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                of(player.server).leave(player.getUUID());
            }
        });
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> {
            if (!RETURNING.isEmpty()) {
                RETURNING.entrySet().removeIf(entry -> of(event.getServer()).back(event.getServer(), entry.getKey(), entry.getValue()));
            }
        });
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, event -> RETURNING.clear());
    }

    static RocketCrew of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(RocketCrew::new, RocketCrew::load), NAME);
    }

    private void leave(UUID player) {
        if (seats.remove(player) != null) {
            setDirty();
        }
    }

    /** Each server tick of a rocket. */
    public static void tick(EntityRideableRocket rocket) {
        MinecraftServer server = rocket.level().getServer();
        RocketCrew crew = of(server);
        boolean flying = !rocket.canExitCapsule();
        if (flying) {
            for (Entity rider : rocket.getPassengers()) {
                if (rider instanceof ServerPlayer) {
                    crew.seats.put(rider.getUUID(), seat(rocket));
                    crew.setDirty();
                }
            }
        }
        if (crew.seats.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, Seat> entry : Map.copyOf(crew.seats).entrySet()) {
            if (!entry.getValue().rocket.equals(rocket.getUUID())) {
                continue;
            }
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null || RETURNING.containsKey(entry.getKey())) {
                crew.seats.put(entry.getKey(), flying ? seat(rocket) : new Seat(Util.NIL_UUID, rocket.level().dimension(),
                        rocket.position().add(2, 0, 0)));
                crew.setDirty();
            } else if (!flying || player.getVehicle() != rocket) {
                crew.leave(entry.getKey());
            }
        }
    }

    private static Seat seat(EntityRideableRocket rocket) {
        return new Seat(rocket.getUUID(), rocket.level().dimension(), rocket.position());
    }

    /** Whether a player who came back is seen to. */
    private boolean back(MinecraftServer server, UUID id, int until) {
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        Seat seat = seats.get(id);
        if (player == null || seat == null || player.getVehicle() instanceof EntityRideableRocket) {
            return true;
        }
        EntityRideableRocket rocket = null;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getEntity(seat.rocket) instanceof EntityRideableRocket found) {
                rocket = found;
            }
        }
        ServerLevel level = server.getLevel(seat.level);
        if (rocket == null && !seat.rocket.equals(Util.NIL_UUID) && level != null && server.getTickCount() < until) {
            ChunkPos chunk = new ChunkPos(BlockPos.containing(seat.at));
            level.getChunkSource().addRegionTicket(TICKET, chunk, 2, chunk);
            return false;
        }
        if (rocket != null) {
            Vec3 at = rocket.canExitCapsule() ? rocket.getDismountLocationForPassenger(player) : rocket.position();
            player.teleportTo((ServerLevel) rocket.level(), at.x, at.y, at.z, player.getYRot(), player.getXRot());
            if (!rocket.canExitCapsule()) {
                player.startRiding(rocket, true);
                return true;
            }
        } else if (level != null && SpaceLevels.isSpace(level)) {
            // its rocket is gone, or away with someone who has left the game: down to the ground below
            Places.OverBody below = Places.overBody(level, seat.at);
            if (below != null && below.surface() != null) {
                SpaceTravel.toGround(player, below.body().key(), below.surface().x, below.surface().z);
            }
        } else if (level != null) {
            int x = BlockPos.containing(seat.at).getX();
            int z = BlockPos.containing(seat.at).getZ();
            level.getChunk(x >> 4, z >> 4);
            int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
            player.teleportTo(level, seat.at.x, ground > level.getMinBuildHeight() ? ground : seat.at.y, seat.at.z, player.getYRot(), player.getXRot());
        }
        player.resetFallDistance();
        leave(id);
        return true;
    }

    private static RocketCrew load(CompoundTag tag, HolderLookup.Provider registries) {
        RocketCrew crew = new RocketCrew();
        for (Tag each : tag.getList("seats", Tag.TAG_COMPOUND)) {
            CompoundTag seat = (CompoundTag) each;
            crew.seats.put(seat.getUUID("player"), new Seat(seat.getUUID("rocket"),
                    ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(seat.getString("level"))),
                    new Vec3(seat.getDouble("x"), seat.getDouble("y"), seat.getDouble("z"))));
        }
        return crew;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        seats.forEach((player, seat) -> {
            CompoundTag each = new CompoundTag();
            each.putUUID("player", player);
            each.putUUID("rocket", seat.rocket);
            each.putString("level", seat.level.location().toString());
            each.putDouble("x", seat.at.x);
            each.putDouble("y", seat.at.y);
            each.putDouble("z", seat.at.z);
            list.add(each);
        });
        tag.put("seats", list);
        return tag;
    }
}
