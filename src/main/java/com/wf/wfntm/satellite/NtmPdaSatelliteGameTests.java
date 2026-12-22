package com.wf.wfntm.satellite;

import com.hbm.entity.ModNtmEntities;
import com.hbm.saveddata.SatelliteSavedData;
import com.hbm.saveddata.satellites.Satellite;
import com.hbm.saveddata.satellites.SatelliteDeathRay;
import com.hbm.saveddata.satellites.SatelliteMapper;
import com.hbm.saveddata.satellites.SatelliteType;
import com.wf.wflib.orbital.PdaSatellites;
import com.wf.wflib.orbital.SatStatusPacket;
import com.wf.wflib.pda.api.PdaContent;
import com.wf.wflib.pda.gametest.PdaUplinkGameTest;
import com.wf.wflib.recon.api.ReconNet;
import com.wf.wflib.recon.api.ReconOwners;
import net.minecraft.resources.ResourceLocation;
import com.wf.wfntm.WfNtm;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

/** NTM satellites through the PDA Satellites app: linking, commands on NTM's own satellite, the uplink gate. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NtmPdaSatelliteGameTests {

    private static final double LINK_RANGE = 64;

    private NtmPdaSatelliteGameTests() {
    }

    /** Mod construction: WFLib's test players ({@code pda_<team>_<n>}) need their side registered outside its own tests. */
    public static void register() {
        if (!ReconOwners.SOURCES.ids().contains(ResourceLocation.fromNamespaceAndPath("wflib", "pda_gametest"))) {
            PdaUplinkGameTest.register();
        }
    }

    private static long net(int team) {
        return ReconNet.netId(new UUID(0x9DA0_0000L, team));
    }

    private static BlockPos hub(GameTestHelper helper, int team) {
        BlockPos hub = helper.absolutePos(new BlockPos(1, 2, 1));
        ReconNet.registerNode(helper.getLevel(), hub, net(team), LINK_RANGE, 2, true, "hub");
        return hub;
    }

    private static FakePlayer carrier(GameTestHelper helper, int team, BlockPos at) {
        FakePlayer player = PdaUplinkGameTest.player(helper, team, 1, at);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PdaContent.PDA.get()));
        return player;
    }

    private static Satellite launch(ServerLevel level, int freq, SatelliteType type) {
        Satellite sat = type.create();
        SatelliteSavedData.get(level).put(freq, sat);
        return sat;
    }

    private static SatStatusPacket.Sat row(SatStatusPacket status, int freq) {
        return status.sats().stream().filter(s -> s.id() == NtmPdaSatellites.id(freq)).findFirst().orElse(null);
    }

    private static void expect(GameTestHelper helper, String reply, String wanted) {
        helper.assertTrue(wanted.equals(reply), "reply '" + reply + "', wanted '" + wanted + "'");
    }

    @GameTest(template = "empty_80", timeoutTicks = 80, batch = "pda_sats")
    public static void linkListsAndCommandsOnlyWithUplink(GameTestHelper helper) {
        int team = 0x51;
        int freq = 41001;
        ServerLevel level = helper.getLevel();
        BlockPos hub = hub(helper, team);
        FakePlayer player = carrier(helper, team, hub.offset(10, 0, 0));
        NtmPdaSatellites source = new NtmPdaSatellites();
        Satellite spy = launch(level, freq, SatelliteType.MAPPER);
        helper.startSequence()
                .thenIdle(3)
                .thenExecute(() -> {
                    hub(helper, team);
                    helper.assertTrue(row(PdaSatellites.status(player), freq) == null, "listed before linking");
                    PdaSatellites.command(player, 0, "link", List.of("" + freq));
                    SatStatusPacket.Sat row = row(PdaSatellites.status(player), freq);
                    helper.assertTrue(row != null && row.contact() && row.callsign().equals("NTM-" + freq)
                            && row.payload().contains("spy"), "row after link: " + row);
                    expect(helper, source.console(player, "link", List.of("" + freq)), "err: already linked");

                    PdaSatellites.command(player, NtmPdaSatellites.id(freq), "settarget", List.of("120", "-40"));
                    helper.assertTrue(spy.targetX == 120 && spy.targetZ == -40,
                            "settarget did not reach NTM: " + spy.targetX + " " + spy.targetZ);
                    expect(helper, source.command(player, NtmPdaSatellites.id(freq), "gettarget", List.of()), "120;-40");
                    expect(helper, source.command(player, NtmPdaSatellites.id(freq), SatelliteMapper.CMD_SPOT_PLAYER,
                            List.of()), "NONE");
                    expect(helper, source.command(player, NtmPdaSatellites.id(freq), "fire", List.of()),
                            "err: " + spy.getType() + " does not take that");
                    player.moveTo(hub.getX() + 300.5, hub.getY(), hub.getZ() + 0.5);
                })
                .thenIdle(12)
                .thenExecute(() -> {
                    hub(helper, team);
                    helper.assertTrue(PdaSatellites.status(player).sats().isEmpty(), "listed without uplink");
                    PdaSatellites.command(player, NtmPdaSatellites.id(freq), "settarget", List.of("7", "7"));
                    helper.assertTrue(spy.targetX == 120, "commanded without uplink");
                    ReconNet.unregisterNode(level, hub, net(team));
                    SatelliteSavedData.get(level).descend(freq);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 80, batch = "pda_sats")
    public static void deathRayFiresAtTheDesignatedPointOnce(GameTestHelper helper) {
        int team = 0x52;
        int freq = 41002;
        ServerLevel level = helper.getLevel();
        BlockPos hub = hub(helper, team);
        FakePlayer player = carrier(helper, team, hub.offset(10, 0, 0));
        NtmPdaSatellites source = new NtmPdaSatellites();
        SatelliteDeathRay ray = (SatelliteDeathRay) launch(level, freq, SatelliteType.DEATH_RAY);
        ray.lastShot = level.getGameTime() - SatelliteDeathRay.CHARGE_TIME - 1;
        // far from every test structure
        int x = hub.getX() + 5000;
        int z = hub.getZ();
        helper.startSequence()
                .thenIdle(3)
                .thenExecute(() -> {
                    hub(helper, team);
                    source.console(player, "link", List.of("" + freq));
                    long id = NtmPdaSatellites.id(freq);
                    expect(helper, source.command(player, id, "canfire", List.of()), "TRUE");
                    expect(helper, source.command(player, id, "designate", List.of("" + x, "" + z)),
                            "designated " + x + " " + z);
                    helper.assertTrue(ray.targetX == x && ray.targetZ == z && ray.lastShot == level.getGameTime(),
                            "the ray did not fire");
                    level.getEntities(ModNtmEntities.LASER_BLAST.get(), e -> true).forEach(e -> e.discard());
                    expect(helper, source.command(player, id, "fire", List.of()), "err: not ready");
                    expect(helper, source.command(player, id, "unlink", List.of()), "unlinked " + freq);
                    helper.assertTrue(row(PdaSatellites.status(player), freq) == null, "still listed after unlink");
                    ReconNet.unregisterNode(level, hub, net(team));
                    SatelliteSavedData.get(level).descend(freq);
                })
                .thenSucceed();
    }

    /** Every kind: each listed query is one NTM answers (no "does not take that"). */
    @GameTest(template = "empty_80", timeoutTicks = 40, batch = "pda_sats")
    public static void everyKindAnswersItsListedQueries(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FakePlayer player = carrier(helper, 0x53, helper.absolutePos(new BlockPos(3, 2, 3)));
        NtmPdaSatellites source = new NtmPdaSatellites();
        int freq = 41100;
        for (SatelliteType type : SatelliteType.values()) {
            launch(level, ++freq, type);
            source.console(player, "link", List.of("" + freq));
            for (SatStatusPacket.Verb verb : NtmPdaSatellites.verbs(SatelliteSavedData.get(level).getSatFromFreq(freq))) {
                if (verb.pure()) {
                    String reply = source.command(player, NtmPdaSatellites.id(freq), verb.name(),
                            java.util.Collections.nCopies(verb.arity(), "0"));
                    helper.assertTrue(reply != null && !reply.startsWith("err") && !reply.equals("ok"),
                            type.name() + " " + verb.name() + " -> " + reply);
                }
            }
            source.command(player, NtmPdaSatellites.id(freq), "unlink", List.of());
            SatelliteSavedData.get(level).descend(freq);
        }
        helper.succeed();
    }
}
