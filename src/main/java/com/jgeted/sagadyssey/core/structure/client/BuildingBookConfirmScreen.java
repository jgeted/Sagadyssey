package com.jgeted.sagadyssey.core.structure.client;

import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import static com.jgeted.sagadyssey.core.structure.client.BuildingBookButton.Style.DANGER;

final class BuildingBookConfirmScreen extends BuildingBookScreen {
    private final BooleanConsumer result;
    private final Component message;
    private final String confirmLabel;
    private int panelWidth;

    BuildingBookConfirmScreen(BooleanConsumer result, Component title, Component message, String confirmLabel) {
        super(title);
        this.result = result;
        this.message = message;
        this.confirmLabel = confirmLabel;
    }

    @Override protected void init() {
        panelWidth = Math.min(width - 16, 302);
        int x = (width - panelWidth) / 2;
        button("返回", x + 12, height / 2 + 24, 64, 20, this::onClose);
        action(confirmLabel, x + panelWidth - 90, height / 2 + 24, 78, 20, DANGER, () -> result.accept(true));
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int left = (width - panelWidth) / 2;
        leatherPanel(graphics, left, height / 2 - 55, left + panelWidth, height / 2 + 56);
        graphics.drawCenteredString(font, title, width / 2, height / 2 - 40, 0xFFF1DDB8);
        var lines = font.split(message, panelWidth - 24);
        for (int i = 0; i < lines.size(); i++) {
            graphics.drawString(font, lines.get(i), left + 12, height / 2 - 16 + i * 11, 0xFFE3C498, false);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override public void onClose() { result.accept(false); }
}
