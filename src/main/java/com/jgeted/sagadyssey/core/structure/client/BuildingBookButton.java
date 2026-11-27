package com.jgeted.sagadyssey.core.structure.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** Book controls share an ink palette while retaining vanilla button input and narration. */
final class BuildingBookButton extends Button {
    enum Style {
        TAB(0xFF503827, 0xFF725037, 0xFF99704A, 0xFFF2DBAE),
        PAPER(0xFFE3C597, 0xFFF3D9A9, 0xFF9D774E, 0xFF402B1E),
        ADJUST(0xFF58412F, 0xFF745537, 0xFF9A754D, 0xFFECD4AA),
        PRIMARY(0xFF3F6252, 0xFF517B66, 0xFF9EB18B, 0xFFFFEDD0),
        COMMIT(0xFFDCDAB0, 0xFFF0E8C1, 0xFF718360, 0xFF294635),
        DANGER(0xFF773F33, 0xFF954D3C, 0xFFBC8A65, 0xFFFFE6BD);

        final int fill;
        final int hover;
        final int edge;
        final int ink;

        Style(int fill, int hover, int edge, int ink) {
            this.fill = fill;
            this.hover = hover;
            this.edge = edge;
            this.ink = ink;
        }
    }

    private final Style style;
    private final boolean selected;

    BuildingBookButton(Component label, int x, int y, int width, int height, Style style, boolean selected, OnPress onPress) {
        super(x, y, width, height, label, onPress, DEFAULT_NARRATION);
        this.style = style;
        this.selected = selected;
        if (Minecraft.getInstance().font.width(label) > width - 8) setTooltip(Tooltip.create(label));
    }

    @Override
    protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        boolean highlight = active && (isHovered() || isFocused());
        int x = getX(), y = getY(), right = getRight(), bottom = getBottom();
        int fill = selected ? 0xFFDCB986 : !active ? 0xFF544133 : highlight ? style.hover : style.fill;
        int edge = selected ? 0xFFBB9060 : !active ? 0xFF765A42 : highlight ? 0xFFDCB37A : style.edge;
        int ink = selected ? 0xFF39271B : !active ? 0xFFC3A887 : style.ink;

        if (style == Style.TAB && !selected) {
            graphics.fill(x, y + 2, right, bottom, fill);
            graphics.fill(x, bottom - 1, right, bottom, edge);
        } else {
            graphics.fill(x + 1, y, right - 1, bottom, edge);
            graphics.fill(x, y + 1, right, bottom - 1, edge);
            graphics.fill(x + 1, y + 1, right - 1, bottom - 1, fill);
            if (selected) graphics.fill(x + 3, bottom - 2, right - 3, bottom - 1, 0xFF856044);
        }
        if (isFocused() && active) graphics.renderOutline(x + 2, y + 2, getWidth() - 4, getHeight() - 4, edge);
        var font = Minecraft.getInstance().font;
        String label = font.plainSubstrByWidth(getMessage().getString(), Math.max(0, getWidth() - 8));
        graphics.drawString(font, label, x + (getWidth() - font.width(label)) / 2, y + (getHeight() - 8) / 2, ink, false);
    }
}
