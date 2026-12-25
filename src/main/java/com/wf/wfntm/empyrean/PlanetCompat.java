package com.wf.wfntm.empyrean;

import com.golem.spacemod.api.planet.PlanetEvent;
import com.ntmspace.entity.mob.EntityBFAngel;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.common.NeoForge;
import com.golem.spacemod.api.terrain.SphereDensity;
import com.golem.spacemod.client.sky.PlanetEffects;
import com.golem.spacemod.planet.world.FaceLayout;
import com.golem.spacemod.planet.world.PlanetGeometry;
import com.golem.spacemod.planet.world.PlanetLevels;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.empyrean.client.DysonSwarm;
import com.wf.wfntm.empyrean.client.SkyEffects;
import com.wf.wfntm.empyrean.client.SkyFlash;
import com.wf.wfntm.empyrean.client.SpaceFog;
import com.wf.wfntm.empyrean.client.StationScreen;
import com.wf.wfntm.empyrean.client.TripSky;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.BuiltInPackSource;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.Optional;

/**
 * NTM: Space's planets as Empyrean's: the {@code datapacks/planets} pack (written by {@code tools/planets.py}) makes each a
 * cube planet and a body of Empyrean's system, the Mun in the place of its moon. Only loaded with both mods.
 */
public final class PlanetCompat {
    /** Rolled landings keep this far from a face's edge: the Stardar's map reaches 128 blocks around one. */
    private static final int EDGE = 256;

    private PlanetCompat() {
    }

    static void init(IEventBus modBus, boolean client) {
        SphereDensity.register(SphereCraters.class, (craters, planet) ->
                new SphereCraters(craters.noise(), craters.chance(), craters.least(), craters.most(), planet));
        SphereDensity.register(GeologyDensity.class, (geology, planet) ->
                new GeologyDensity(geology.noise(), geology.channel(), geology.style(), planet));
        modBus.addListener((RegisterEvent event) -> {
            event.register(Registries.CHUNK_GENERATOR, id("planet"), () -> PlanetGenerator.CODEC);
            event.register(Registries.DENSITY_FUNCTION_TYPE, id("craters"), SphereCraters.CODEC::codec);
            event.register(Registries.DENSITY_FUNCTION_TYPE, id("geology"), GeologyDensity.CODEC::codec);
            event.register(Registries.DENSITY_FUNCTION_TYPE, id("column_cache"), ColumnCache.CODEC::codec);
        });
        modBus.addListener(PlanetCompat::addPack);
        NeoForge.EVENT_BUS.addListener((PlanetEvent.EntityCrossed event) -> {
            if (event.entity() instanceof EntityBFAngel angel) {
                double[] to = event.map().apply(angel.getWaypointX(), angel.getWaypointZ());
                angel.setWaypoint(Mth.floor(to[0]), angel.getWaypointY(), Mth.floor(to[1]));
            }
        });
        SpaceAir.init(client);
        SpaceSuits.init();
        SpaceStations.init(modBus);
        RocketCrew.init();
        if (client) {
            Client.init(modBus);
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path);
    }

    private static PlanetGeometry geometry(ResourceKey<Level> planet) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        ServerLevel level = server == null || planet == null ? null : server.getLevel(planet);
        return level == null ? null : PlanetLevels.geometry(level);
    }

    /**
     * Not {@code addPackFinders}, which marks a pack as one the client has: the client then reads the planets from its own
     * packs, in an order that puts Empyrean's first, and finds no planet under the Mun. Unmarked, the server sends it.
     */
    private static void addPack(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.SERVER_DATA) {
            return;
        }
        var files = ModList.get().getModFileById(WfNtm.MOD_ID).getFile().findResource("datapacks/planets");
        Pack pack = Pack.readMetaAndCreate(
                new PackLocationInfo("mod/wfntm:planets", Component.literal("NTM: Space's planets for Empyrean"), PackSource.BUILT_IN, Optional.empty()),
                BuiltInPackSource.fromName(path -> new PathPackResources(path, files)), PackType.SERVER_DATA,
                new PackSelectionConfig(true, Pack.Position.TOP, false));
        event.addRepositorySource(packs -> packs.accept(pack));
    }

    /** How far from 0, 0 a landing may be rolled: {@code range}, or less to stay on a cube planet's first face. */
    public static int reach(ResourceKey<Level> planet, int range) {
        PlanetGeometry cube = geometry(planet);
        return cube == null ? range : Math.min(range, cube.layout().faceSize() / 2 - EDGE);
    }

    /** The place on a face nearest to {@code x, z}, or null if it is on one already or the planet is flat. */
    public static double[] onFace(ResourceKey<Level> planet, int x, int z) {
        PlanetGeometry cube = geometry(planet);
        return cube == null || cube.layout().onFace(x, z) ? null : cube.layout().clampInside(x, z, FaceLayout.APRON);
    }

    private static final class Client {
        private static void init(IEventBus modBus) {
            SpaceFog.init();
            SkyFlash.init();
            TripSky.init();
            StationScreen.init();
            SkyEffects.init();
            DysonSwarm.init();
            // Empyrean's sky; the name also gives a planet Empyrean's clock (SpaceTime). Clouds only where it can rain.
            modBus.addListener((RegisterDimensionSpecialEffectsEvent event) -> {
                for (String body : PlanetGenerator.bodies()) {
                    event.register(ResourceLocation.fromNamespaceAndPath("ntmspace", body),
                            body.equals("eve") || body.equals("laythe") || body.equals("tekto") ? new PlanetEffects() : new PlanetEffects(Float.NaN));
                }
            });
        }
    }
}
