package com.jgeted.sagadyssey.core.structure.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

abstract class BuildingBookScreen extends Screen {
    protected BuildingBookScreen(Component title) {
        super(title);
    }

    protected BuildingBookButton button(String label, int x, int y, int width, int height, Runnable press) {
        return action(label, x, y, width, height, BuildingBookButton.Style.PAPER, press);
    }

    protected BuildingBookButton action(String label, int x, int y, int width, int height,
                                       BuildingBookButton.Style style, Runnable press) {
        return control(Component.literal(label), x, y, width, height, style, false, ignored -> press.run());
    }

    protected BuildingBookButton tab(String label, int x, int y, int width, int height, boolean selected, Runnable press) {
        var button = control(Component.literal(label), x, y, width, height, BuildingBookButton.Style.TAB,
                selected, ignored -> press.run());
        button.active = !selected;
        return button;
    }

    protected BuildingBookButton control(Component label, int x, int y, int width, int height,
                                          BuildingBookButton.Style style, boolean selected, BuildingBookButton.OnPress press) {
        return addRenderableWidget(new BuildingBookButton(label, x, y, width, height, style, selected, press));
    }

    protected void leatherPanel(GuiGraphics graphics, int x, int y, int right, int bottom) {
        graphics.fill(0, 0, width, height, 0xA015110E);
        graphics.fill(x + 3, y + 4, right + 3, bottom + 5, 0x9F0C0704);
        graphics.fill(x, y, right, bottom, 0xFF4E3020);
        graphics.renderOutline(x, y, right - x, bottom - y, 0xFFAD8051);
        graphics.fill(x + 5, y + 5, right - 5, bottom - 5, 0xFF30231A);
        graphics.fill(x + 5, y + 5, right - 5, y + 6, 0xFFB58A57);
    }

    @Override public boolean isPauseScreen() { return false; }
}
