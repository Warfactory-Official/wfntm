package com.wf.wfntm.strike;

import com.wf.wfntm.empyrean.NtmSeams;
import com.hbm.entity.logic.BomberPayload;
import com.hbm.entity.logic.EntityBomber;
import com.hbm.items.tool.ItemBombCaller;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.pda.api.Pda;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * NTM's bombers called from the PDA. It costs what the Airstrike Designator costs: one is used up per strike, and the
 * target must be within the designator's 500 blocks.
 */
public final class NtmPdaStrikes {
    public static final double RANGE = 500;

    private NtmPdaStrikes() {
    }

    public record Call(String payload, int x, int z) implements CustomPacketPayload {
        public static final Type<Call> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "strike_call"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Call> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), Call::payload, ByteBufCodecs.VAR_INT, Call::x, ByteBufCodecs.VAR_INT,
                Call::z, Call::new);

        @Override
        public Type<Call> type() {
            return TYPE;
        }
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, event -> event.registrar("1").playToServer(Call.TYPE,
                Call.CODEC, (packet, ctx) -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        player.displayClientMessage(Component.translatable(
                                call(player, packet.payload(), packet.x(), packet.z())), true);
                    }
                }));
    }

    /** @return the message key for the outcome; {@code wfntm.pda.strike.called} = a bomber is on its way */
    public static String call(ServerPlayer player, String payload, int x, int z) {
        if (!Pda.carries(player)) {
            return "wfntm.pda.strike.no_pda";
        }
        // a map point past a cube planet's edge is a place on the next face
        double[] real = NtmSeams.real(player.serverLevel(), x, z);
        x = (int) Math.floor(real[0]);
        z = (int) Math.floor(real[1]);
        if (NtmSeams.distance(player.serverLevel(), player.getX(), player.getZ(), x + 0.5, z + 0.5) > RANGE
                || !player.serverLevel().hasChunk(x >> 4, z >> 4)) {
            return "wfntm.pda.strike.range";
        }
        ItemStack designator = designator(player.getInventory(), payload);
        BomberPayload called = BomberPayload.byName(payload);
        if (designator == null || called == null) {
            return "wfntm.pda.strike.none";
        }
        int y = player.serverLevel().getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        EntityBomber bomber = called.create(player.serverLevel(), x, y, z);
        bomber.addToLevel();
        designator.shrink(1);
        return "wfntm.pda.strike.called";
    }

    private static ItemStack designator(Inventory inventory, String payload) {
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.getItem() instanceof ItemBombCaller caller && caller.payload.equals(payload)) {
                return stack;
            }
        }
        return null;
    }
}
