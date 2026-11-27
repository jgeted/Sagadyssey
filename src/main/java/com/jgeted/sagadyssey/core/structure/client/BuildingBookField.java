package com.jgeted.sagadyssey.core.structure.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

final class BuildingBookField extends EditBox {
    private final int paddingTop;
    private final Font font;
    private Component hint;

    BuildingBookField(Font font, int x, int y, int width, int height, Component label) {
        super(font, x + 4, y + (height - 8) / 2, width - 8, height, label);
        this.font = font;
        paddingTop = (height - 8) / 2;
        setBordered(false);
        setTextColor(0xFF422D21);
        setTextColorUneditable(0xFF775B45);
        setTextShadow(false);
    }

    @Override public boolean isMouseOver(double x, double y) {
        return active && visible && x >= getX() - 4 && x < getRight() + 4
                && y >= getY() - paddingTop && y < getBottom() - paddingTop;
    }

    @Override public void setHint(Component hint) {
        this.hint = hint;
    }

    @Override public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int x = getX() - 4, y = getY() - paddingTop;
        graphics.fill(x, y, getRight() + 4, getBottom() - paddingTop, isFocused() ? 0xFFF4DDB4 : 0xFFDDC197);
        graphics.renderOutline(x, y, getWidth() + 8, getHeight(), isFocused() ? 0xFF59816A : 0xFF9D7853);
        super.renderWidget(graphics, mouseX, mouseY, partialTick);
        if (hint != null && getValue().isEmpty() && !isFocused()) {
            String text = font.plainSubstrByWidth(hint.getString(), getWidth());
            graphics.drawString(font, text, getX(), getY(), 0xFF71543C, false);
        }
    }
}
