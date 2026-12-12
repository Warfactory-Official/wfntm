package com.wf.wfntm.turret.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.List;

/** NTM {@code FluidTank.renderTank / renderTankInfo} and {@code drawStackText} on menu snapshot data. */
final class NtmTurretGauge {

    private static final int CELL = 18;

    private NtmTurretGauge() {
    }

    /** Fill from {@code bottom} up; sprite tiled per 16 px. */
    static void tank(GuiGraphics g, CompoundTag state, int x, int bottom, int w, int h) {
        FluidStack fluid = fluid(state);
        int capacity = state.getInt("TankCapacity");
        if (fluid.isEmpty() || capacity <= 0) {
            return;
        }
        int filled = Math.min(h, (int) ((long) fluid.getAmount() * h / capacity));
        IClientFluidTypeExtensions ext = IClientFluidTypeExtensions.of(fluid.getFluid());
        TextureAtlasSprite sprite = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                .apply(ext.getStillTexture(fluid));
        int tint = ext.getTintColor(fluid);
        float r = (tint >> 16 & 255) / 255F, gr = (tint >> 8 & 255) / 255F, b = (tint & 255) / 255F;
        for (int done = 0; done < filled; done += 16) {
            int part = Math.min(16, filled - done);
            g.blit(x, bottom - done - part, 0, w, part, sprite, r, gr, b, 1F);
        }
    }

    static List<Component> tankInfo(CompoundTag state) {
        FluidStack fluid = fluid(state);
        List<Component> lines = new ArrayList<>();
        lines.add(fluid.isEmpty() ? Component.translatable("turret.none") : fluid.getHoverName());
        lines.add(Component.literal(fluid.getAmount() + "/" + state.getInt("TankCapacity") + "mB")
                .withStyle(ChatFormatting.GRAY));
        return lines;
    }

    private static FluidStack fluid(CompoundTag state) {
        Fluid fluid = BuiltInRegistries.FLUID.get(ResourceLocation.parse(state.getString("Tank")));
        return state.getInt("Amount") <= 0 ? FluidStack.EMPTY : new FluidStack(fluid, state.getInt("Amount"));
    }

    /** NTM: one row below 10 stacks, two below 24, else three; current = 1 s cycle; its name last. */
    static void ammo(GuiGraphics g, Font font, List<ItemStack> list, int mouseX, int mouseY) {
        if (list.isEmpty()) {
            return;
        }
        int current = (int) (System.currentTimeMillis() / 1000 % list.size());
        int rows = list.size() < 10 ? 1 : list.size() < 24 ? 2 : 3;
        int perRow = (int) Math.ceil(list.size() / (double) rows);
        Component name = list.get(current).getHoverName();
        int w = Math.max(perRow * CELL, font.width(name));
        int h = rows * CELL + font.lineHeight + 2;
        int x = mouseX + 12;
        int y = mouseY - 12;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        TooltipRenderUtil.renderTooltipBackground(g, x, y, w, h, 0);
        for (int i = 0; i < list.size(); i++) {
            int ix = x + i % perRow * CELL;
            int iy = y + i / perRow * CELL;
            if (i == current) {
                g.fill(ix, iy, ix + CELL - 2, iy + CELL - 2, 0x80FFFFFF);
            }
            g.renderItem(list.get(i), ix, iy);
        }
        g.drawString(font, name, x, y + rows * CELL + 2, 0xFFFFFF);
        g.pose().popPose();
    }
}
