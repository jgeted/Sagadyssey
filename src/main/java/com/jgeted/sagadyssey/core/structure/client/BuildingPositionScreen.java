package com.jgeted.sagadyssey.core.structure.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

import static com.jgeted.sagadyssey.core.structure.client.BuildingBookButton.Style.PRIMARY;

final class BuildingPositionScreen extends BuildingBookScreen {
    private final Screen parent;
    private final BlockPos initial;
    private final Consumer<BlockPos> apply;
    private final EditBox[] fields = new EditBox[3];
    private String error = "";

    BuildingPositionScreen(Screen parent, BlockPos initial, Consumer<BlockPos> apply) {
        super(Component.literal("输入坐标"));
        this.parent = parent;
        this.initial = initial == null ? BlockPos.ZERO : initial;
        this.apply = apply;
    }

    @Override
    protected void init() {
        int left = width / 2 - 106;
        int top = height / 2 - 14;
        int[] values = {initial.getX(), initial.getY(), initial.getZ()};
        String[] axes = {"X", "Y", "Z"};
        for (int i = 0; i < fields.length; i++) {
            var field = new BuildingBookField(font, left + i * 72, top, 68, 20, Component.literal(axes[i]));
            field.setMaxLength(9);
            field.setFilter(value -> value.matches("-?[0-9]*"));
            field.setValue(Integer.toString(values[i]));
            fields[i] = addRenderableWidget(field);
        }
        setInitialFocus(fields[0]);
        action("应用", left, top + 42, 100, 20, PRIMARY, this::submit);
        button("返回", left + 112, top + 42, 100, 20, this::onClose);
    }

    private void submit() {
        try {
            var at = new BlockPos(Integer.parseInt(fields[0].getValue()), Integer.parseInt(fields[1].getValue()),
                    Integer.parseInt(fields[2].getValue()));
            if (Math.abs((long) at.getX()) >= 30_000_000 || Math.abs((long) at.getZ()) >= 30_000_000
                    || at.getY() < -2048 || at.getY() > 2047) {
                error = "坐标超出世界范围。";
                return;
            }
            onClose();
            apply.accept(at);
        } catch (NumberFormatException ex) {
            error = "请填写三个整数坐标。";
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int left = width / 2 - 106;
        int top = height / 2 - 14;
        leatherPanel(graphics, left - 12, top - 47, left + 224, top + 74);
        graphics.drawCenteredString(font, title, width / 2, top - 35, 0xFFFFFFFF);
        for (int i = 0; i < fields.length; i++) {
            graphics.drawString(font, String.valueOf("XYZ".charAt(i)), left + i * 72, top - 12, 0xFF69D9D4);
        }
        graphics.drawCenteredString(font, error, width / 2, top + 25, 0xFFFFB5A8);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
