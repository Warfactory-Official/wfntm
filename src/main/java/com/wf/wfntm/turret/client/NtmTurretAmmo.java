package com.wf.wfntm.turret.client;

import com.hbm.tileentity.turret.TileEntityTurretBaseNT;
import com.wf.wfntm.convert.NtmConversions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** NTM {@code getAmmoTypesForDisplay} of {@code hbm:turret_<id>} (unplaced block entity), as wfntm converts it. */
final class NtmTurretAmmo {

    private static final Map<String, List<ItemStack>> CACHE = new HashMap<>();

    private NtmTurretAmmo() {
    }

    static List<ItemStack> of(String turret) {
        return CACHE.computeIfAbsent(turret, id -> {
            Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("hbm", "turret_" + id));
            if (!(block instanceof EntityBlock entity)
                    || !(entity.newBlockEntity(BlockPos.ZERO, block.defaultBlockState()) instanceof TileEntityTurretBaseNT te)) {
                throw new IllegalStateException("no NTM turret block for " + id);
            }
            return te.getAmmoTypesForDisplay().stream()
                    .map(s -> Optional.ofNullable(NtmConversions.convert(s.copy())).orElse(s)).toList();
        });
    }
}
