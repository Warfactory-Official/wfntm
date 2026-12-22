package com.wf.wfntm.radar;

import com.hbm.blocks.ModRadarUtilityBlocks;
import com.hbm.blocks.machine.ModMachineBlocks;
import com.hbm.items.ModMissileItems;
import com.hbm.tileentity.bomb.TileEntityLaunchPad;
import com.hbm.tileentity.bomb.TileEntityLaunchPadBase;
import com.hbm.tileentity.machine.TileEntityMachineRadarLarge;
import com.hbm.tileentity.machine.TileEntityMachineRadarNT;
import com.wf.wflib.pda.api.PdaContent;
import com.wf.wflib.pda.api.Uplink;
import com.wf.wflib.pda.gametest.PdaUplinkGameTest;
import com.wf.wflib.recon.PdaRadarPacket;
import com.wf.wflib.recon.api.PdaRadarSource;
import com.wf.wfntm.WfNtm;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;

import java.util.List;

/** An NTM radar through the PDA: linking it by hand, and what the PDA is then told, with a real missile in the air. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NtmPdaRadarGameTests {

    private NtmPdaRadarGameTests() {
    }

    private static FakePlayer carrier(GameTestHelper helper, BlockPos at) {
        FakePlayer player = PdaUplinkGameTest.player(helper, 0x52, 1, at);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PdaContent.PDA.get()));
        return player;
    }

    private static void sneakUse(FakePlayer player, BlockPos pos) {
        player.getCooldowns().removeCooldown(PdaContent.PDA.get());
        click(player, pos);
    }

    private static void click(FakePlayer player, BlockPos pos) {
        player.setShiftKeyDown(true);
        player.gameMode.useItemOn(player, player.serverLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
        player.setShiftKeyDown(false);
    }

    /** NTM only scans from above y 55, well over the arena. */
    private static TileEntityMachineRadarNT radar(ServerLevel level, BlockPos pos) {
        level.setBlockAndUpdate(pos, ModRadarUtilityBlocks.machine_radar.get().defaultBlockState());
        return (TileEntityMachineRadarNT) level.getBlockEntity(pos);
    }

    private static Entity missile(GameTestHelper helper, BlockPos at) {
        ServerLevel level = helper.getLevel();
        TileEntityLaunchPadBase.registerLaunchables();
        TileEntityLaunchPad pad = new TileEntityLaunchPad(at, ModMachineBlocks.launch_pad.get().defaultBlockState());
        pad.setLevel(level);
        pad.inventory.setStackInSlot(0, new ItemStack(ModMissileItems.missile_generic.get()));
        Entity missile = pad.instantiateMissile(at.getX() + 3000, at.getZ());
        missile.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        level.addFreshEntity(missile);
        return missile;
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "pda_radar")
    public static void sneakUseLinksAndTheMissileIsListed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(10, 0, 10)).atY(100);
        BlockPos second = base.east(4);
        TileEntityMachineRadarNT radar = radar(level, base);
        TileEntityMachineRadarNT other = radar(level, second);
        Entity missile = missile(helper, base.offset(20, 80, 20));
        FakePlayer player = carrier(helper, base.south(2));
        NtmPdaRadar source = new NtmPdaRadar();
        radar.power = TileEntityMachineRadarNT.maxPower;
        other.power = TileEntityMachineRadarNT.maxPower;
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(!radar.entries.isEmpty(), "the NTM radar itself sees nothing");
                    helper.assertTrue(source.contacts(player).isEmpty(), "contacts without a link");

                    sneakUse(player, base);
                    helper.assertTrue(NtmPdaRadar.links(player.getMainHandItem())
                            .equals(List.of(GlobalPos.of(level.dimension(), base))), "not linked");
                    click(player, base);
                    helper.assertTrue(NtmPdaRadar.links(player.getMainHandItem()).size() == 1,
                            "a held button unlinked it again");
                    List<PdaRadarSource.Contact> seen = source.contacts(player);
                    helper.assertTrue(seen.size() == 1 && seen.getFirst().name().equals("radar.target.tier1"),
                            "contacts: " + seen);
                    helper.assertTrue(Math.abs(seen.getFirst().x() - missile.getX()) < 5, "wrong place: " + seen);

                    sneakUse(player, second);
                    helper.assertTrue(source.contacts(player).size() == 1, "one missile listed twice");
                    radar.power = 0;
                    other.power = 0;
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertTrue(source.contacts(player).isEmpty(), "an unpowered radar still reports");
                    radar.power = TileEntityMachineRadarNT.maxPower;
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertTrue(source.contacts(player).size() == 1, "nothing after repowering");
                    sneakUse(player, base);
                    sneakUse(player, second);
                    helper.assertTrue(NtmPdaRadar.links(player.getMainHandItem()).isEmpty()
                            && source.contacts(player).isEmpty(), "still linked after the second use");
                    missile.discard();
                    level.removeBlock(base, false);
                    level.removeBlock(second, false);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 100, batch = "pda_radar_large")
    public static void everyBlockOfTheLargeRadarLinksIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(30, 0, 30)).atY(100);
        level.setBlockAndUpdate(ground, Blocks.STONE.defaultBlockState());
        FakePlayer player = carrier(helper, ground.south(5));
        // placed by hand, so that it has all its blocks
        ItemStack pda = player.getMainHandItem();
        player.setItemInHand(InteractionHand.MAIN_HAND,
                new ItemStack(ModRadarUtilityBlocks.machine_radar_large.get()));
        player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(ground), Direction.UP, ground, false));
        player.setItemInHand(InteractionHand.MAIN_HAND, pda);
        BlockPos core = BlockPos.betweenClosedStream(ground.offset(-3, 1, -3), ground.offset(3, 1, 3))
                .filter(p -> level.getBlockEntity(p) instanceof TileEntityMachineRadarLarge)
                .map(BlockPos::immutable).findFirst().orElse(null);
        helper.assertTrue(core != null, "the large radar was not placed");
        TileEntityMachineRadarNT radar = (TileEntityMachineRadarNT) level.getBlockEntity(core);
        radar.power = TileEntityMachineRadarNT.maxPower;
        Entity missile = missile(helper, core.offset(20, 80, 20));
        NtmPdaRadar source = new NtmPdaRadar();
        List<GlobalPos> linked = List.of(GlobalPos.of(level.dimension(), core));
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    for (BlockPos part : List.of(core, core.offset(1, 0, 1), core.offset(-1, 4, -1), core.east(),
                            core.above(2))) {
                        helper.assertTrue(!level.getBlockState(part).isAir(), "no block at " + part);
                        sneakUse(player, part);
                        helper.assertTrue(NtmPdaRadar.links(player.getMainHandItem()).equals(linked),
                                "not linked from " + part.subtract(core));
                        sneakUse(player, part);
                        helper.assertTrue(NtmPdaRadar.links(player.getMainHandItem()).isEmpty(),
                                "not unlinked from " + part.subtract(core));
                    }
                    sneakUse(player, core.above(4));
                    helper.assertTrue(source.contacts(player).size() == 1, "contacts: " + source.contacts(player));
                    missile.discard();
                    level.destroyBlock(core, false);
                    helper.assertTrue(source.contacts(player).isEmpty(), "a broken radar still reports");
                })
                .thenSucceed();
    }

    @GameTest(template = "empty_80", timeoutTicks = 40, batch = "pda_radar")
    public static void contactsSurviveThePacket(GameTestHelper helper) {
        List<PdaRadarSource.Contact> contacts = List.of(new PdaRadarSource.Contact("radar.target.tier1", 1, 2, 3));
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(),
                helper.getLevel().registryAccess(), ConnectionType.NEOFORGE);
        PdaRadarPacket.STREAM_CODEC.encode(buf, new PdaRadarPacket(true, Uplink.Link.GROUND, null, contacts));
        helper.assertTrue(PdaRadarPacket.STREAM_CODEC.decode(buf).extras().equals(contacts) && !buf.isReadable(),
                "contacts changed on the wire");
        helper.succeed();
    }
}
