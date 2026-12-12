package com.wf.wfntm.turret.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.wfntm.turret.NtmTurretItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

/** Model {@code wfntm:item/turret} parent = NTM turret items' => same display transforms; NTM renderer draws. */
public final class NtmTurretItemRenderer extends BlockEntityWithoutLevelRenderer {

    private static NtmTurretItemRenderer instance;

    private NtmTurretItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static NtmTurretItemRenderer get() {
        if (instance == null) {
            instance = new NtmTurretItemRenderer();
        }
        return instance;
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose, MultiBufferSource buffers,
                             int light, int overlay) {
        ItemStack ntm = NtmTurretItem.ntm(stack);
        IClientItemExtensions.of(ntm).getCustomRenderer().renderByItem(ntm, context, pose, buffers, light, overlay);
    }
}
