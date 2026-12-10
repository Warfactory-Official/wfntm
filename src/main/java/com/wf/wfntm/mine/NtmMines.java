package com.wf.wfntm.mine;

import com.hbm.blocks.bomb.Landmine;
import com.hbm.util.Owners;
import com.wf.wfntm.WfNtm;
import com.wf.wflib.mine.api.MineEntity;
import com.wf.wflib.mine.api.MineItem;
import com.wf.wflib.mine.api.MineModels;
import com.wf.wflib.mine.api.MinePreset;
import com.wf.wflib.mine.api.MinePresets;
import com.wf.wflib.warhead.api.Warheads;
import dev.golem.core.world.Protection;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** NTM landmines are WFLib mines: NTM bodies and blasts; NTM items lay WFLib mines; NTM mine blocks convert. */
public final class NtmMines {

    private record Spec(double proud, double triggerRange, boolean floats) {
    }

    /** NTM {@code Landmine} ranges; proud = model height above the ground plane. */
    private static final Map<Landmine.Type, Spec> SPECS = new EnumMap<>(Map.of(
            Landmine.Type.AP, new Spec(0.0, 1.5, false),
            Landmine.Type.HE, new Spec(0.16, 2.0, false),
            Landmine.Type.SHRAP, new Spec(0.0, 1.5, false),
            Landmine.Type.FAT, new Spec(0.37, 2.5, false),
            Landmine.Type.NAVAL, new Spec(0.0, 2.5, true)));

    private NtmMines() {
    }

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path);
    }

    public static ResourceLocation preset(Landmine.Type type) {
        return rl(name(type));
    }

    private static String name(Landmine.Type type) {
        return "ntm_" + type.name().toLowerCase(Locale.ROOT);
    }

    public static void init() {
        SPECS.forEach((type, spec) -> {
            String name = name(type);
            String asset = type.name().toLowerCase(Locale.ROOT);
            MineModels.register(rl(name), rl("raw_models/mines/" + asset + ".gltf"), spec.proud);
            Warheads.register(rl(name), (source, pos) -> {
                if (source.level() instanceof ServerLevel level) {
                    UUID owner = source instanceof MineEntity mine ? mine.getOwnerId() : null;
                    Landmine.detonate(level, BlockPos.containing(pos), type, Protection.Source.ofPlayer(owner));
                }
            });
            MinePreset.Builder b = MinePreset.builder(rl(name), rl(name), rl(name)).triggerRange(spec.triggerRange);
            if (spec.floats) {
                b.floats();
            }
            MinePresets.register(b.build());
        });
        Landmine.ACTIVE.register((level, pos, mine) -> {
            if (level instanceof ServerLevel server && level.getBlockState(pos).getBlock() == mine) {
                server.getServer().execute(() -> convert(server, pos, mine));
            }
            return false;
        });
        NeoForge.EVENT_BUS.addListener(NtmMines::lay);
    }

    /** NTM mine item: lays the WFLib mine as that item, consuming it. */
    private static void lay(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getItemStack().getItem() instanceof BlockItem item) || !(item.getBlock() instanceof Landmine mine)) {
            return;
        }
        MineItem wf = (MineItem) BuiltInRegistries.ITEM.get(MinePresets.itemId(preset(mine.type)));
        InteractionResult result = wf.useOn(new UseOnContext(event.getEntity(), event.getHand(), event.getHitVec()));
        event.setCanceled(true);
        event.setCancellationResult(result);
    }

    /** A placed (or worldgen) NTM mine block -> the WFLib mine on its spot, owner carried. */
    private static void convert(ServerLevel level, BlockPos pos, Landmine mine) {
        if (level.getBlockState(pos).getBlock() != mine) {
            return;
        }
        BlockEntity be = level.getBlockEntity(pos);
        UUID owner = Owners.source(be).player();
        Landmine.safeMode = true;
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        Landmine.safeMode = false;
        MineEntity entity = MinePresets.get(preset(mine.type)).build(level, 0F);
        Vec3 at = Vec3.atBottomCenterOf(pos);
        entity.moveTo(at.x, at.y, at.z, 0F, 0F);
        if (owner != null) {
            entity.setOwnerId(owner);
        }
        level.addFreshEntity(entity);
    }
}
