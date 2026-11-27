package com.jgeted.sagadyssey.core.structure.client;

import com.jgeted.sagadyssey.registry.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

final class BuildingPaperCard extends Button {
    private static final int INK = 0xFF38271D;
    private final ItemStack paper = new ItemStack(ModItems.BLANK_BUILDING_PAPER.get());
    private final boolean blank;
    boolean selected;

    BuildingPaperCard(int x, int y, int width, int height, boolean blank, OnPress onPress) {
        super(x, y, width, height, Component.empty(), onPress, DEFAULT_NARRATION);
        this.blank = blank;
    }

    @Override
    protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        draw(graphics, getX() + 1, getY(), getWidth() - 2, getHeight() - 2,
                isHovered() || isFocused() || selected);
    }

    void draw(GuiGraphics graphics, int x, int y, int width, int height, boolean highlighted) {
        graphics.fill(x + 2, y + 3, x + width + 2, y + height + 3, 0x754B301E);
        graphics.fill(x, y, x + width, y + height, highlighted ? 0xFF527967 : 0xFF93704A);
        graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, active ? 0xFFF3D9A2 : 0xFFBCA989);
        graphics.fill(x + width - 5, y, x + width, y + 5, 0xFFC19864);
        int iconY = y + (height - 16) / 2;
        if (blank) {
            graphics.renderItem(paper, x + 4, iconY);
        } else {
            int ix = x + 7, iy = y + (height - 13) / 2;
            graphics.renderOutline(ix, iy, 10, 13, 0xFF886640);
            graphics.fill(ix + 2, iy + 4, ix + 8, iy + 5, 0xFF886640);
            graphics.fill(ix + 2, iy + 7, ix + 7, iy + 8, 0xFF886640);
            graphics.fill(ix + 2, iy + 10, ix + 6, iy + 11, 0xFF886640);
        }
        var font = Minecraft.getInstance().font;
        String label = font.plainSubstrByWidth(getMessage().getString(), Math.max(0, width - 28));
        graphics.drawString(font, label, x + 22, y + (height - 8) / 2, INK, false);
    }
}
